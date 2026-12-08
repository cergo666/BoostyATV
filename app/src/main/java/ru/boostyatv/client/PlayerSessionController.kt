package ru.boostyatv.client


import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.type
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.AspectRatioFrameLayout
import com.google.common.util.concurrent.FutureCallback
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.Locale
import java.util.UUID

internal interface PlayerHostCallbacks {
    val isTv: Boolean
    val watchHistory: WatchHistory
    val playbackOptions: PlaybackOptions
    fun onSyncWatchProgress()
    fun onProgressUpdated()
    fun onPlayerOpened()
    fun onPlayerClosed()
    fun onVideoEnded()
}

internal enum class PlayerMenuPage {
    MAIN,
    QUALITY,
    SPEED,
    AUDIO,
    SUBTITLES,
    FRAME_SIZE,
}

internal data class TrackChoice(
    val label: String,
    val selected: Boolean,
    val group: Tracks.Group?,
    val trackIndex: Int,
)

@Stable
@OptIn(UnstableApi::class)
internal class PlayerSessionController(
    private val activity: ComponentActivity,
    private val callbacks: PlayerHostCallbacks,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val externalPlayer: ActivityResultLauncher<Intent> = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val launch = externalLaunch
        externalLaunch = null
        if (launch == null) return@registerForActivityResult
        val progress = launch.app.result(result.resultCode, result.data, launch.video.durationMs())
        val position = progress?.position() ?: launch.position
        val duration = progress?.duration() ?: launch.video.durationMs()
        recordProgress(launch.video, position, duration)
        callbacks.onProgressUpdated()
    }
    private val notificationPermission: ActivityResultLauncher<String> = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}

    // Exposed for MediaController tests & Compose
    @JvmField
    var player: MediaController? = null
    private var pendingController: ListenableFuture<MediaController>? = null

    var active by mutableStateOf(false)
        private set
    var videoTitle by mutableStateOf("")
        private set
    var videoAuthor by mutableStateOf("")
        private set
    var videoAuthorSlug by mutableStateOf("")
        private set
    var isLive by mutableStateOf(false)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isBuffering by mutableStateOf(false)
        private set
    var currentPositionMs by mutableLongStateOf(0L)
        private set
    var bufferedPositionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var playbackSpeed by mutableFloatStateOf(1f)
        private set
    var resizeMode by mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT)
        private set
    var showStreamStats by mutableStateOf(false)
        private set
    var streamStatsText by mutableStateOf("")
        private set
    var playbackError by mutableStateOf(false)
        private set
    var controllerRevision by mutableIntStateOf(0)
        private set
    var tracksRevision by mutableIntStateOf(0)
        private set

    private var video: Post.Block? = null
    private data class ExternalLaunch(
        val app: PlaybackOptions.App,
        val video: Post.Block,
        val position: Long,
    )

    private var externalLaunch: ExternalLaunch? = null
    private var playbackSources: List<Post.Source> = emptyList()
    private var sourceIndex = 0
    private var playbackPosition = 0L
    private var resumePlayback = true
    private var playbackStarted = false
    private var lastWrittenTime = -1L
    private var videoFormat: Format? = null
    private var audioFormat: Format? = null
    private var reconnectAttempted = false
    var mediaId: String = ""
        private set

    private val savePlaybackTick = object : Runnable {
        override fun run() {
            val controller = player ?: return
            if (controller.isPlaying) savePlayback()
            handler.postDelayed(this, 15_000L)
        }
    }

    private val uiProgressTick = object : Runnable {
        override fun run() {
            val controller = player ?: return
            currentPositionMs = controller.currentPosition.coerceAtLeast(0L)
            bufferedPositionMs = controller.bufferedPosition.coerceAtLeast(0L)
            val d = controller.duration
            durationMs = if (d > 0L) d else (video?.durationMs() ?: 0L)
            if (showStreamStats) {
                streamStatsText = buildStreamStatsText(controller)
            }
            handler.postDelayed(this, 500L)
        }
    }

    fun hasVideo(): Boolean = video != null

    fun open(post: Post, block: Post.Block, fromStart: Boolean, forceBuiltIn: Boolean = false) {
        val live = block.kind() == LIVE_BLOCK
        val app = callbacks.playbackOptions.player()
        val position = if (fromStart || live) 0L else callbacks.watchHistory.get(block).resume()
        if (!active && !live && !forceBuiltIn && app != PlaybackOptions.App.BUILT_IN &&
            launchExternal(block, app, position)) return
        savePlayback()
        video = block
        isLive = live
        videoTitle = block.text().ifBlank { post.displayTitle(activity) }
        videoAuthor = post.author()
        videoAuthorSlug = post.slug()
        mediaId = UUID.randomUUID().toString()
        reconnectAttempted = false
        playbackError = false
        if (!active) requestNotificationPermission()
        playbackSpeed = if (isLive) 1f else callbacks.playbackOptions.speedFor(videoAuthorSlug)
        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        videoFormat = null
        audioFormat = null
        playbackSources = callbacks.playbackOptions.sources(block)
        sourceIndex = 0
        playbackPosition = position
        currentPositionMs = position
        durationMs = block.durationMs()
        lastWrittenTime = -1L
        playbackStarted = false
        resumePlayback = true
        isPlaying = false
        isBuffering = true
        active = true
        fullscreen(true)
        callbacks.onPlayerOpened()
        val controller = player
        if (controller == null) {
            startPlayer()
        } else {
            controller.setPlaybackSpeed(playbackSpeed)
            applyQualityLimit(controller)
            prepareSource(controller)
            scheduleTicks()
        }
    }

    fun restoreState(savedState: Bundle?) {
        if (savedState != null && savedState.containsKey("external_player")) {
            // A value written by an older version can name an app that no longer
            // exists; the saved state should not take the whole screen down with it.
            val app = runCatching { PlaybackOptions.App.valueOf(savedState.getString("external_player") ?: "") }
                .getOrNull()
            if (app != null) {
                externalLaunch = ExternalLaunch(
                    app,
                    Post.Block(
                        "video",
                        "",
                        "",
                        emptyList(),
                        savedState.getString("external_video", ""),
                        0,
                        savedState.getLong("external_duration"),
                    ),
                    savedState.getLong("external_position"),
                )
            }
        }
        if (savedState == null || !savedState.containsKey("builtin_media_id")) return
        val urls = savedState.getStringArrayList("builtin_urls")
        val types = savedState.getStringArrayList("builtin_types")
        if (urls == null || types == null || urls.isEmpty() || urls.size != types.size) return
        val sources = ArrayList<Post.Source>(urls.size)
        for (i in urls.indices) sources.add(Post.Source(types[i], urls[i]))
        val restoredTitle = savedState.getString("builtin_title", "")
        isLive = savedState.getBoolean("builtin_live")
        video = Post.Block(
            if (isLive) LIVE_BLOCK else "video",
            restoredTitle,
            "",
            sources,
            savedState.getString("builtin_video_id", ""),
            0,
            savedState.getLong("builtin_duration"),
        )
        videoTitle = restoredTitle
        videoAuthor = savedState.getString("builtin_author", "")
        videoAuthorSlug = savedState.getString("builtin_author_slug", "")
        mediaId = savedState.getString("builtin_media_id", "")
        playbackSources = sources
        sourceIndex = savedState.getInt("builtin_source").coerceIn(0, sources.lastIndex)
        playbackPosition = savedState.getLong("builtin_position")
        currentPositionMs = playbackPosition
        durationMs = savedState.getLong("builtin_duration")
        resumePlayback = savedState.getBoolean("builtin_playing")
        playbackSpeed = savedState.getFloat("builtin_speed", 1f)
        playbackError = false
        active = true
        fullscreen(true)
        callbacks.onPlayerOpened()
    }

    fun saveState(out: Bundle) {
        val currentVideo = video
        if (currentVideo != null) {
            val urls = ArrayList<String>(playbackSources.size)
            val types = ArrayList<String>(playbackSources.size)
            for (source in playbackSources) {
                urls.add(source.url())
                types.add(source.type())
            }
            out.putStringArrayList("builtin_urls", urls)
            out.putStringArrayList("builtin_types", types)
            out.putString("builtin_media_id", mediaId)
            out.putString("builtin_video_id", currentVideo.videoId())
            out.putString("builtin_title", videoTitle)
            out.putString("builtin_author", videoAuthor)
            out.putString("builtin_author_slug", videoAuthorSlug)
            out.putBoolean("builtin_live", isLive)
            out.putLong("builtin_duration", currentVideo.durationMs())
            out.putInt("builtin_source", sourceIndex)
            out.putLong("builtin_position", player?.currentPosition ?: playbackPosition)
            out.putBoolean("builtin_playing", player?.playWhenReady ?: resumePlayback)
            out.putFloat("builtin_speed", playbackSpeed)
        }
        val launch = externalLaunch
        if (launch != null) {
            out.putString("external_player", launch.app.name)
            out.putString("external_video", launch.video.videoId())
            out.putLong("external_duration", launch.video.durationMs())
            out.putLong("external_position", launch.position)
        }
    }

    fun start() {
        if (video == null) return
        if (player == null) startPlayer() else scheduleTicks()
    }

    fun stop() {
        savePlayback()
        handler.removeCallbacks(savePlaybackTick)
        handler.removeCallbacks(uiProgressTick)
    }

    fun destroy() {
        handler.removeCallbacks(savePlaybackTick)
        handler.removeCallbacks(uiProgressTick)
        releaseController(!activity.isChangingConfigurations)
    }

    fun close() {
        releaseController(true)
        video = null
        active = false
        isLive = false
        isPlaying = false
        playbackError = false
        showStreamStats = false
        playbackSources = emptyList()
        fullscreen(false)
        callbacks.onPlayerClosed()
    }

    fun togglePlayPause() {
        val controller = player ?: return
        if (controller.isPlaying) {
            controller.pause()
        } else {
            if (isLive) controller.seekToDefaultPosition()
            else if (controller.playbackState == Player.STATE_ENDED) controller.seekTo(0L)
            controller.play()
        }
    }

    fun seekBy(deltaMs: Long) {
        if (isLive) return
        val controller = player ?: return
        val maxDuration = if (controller.duration > 0L) controller.duration else Long.MAX_VALUE
        val target = (controller.currentPosition + deltaMs).coerceIn(0L, maxDuration)
        seekTo(target)
    }

    fun seekTo(timeMs: Long) {
        if (isLive) return
        val controller = player ?: return
        val clamped = timeMs.coerceAtLeast(0L)
        controller.seekTo(clamped)
        currentPositionMs = clamped
        val currentVideo = video
        if (clamped == 0L && playbackStarted && currentVideo != null &&
            callbacks.watchHistory.get(currentVideo).position() > 0L
        ) {
            lastWrittenTime = 0L
            val d = if (controller.duration > 0L) controller.duration else currentVideo.durationMs()
            recordProgress(currentVideo, 0L, d)
        }
    }

    fun setSpeed(speed: Float) {
        if (isLive) return
        playbackSpeed = speed
        callbacks.playbackOptions.setSpeedFor(videoAuthorSlug, speed)
        player?.setPlaybackSpeed(speed)
    }

    fun setQualityIndex(index: Int) {
        callbacks.playbackOptions.setQuality(index)
        val controller = player ?: return
        val currentVideo = video ?: return
        playbackPosition = controller.currentPosition
        resumePlayback = controller.playWhenReady
        playbackSources = callbacks.playbackOptions.sources(currentVideo)
        sourceIndex = 0
        applyQualityLimit(controller)
        prepareSource(controller)
    }

    fun setFrameResizeMode(mode: Int) {
        resizeMode = mode
    }

    fun toggleStreamStats() {
        showStreamStats = !showStreamStats
        val controller = player
        if (showStreamStats && controller != null) {
            streamStatsText = buildStreamStatsText(controller)
        }
    }

    fun tracksFor(type: Int): List<TrackChoice> {
        val controller = player ?: return emptyList()
        val tracks = controller.currentTracks
        val params = controller.trackSelectionParameters
        val result = ArrayList<TrackChoice>()
        val isDisabled = params.disabledTrackTypes.contains(type)
        val hasOverride = params.overrides.values.any { it.type == type }

        if (type == C.TRACK_TYPE_TEXT) {
            result.add(
                TrackChoice(
                    label = activity.getString(R.string.player_subtitles_off),
                    selected = isDisabled || tracks.groups.none { g ->
                        g.type == type && (0 until g.length).any { g.isTrackSelected(it) }
                    },
                    group = null,
                    trackIndex = -1,
                )
            )
        } else {
            result.add(
                TrackChoice(
                    label = activity.getString(R.string.player_track_auto),
                    selected = !hasOverride && !isDisabled,
                    group = null,
                    trackIndex = -2,
                )
            )
        }

        var counter = 1
        for (group in tracks.groups) {
            if (group.type != type) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val format = group.getTrackFormat(i)
                val label = formatTrackLabel(format, counter++)
                val isSelected = !isDisabled && group.isTrackSelected(i) &&
                    (type == C.TRACK_TYPE_TEXT || hasOverride)
                result.add(TrackChoice(label = label, selected = isSelected, group = group, trackIndex = i))
            }
        }
        return result
    }

    fun selectTrack(type: Int, choice: TrackChoice) {
        val controller = player ?: return
        val builder = controller.trackSelectionParameters.buildUpon()
        when {
            choice.trackIndex == -1 -> {
                builder.clearOverridesOfType(type)
                builder.setTrackTypeDisabled(type, true)
            }
            choice.trackIndex == -2 -> {
                builder.clearOverridesOfType(type)
                builder.setTrackTypeDisabled(type, false)
            }
            choice.group != null -> {
                builder.setTrackTypeDisabled(type, false)
                builder.setOverrideForType(TrackSelectionOverride(choice.group.mediaTrackGroup, choice.trackIndex))
            }
        }
        controller.trackSelectionParameters = builder.build()
        tracksRevision++
    }

    fun releaseController(stopService: Boolean) {
        handler.removeCallbacks(savePlaybackTick)
        handler.removeCallbacks(uiProgressTick)
        pendingController?.cancel(true)
        pendingController = null
        val controller = player
        if (controller == null) {
            if (stopService) activity.stopService(Intent(activity, PlaybackService::class.java))
            return
        }
        savePlayback()
        if (playbackStarted) playbackPosition = controller.currentPosition
        resumePlayback = controller.playWhenReady
        controller.release()
        player = null
        controllerRevision++
        if (stopService) activity.stopService(Intent(activity, PlaybackService::class.java))
    }

    private fun startPlayer() {
        if (video == null || player != null || pendingController != null) return
        val token = SessionToken(activity, ComponentName(activity, PlaybackService::class.java))
        val future = MediaController.Builder(activity, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    activity.runOnUiThread { handleDisconnected(controller) }
                }
            })
            .buildAsync()
        pendingController = future
        Futures.addCallback(
            future,
            object : FutureCallback<MediaController> {
                override fun onSuccess(controller: MediaController) {
                    if (pendingController !== future) {
                        controller.release()
                        return
                    }
                    attachController(controller)
                }

                override fun onFailure(failure: Throwable) {
                    activity.runOnUiThread {
                        if (pendingController !== future) return@runOnUiThread
                        pendingController = null
                        if (video == null || player != null || activity.isFinishing || activity.isDestroyed) {
                            return@runOnUiThread
                        }
                        playbackError = true
                    }
                }
            },
            { command -> handler.post(command) },
        )
    }

    private fun attachController(controller: MediaController) {
        pendingController = null
        if (activity.isDestroyed || activity.isFinishing || video == null || player != null) {
            controller.release()
            return
        }
        player = controller
        val current = controller.currentMediaItem
        val continuing = current != null && mediaId == current.mediaId &&
            controller.playbackState != Player.STATE_IDLE
        playbackStarted = continuing && (controller.playbackState == Player.STATE_READY ||
            controller.playbackState == Player.STATE_ENDED)
        videoFormat = selectedFormat(controller.currentTracks, C.TRACK_TYPE_VIDEO)
        audioFormat = selectedFormat(controller.currentTracks, C.TRACK_TYPE_AUDIO)
        isPlaying = controller.isPlaying
        isBuffering = controller.playbackState == Player.STATE_BUFFERING
        controller.setPlaybackSpeed(playbackSpeed)
        applyQualityLimit(controller)
        controller.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) playbackStarted = true
                else if (state == Player.STATE_ENDED) {
                    if (isLive) {
                        playbackError = true
                    } else {
                        savePlayback()
                        val completedId = mediaId
                        handler.post {
                            if (player === controller && mediaId == completedId &&
                                controller.currentMediaItem?.mediaId == completedId &&
                                controller.playWhenReady && controller.playbackState == Player.STATE_ENDED
                            ) callbacks.onVideoEnded()
                        }
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing && controller.playbackState != Player.STATE_BUFFERING) {
                    savePlayback()
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                videoFormat = selectedFormat(tracks, C.TRACK_TYPE_VIDEO)
                audioFormat = selectedFormat(tracks, C.TRACK_TYPE_AUDIO)
                tracksRevision++
            }

            override fun onPlayerError(error: PlaybackException) {
                if (video == null || player == null) return
                if (playbackStarted) playbackPosition = controller.currentPosition
                resumePlayback = controller.playWhenReady
                if (++sourceIndex < playbackSources.size) {
                    prepareSource(controller)
                } else {
                    sourceIndex = (playbackSources.size - 1).coerceAtLeast(0)
                    playbackError = true
                }
            }
        })
        if (!continuing) prepareSource(controller)
        else if (isLive && controller.playbackState == Player.STATE_ENDED) playbackError = true
        controllerRevision++
        scheduleTicks()
    }

    private fun handleDisconnected(controller: MediaController) {
        if (player !== controller) return
        if (playbackStarted) playbackPosition = controller.currentPosition
        resumePlayback = controller.playWhenReady
        player = null
        controllerRevision++
        handler.removeCallbacks(savePlaybackTick)
        handler.removeCallbacks(uiProgressTick)
        if (video == null || activity.isFinishing || activity.isDestroyed) return
        if (reconnectAttempted) {
            playbackError = true
            return
        }
        reconnectAttempted = true
        startPlayer()
    }

    private fun applyQualityLimit(controller: MediaController) {
        val height = PlaybackOptions.HEIGHTS[callbacks.playbackOptions.qualityIndex()]
        controller.trackSelectionParameters = controller.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, if (height == 0) Int.MAX_VALUE else height)
            .build()
    }

    private fun prepareSource(controller: MediaController) {
        if (playbackSources.isEmpty()) {
            playbackError = true
            return
        }
        val source = playbackSources[sourceIndex]
        val item = MediaItem.Builder().setMediaId(mediaId).setUri(source.url())
        if (source.type().contains("hls")) item.setMimeType(MimeTypes.APPLICATION_M3U8)
        else if (source.type().contains("dash")) item.setMimeType(MimeTypes.APPLICATION_MPD)
        if (isLive) controller.setMediaItem(item.build())
        else controller.setMediaItem(item.build(), playbackPosition)
        controller.playWhenReady = resumePlayback
        controller.prepare()
    }

    private fun scheduleTicks() {
        handler.removeCallbacks(savePlaybackTick)
        handler.removeCallbacks(uiProgressTick)
        if (video == null || player == null) return
        handler.postDelayed(savePlaybackTick, 15_000L)
        handler.post(uiProgressTick)
    }

    private fun savePlayback() {
        val controller = player ?: return
        val currentVideo = video ?: return
        if (isLive || !playbackStarted || controller.currentMediaItem?.mediaId != mediaId) return
        val duration = if (controller.duration > 0L) controller.duration else currentVideo.durationMs()
        val position = if (controller.playbackState == Player.STATE_ENDED && duration > 0L) {
            duration
        } else {
            controller.currentPosition
        }
        val seconds = position / 1000L
        if (seconds == lastWrittenTime || (seconds == 0L && lastWrittenTime < 0L)) return
        lastWrittenTime = seconds
        recordProgress(currentVideo, position, duration)
    }

    private fun recordProgress(item: Post.Block, position: Long, duration: Long) {
        if (item.videoId().isEmpty()) return
        callbacks.watchHistory.save(item, position, duration)
        callbacks.onSyncWatchProgress()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun launchExternal(block: Post.Block, app: PlaybackOptions.App, position: Long): Boolean {
        val source = callbacks.playbackOptions.sources(block)[0]
        val intent = app.intent(source, block.text(), position)
        if (app == PlaybackOptions.App.VIMU && intent.resolveActivity(activity.packageManager) == null) {
            intent.setPackage(PlaybackOptions.VIMU_RUSTORE)
        }
        return try {
            if (app == PlaybackOptions.App.JUST_PLUS) {
                JustPlusPlayback.configure(activity, callbacks.watchHistory, intent, block, position)
                activity.startActivity(intent)
            } else if (app == PlaybackOptions.App.OTHER) {
                if (activity.packageManager.queryIntentActivities(intent, 0).isEmpty()) {
                    throw ActivityNotFoundException()
                }
                activity.startActivity(
                    Intent.createChooser(intent, activity.getString(R.string.player_external_chooser))
                )
            } else {
                val previous = externalLaunch
                if (previous != null) {
                    // A replaced launch never reports a result, so the progress the
                    // outgoing player was given has to be kept here.
                    recordProgress(previous.video, previous.position, previous.video.durationMs())
                }
                externalLaunch = ExternalLaunch(app, block, position)
                externalPlayer.launch(intent)
            }
            true
        } catch (_: ActivityNotFoundException) {
            externalLaunch = null
            Toast.makeText(activity, activity.getString(R.string.player_external_not_found), Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun buildStreamStatsText(controller: MediaController): String {
        val none = activity.getString(R.string.player_stats_none)
        val v = videoFormat
        val a = audioFormat
        val vInfo = if (v == null) none else listOf(
            if (v.width > 0 && v.height > 0) "${v.width}×${v.height}" else none,
            if (v.frameRate > 0f) String.format(Locale.ROOT, "%.1f fps", v.frameRate) else none,
            codecName(v),
            bitrateLabel(v.bitrate),
        ).joinToString(" · ")
        val aInfo = if (a == null) none else listOf(
            codecName(a),
            if (a.channelCount > 0) activity.getString(R.string.player_stats_channels, a.channelCount) else none,
            if (a.sampleRate > 0) activity.getString(R.string.player_stats_khz, a.sampleRate / 1000f) else none,
            bitrateLabel(a.bitrate),
        ).joinToString(" · ")
        val buffered = (controller.bufferedPosition - controller.currentPosition).coerceAtLeast(0L)
        return "${activity.getString(R.string.player_stats_video)}  $vInfo\n" +
            "${activity.getString(R.string.player_stats_audio)}  $aInfo\n" +
            "${activity.getString(R.string.player_stats_buffer)}  ${activity.getString(R.string.player_stats_seconds, buffered / 1000f)}"
    }

    private fun formatTrackLabel(format: Format, index: Int): String {
        val parts = ArrayList<String>()
        if (!format.label.isNullOrBlank()) parts.add(format.label!!)
        val lang = format.language
        if (!lang.isNullOrBlank() && lang != "und") {
            val locale = Locale.forLanguageTag(lang)
            val display = locale.displayName.replaceFirstChar { it.titlecase(Locale.getDefault()) }
            if (display.isNotBlank() && parts.none { it.equals(display, ignoreCase = true) }) {
                parts.add(display)
            }
        }
        if (format.channelCount > 0) {
            parts.add(activity.getString(R.string.player_stats_channels, format.channelCount))
        }
        return if (parts.isEmpty()) "#$index" else parts.joinToString(" · ")
    }

    private fun codecName(format: Format): String {
        format.codecs?.let { return it }
        format.sampleMimeType?.let { return it.replaceFirst(Regex("^(video|audio)/"), "") }
        return activity.getString(R.string.player_stats_none)
    }

    private fun bitrateLabel(bps: Int): String {
        return if (bps > 0) {
            activity.getString(R.string.player_stats_kbps, Math.round(bps / 1000f))
        } else {
            activity.getString(R.string.player_stats_none)
        }
    }

    private fun selectedFormat(tracks: Tracks, type: Int): Format? {
        for (group in tracks.groups) {
            if (group.type != type) continue
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) return group.getTrackFormat(i)
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun fullscreen(enabled: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            val controller = activity.window.insetsController
            if (controller != null) {
                if (enabled) {
                    controller.systemBarsBehavior =
                        android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsets.Type.systemBars())
                } else {
                    controller.show(WindowInsets.Type.systemBars())
                }
            }
        } else {
            activity.window.decorView.systemUiVisibility = if (enabled) {
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            } else {
                0
            }
        }
        if (enabled) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

