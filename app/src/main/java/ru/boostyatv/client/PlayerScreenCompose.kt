package ru.boostyatv.client


import android.graphics.Color as AndroidColor
import android.view.KeyEvent
import android.view.View
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
internal fun PlayerScreenView(
    controller: PlayerSessionController,
    options: PlaybackOptions,
    inPictureInPicture: Boolean = false,
    playlist: PostPlaylist? = null,
    onSelectPlaylistVideo: (Int) -> Unit = {},
    onPlayPrevious: (() -> Unit)? = null,
    onPlayNext: (() -> Unit)? = null,
    onRetryLive: (() -> Unit)? = null,
    onVideoSurface: (View?) -> Unit = {},
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val palette = BoostyTheme.palette
    val isTv = BoostyTheme.isTv

    var controlsVisible by remember { mutableStateOf(true) }
    var interactionNonce by remember { mutableIntStateOf(0) }
    var menuPage by remember { mutableStateOf<PlayerMenuPage?>(null) }
    var showSeekTimeDialog by remember { mutableStateOf(false) }
    var showPlaylist by remember { mutableStateOf(false) }
    var seekError by remember { mutableStateOf<String?>(null) }
    var transientFeedback by remember { mutableStateOf<String?>(null) }
    var feedbackNonce by remember { mutableIntStateOf(0) }
    var accumulatedSeekSec by remember { mutableIntStateOf(0) }
    var containerWidthPx by remember { mutableIntStateOf(1) }

    val rootFocus = remember { FocusRequester() }
    val playButtonFocus = remember { FocusRequester() }

    fun bumpControls() {
        controlsVisible = true
        interactionNonce++
    }

    fun showFeedback(text: String) {
        transientFeedback = text
        feedbackNonce++
    }

    fun stepSeek(deltaSec: Int) {
        if (controller.isLive) return
        controller.seekBy(deltaSec * 1000L)
        accumulatedSeekSec = if (
            (accumulatedSeekSec > 0 && deltaSec > 0) || (accumulatedSeekSec < 0 && deltaSec < 0)
        ) {
            accumulatedSeekSec + deltaSec
        } else {
            deltaSec
        }
        val sign = if (accumulatedSeekSec > 0) "+" else "−"
        showFeedback("$sign${kotlin.math.abs(accumulatedSeekSec)} с")
    }

    // Auto-hide HUD while playing
    LaunchedEffect(controlsVisible, interactionNonce, controller.isPlaying, menuPage, showSeekTimeDialog, showPlaylist) {
        if (controlsVisible && controller.isPlaying && menuPage == null && !showSeekTimeDialog && !showPlaylist) {
            delay(if (isTv) 7000L else 4500L)
            controlsVisible = false
        }
    }

    LaunchedEffect(feedbackNonce) {
        if (transientFeedback != null) {
            delay(950L)
            transientFeedback = null
            accumulatedSeekSec = 0
        }
    }

    LaunchedEffect(controlsVisible, menuPage, showSeekTimeDialog, showPlaylist, controller.isBuffering) {
        if (isTv && menuPage == null && !showSeekTimeDialog && !showPlaylist) {
            if (controlsVisible && !controller.isBuffering) {
                withFrameNanos { }
                runCatching { playButtonFocus.requestFocus() }
            } else if (!controlsVisible) {
                runCatching { rootFocus.requestFocus() }
            }
        }
    }

    BackHandler(enabled = isTv && controlsVisible && menuPage == null && !showSeekTimeDialog && !controller.playbackError) {
        controlsVisible = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                val code = native.keyCode
                if (menuPage != null || showSeekTimeDialog || showPlaylist) return@onPreviewKeyEvent false

                if (keyEvent.type == KeyEventType.KeyDown) {
                    when (code) {
                        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> {
                            if (native.repeatCount == 0) {
                                bumpControls()
                                menuPage = PlayerMenuPage.MAIN
                            }
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                            controller.togglePlayPause()
                            bumpControls()
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY -> {
                            controller.player?.play()
                            bumpControls()
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                            controller.player?.pause()
                            bumpControls()
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_NEXT -> {
                            val action = if (code == KeyEvent.KEYCODE_MEDIA_PREVIOUS) onPlayPrevious else onPlayNext
                            if (action != null && native.repeatCount == 0) {
                                action()
                                bumpControls()
                            }
                            return@onPreviewKeyEvent action != null
                        }
                        KeyEvent.KEYCODE_MEDIA_REWIND -> {
                            if (controller.isLive) return@onPreviewKeyEvent true
                            controller.seekBy(-10_000L)
                            showFeedback(resources.getString(R.string.player_seek_back_short))
                            bumpControls()
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                            if (controller.isLive) return@onPreviewKeyEvent true
                            controller.seekBy(10_000L)
                            showFeedback(resources.getString(R.string.player_seek_forward_short))
                            bumpControls()
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            if (!controlsVisible) {
                                val step = when {
                                    native.repeatCount >= 8 -> -30
                                    native.repeatCount >= 3 -> -15
                                    else -> -10
                                }
                                stepSeek(step)
                                bumpControls()
                                return@onPreviewKeyEvent true
                            }
                            interactionNonce++
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (!controlsVisible) {
                                val step = when {
                                    native.repeatCount >= 8 -> 30
                                    native.repeatCount >= 3 -> 15
                                    else -> 10
                                }
                                stepSeek(step)
                                bumpControls()
                                return@onPreviewKeyEvent true
                            }
                            interactionNonce++
                        }
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            if (!controlsVisible) {
                                bumpControls()
                                return@onPreviewKeyEvent true
                            }
                            interactionNonce++
                        }
                    }
                }
                false
            }
            .onSizeChanged { containerWidthPx = it.width.coerceAtLeast(1) }
            .pointerInput(isTv, inPictureInPicture) {
                if (isTv || inPictureInPicture) return@pointerInput
                detectTapGestures(
                    onTap = {
                        if (controlsVisible) controlsVisible = false else bumpControls()
                    },
                    onDoubleTap = { offset ->
                        val isLeft = offset.x < containerWidthPx * 0.45f
                        val isRight = offset.x > containerWidthPx * 0.55f
                        when {
                            isLeft -> stepSeek(-10)
                            isRight -> stepSeek(10)
                            else -> controller.togglePlayPause()
                        }
                    },
                )
            },
    ) {
        // Video surface via Media3 PlayerView without default legacy chrome
        val revision = controller.controllerRevision
        val resize = controller.resizeMode
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    setBackgroundColor(AndroidColor.BLACK)
                    keepScreenOn = true
                    setKeepContentOnPlayerReset(true)
                    resizeMode = resize
                    player = controller.player
                }.also { onVideoSurface(it) }
            },
            update = { view ->
                if (view.player !== controller.player) {
                    view.player = controller.player
                }
                if (view.resizeMode != resize) {
                    view.resizeMode = resize
                }
                @Suppress("UNUSED_EXPRESSION")
                revision
            },
            modifier = Modifier.fillMaxSize(),
        )
        DisposableEffect(Unit) {
            onDispose { onVideoSurface(null) }
        }

        // Buffering spinner
        if (controller.isBuffering) {
            CircularProgressIndicator(
                color = palette.accent,
                strokeWidth = 3.5.dp,
                modifier = Modifier
                    .size(46.dp)
                    .align(Alignment.Center),
            )
        }

        // Transient seek badge (-10s / +10s)
        AnimatedVisibility(
            visible = transientFeedback != null,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(220)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 28.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(PillShape)
                    .background(Color(0xCC0D0E12))
                    .border(1.dp, palette.hairline, PillShape)
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text(
                    text = transientFeedback.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.ink,
                )
            }
        }

        // Stream stats monospace badge
        if (controller.showStreamStats && controller.streamStatsText.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(
                        start = if (isTv) 32.dp else 16.dp,
                        top = if (controlsVisible) (if (isTv) 86.dp else 72.dp) else 20.dp,
                    )
                    .clip(ControlShape)
                    .background(Color(0xD80D0E12))
                    .border(1.dp, palette.hairline, ControlShape)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    text = controller.streamStatsText,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = Color.White,
                )
            }
        }

        // Cinema HUD Overlay
        AnimatedVisibility(
            visible = controlsVisible && !inPictureInPicture,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top gradient scrim + header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xCC07080B), Color(0x5507080B), Color.Transparent),
                            )
                        )
                        .padding(
                            start = if (isTv) 36.dp else 16.dp,
                            end = if (isTv) 36.dp else 16.dp,
                            top = if (isTv) 24.dp else 16.dp,
                            bottom = 32.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!isTv) {
                        BoostyIconButton(
                            iconRes = R.drawable.ic_back,
                            contentDescription = stringResource(R.string.nav_back),
                            onClick = onBack,
                            containerColor = Color(0x88151720),
                        )
                    }
                    val playlistPosition = playlist?.let {
                        stringResource(R.string.post_playlist_position, it.currentIndex + 1, it.videos.size)
                    }
                    val subtitle = listOfNotNull(controller.videoAuthor.ifBlank { null }, playlistPosition).joinToString(" · ")
                    Column(modifier = Modifier.weight(1f)) {
                        if (controller.videoTitle.isNotEmpty()) {
                            Text(
                                text = controller.videoTitle,
                                style = if (isTv) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (subtitle.isNotEmpty()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.72f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (playlist != null) {
                        BoostyIconButton(
                            iconRes = R.drawable.ic_playlist,
                            contentDescription = stringResource(R.string.player_open_playlist, playlistPosition.orEmpty()),
                            onClick = { showPlaylist = true },
                            containerColor = Color(0x88151720),
                        )
                    }

                    if (kotlin.math.abs(controller.playbackSpeed - 1f) > 0.01f) {
                        Box(
                            modifier = Modifier
                                .clip(PillShape)
                                .background(palette.accentSoft)
                                .border(1.dp, palette.accent.copy(alpha = 0.55f), PillShape)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = "${controller.playbackSpeed}×",
                                style = MaterialTheme.typography.labelLarge,
                                color = palette.accent,
                            )
                        }
                    }

                    BoostyIconButton(
                        iconRes = R.drawable.ic_settings,
                        contentDescription = stringResource(R.string.player_settings),
                        onClick = {
                            bumpControls()
                            menuPage = PlayerMenuPage.MAIN
                        },
                        containerColor = Color(0x88151720),
                    )
                }

                // Center Transport Controls
                if (!controller.isBuffering) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(if (isTv) 28.dp else 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onPlayPrevious != null) {
                            PlayerTransportButton(
                                iconRes = R.drawable.ic_skip_previous,
                                contentDescription = stringResource(R.string.player_previous_video),
                                size = if (isTv) 50.dp else 40.dp,
                                iconSize = 24.dp,
                                primary = false,
                                onClick = {
                                    onPlayPrevious()
                                    bumpControls()
                                }
                            )
                        }
                        if (!controller.isLive) PlayerTransportButton(
                            iconRes = R.drawable.ic_replay_10,
                            contentDescription = stringResource(R.string.player_seek_back_10),
                            size = if (isTv) 54.dp else 48.dp,
                            iconSize = 26.dp,
                            primary = false,
                            onClick = {
                                controller.seekBy(-10_000L)
                                showFeedback(resources.getString(R.string.player_seek_back_short))
                                bumpControls()
                            },
                        )
                        PlayerTransportButton(
                            iconRes = if (controller.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                            contentDescription = stringResource(R.string.player_play_pause),
                            size = if (isTv) 68.dp else 62.dp,
                            iconSize = 32.dp,
                            primary = true,
                            focusRequester = playButtonFocus,
                            onClick = {
                                controller.togglePlayPause()
                                bumpControls()
                            },
                        )
                        if (!controller.isLive) PlayerTransportButton(
                            iconRes = R.drawable.ic_forward_10,
                            contentDescription = stringResource(R.string.player_seek_forward_10),
                            size = if (isTv) 54.dp else 48.dp,
                            iconSize = 26.dp,
                            primary = false,
                            onClick = {
                                stepSeek(10)
                                bumpControls()
                            },
                        )
                        if (onPlayNext != null) {
                            PlayerTransportButton(
                                iconRes = R.drawable.ic_skip_next,
                                contentDescription = stringResource(R.string.player_next_video),
                                size = if (isTv) 50.dp else 44.dp,
                                iconSize = 24.dp,
                                primary = false,
                                onClick = {
                                    bumpControls()
                                    onPlayNext()
                                },
                            )
                        }
                    }
                }

                // Bottom gradient scrim + SeekBar + timecodes
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color(0x7007080B), Color(0xD807080B)),
                            )
                        )
                        .padding(
                            start = if (isTv) 36.dp else 16.dp,
                            end = if (isTv) 36.dp else 16.dp,
                            top = 32.dp,
                            bottom = if (isTv) 28.dp else 20.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (controller.isLive) {
                        Text(
                            text = stringResource(R.string.live_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            modifier = Modifier
                                .clip(PillShape)
                                .background(Color(0xFFAE252B))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    } else {
                        PlayerSeekBar(
                            positionMs = controller.currentPositionMs,
                            bufferedMs = controller.bufferedPositionMs,
                            durationMs = controller.durationMs,
                            onSeek = { target ->
                                controller.seekTo(target)
                                bumpControls()
                            },
                            onStep = { delta ->
                                controller.seekBy(delta)
                                bumpControls()
                            },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = TimeFormat.format(context, controller.currentPositionMs),
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                            )
                            Text(
                                text = TimeFormat.format(context, controller.durationMs),
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White.copy(alpha = 0.72f),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPlaylist && playlist != null && !inPictureInPicture) {
        PostPlaylistSheet(
            videos = playlist.videos,
            currentIndex = playlist.currentIndex,
            onSelect = { index ->
                showPlaylist = false
                onSelectPlaylistVideo(index)
                bumpControls()
            },
            onDismiss = {
                showPlaylist = false
                bumpControls()
            },
        )
    }

    // Modern right-side Player Settings Sheet (replaces all legacy AlertDialogs)
    menuPage?.let { page ->
        PlayerSettingsOverlay(
            page = page,
            controller = controller,
            options = options,
            onNavigate = { menuPage = it },
            onOpenSeekTime = {
                menuPage = null
                seekError = null
                showSeekTimeDialog = true
            },
            onDismiss = {
                menuPage = null
                bumpControls()
            },
        )
    }

    if (showSeekTimeDialog) {
        BoostyTextInputDialog(
            title = stringResource(R.string.player_seek_time),
            initialValue = TimeFormat.format(context, controller.currentPositionMs),
            placeholder = stringResource(R.string.player_seek_hint),
            confirmLabel = stringResource(R.string.player_seek_go),
            errorText = seekError,
            keyboardType = KeyboardType.Text,
            onConfirm = { raw ->
                val parsed = TimeFormat.parse(raw)
                val max = controller.durationMs
                if (parsed < 0L || (max > 0L && parsed > max)) {
                    seekError = resources.getString(R.string.player_seek_error)
                } else {
                    seekError = null
                    showSeekTimeDialog = false
                    controller.seekTo(parsed)
                    bumpControls()
                }
            },
            onDismiss = {
                showSeekTimeDialog = false
                bumpControls()
            },
        )
    }

    if (controller.playbackError) {
        BoostyConfirmDialog(
            title = stringResource(R.string.player_settings),
            message = stringResource(if (controller.isLive) R.string.live_playback_failed else R.string.player_error_playback),
            confirmLabel = stringResource(if (onRetryLive != null) R.string.retry else R.string.player_error_go_to_post),
            dismissLabel = if (onRetryLive != null) stringResource(R.string.nav_back) else null,
            onConfirm = onRetryLive ?: onBack,
            onDismiss = onBack,
        )
    }
}

@Composable
private fun PlayerTransportButton(
    iconRes: Int,
    contentDescription: String,
    size: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp,
    primary: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    val palette = BoostyTheme.palette
    val isTv = BoostyTheme.isTv
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused && isTv) 1.12f else 1f,
        animationSpec = tween(130, easing = FastOutSlowInEasing),
        label = "transportScale",
    )
    val bg by animateColorAsState(
        targetValue = when {
            primary && focused -> Color(0xFFFF936B)
            primary -> palette.accent
            focused -> Color(0xCC272B3B)
            else -> Color(0x9912141B)
        },
        animationSpec = tween(130),
        label = "transportBg",
    )
    Box(
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .size(size)
            .clip(CircleShape)
            .background(bg)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else Color(0x33FFFFFF),
                shape = CircleShape,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = if (primary) palette.accentOnColor else Color.White,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun PlayerSeekBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    onStep: (Long) -> Unit,
) {
    val palette = BoostyTheme.palette
    val density = LocalDensity.current
    var focused by remember { mutableStateOf(false) }
    var barWidthPx by remember { mutableIntStateOf(1) }

    val playedFraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bufferedFraction = if (durationMs > 0L) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    val trackHeight by animateDpAsState(
        targetValue = if (focused) 8.dp else 5.dp,
        animationSpec = tween(130),
        label = "seekTrackH",
    )
    val thumbSize by animateDpAsState(
        targetValue = if (focused) 18.dp else 13.dp,
        animationSpec = tween(130),
        label = "seekThumb",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .onSizeChanged { barWidthPx = it.width.coerceAtLeast(1) }
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown) {
                    when (keyEvent.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            onStep(-10_000L)
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            onStep(10_000L)
                            return@onPreviewKeyEvent true
                        }
                    }
                }
                false
            }
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    if (durationMs > 0L) {
                        val frac = (offset.x / barWidthPx).coerceIn(0f, 1f)
                        onSeek((durationMs * frac).toLong())
                    }
                }
            }
            .pointerInput(durationMs) {
                detectHorizontalDragGestures { change, _ ->
                    if (durationMs > 0L) {
                        val frac = (change.position.x / barWidthPx).coerceIn(0f, 1f)
                        onSeek((durationMs * frac).toLong())
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .clip(PillShape)
                .background(Color(0x40FFFFFF)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(bufferedFraction)
                    .fillMaxHeight()
                    .background(Color(0x66FFFFFF)),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(playedFraction)
                    .fillMaxHeight()
                    .background(palette.accent),
            )
        }

        val thumbOffsetDp = with(density) {
            ((barWidthPx * playedFraction) - (thumbSize.toPx() / 2f))
                .coerceIn(0f, (barWidthPx - thumbSize.toPx()).coerceAtLeast(0f))
                .toDp()
        }
        Box(
            modifier = Modifier
                .offset(x = thumbOffsetDp)
                .size(thumbSize)
                .clip(CircleShape)
                .background(if (focused) Color.White else palette.accent)
                .border(if (focused) 2.dp else 0.dp, palette.accent, CircleShape),
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerSettingsOverlay(
    page: PlayerMenuPage,
    controller: PlayerSessionController,
    options: PlaybackOptions,
    onNavigate: (PlayerMenuPage) -> Unit,
    onOpenSeekTime: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val qualityLabels = remember(context) { PlaybackOptions.qualityLabels(context).toList() }
    val speeds = remember { listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f) }
    val speedLabels = remember(context) {
        listOf(
            resources.getString(R.string.player_speed_05),
            resources.getString(R.string.player_speed_075),
            resources.getString(R.string.player_speed_normal),
            resources.getString(R.string.player_speed_125),
            resources.getString(R.string.player_speed_150),
            resources.getString(R.string.player_speed_175),
            resources.getString(R.string.player_speed_200),
        )
    }
    val frameModes = remember(context) {
        listOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT to resources.getString(R.string.player_frame_fit),
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM to resources.getString(R.string.player_frame_zoom),
            AspectRatioFrameLayout.RESIZE_MODE_FILL to resources.getString(R.string.player_frame_fill),
        )
    }

    val title = when (page) {
        PlayerMenuPage.MAIN -> stringResource(R.string.player_settings)
        PlayerMenuPage.QUALITY -> stringResource(R.string.settings_quality)
        PlayerMenuPage.SPEED -> stringResource(R.string.player_speed)
        PlayerMenuPage.AUDIO -> stringResource(R.string.player_audio_track)
        PlayerMenuPage.SUBTITLES -> stringResource(R.string.player_subtitles)
        PlayerMenuPage.FRAME_SIZE -> stringResource(R.string.player_frame_size)
    }

    val firstFocus = remember(page) { FocusRequester() }

    BoostyOverlaySheet(
        initialFocus = firstFocus,
        title = title,
        onDismiss = { if (page == PlayerMenuPage.MAIN) onDismiss() else onNavigate(PlayerMenuPage.MAIN) },
        footer = if (page != PlayerMenuPage.MAIN) {
            {
                BoostyButton(
                    text = stringResource(R.string.nav_back),
                    primary = false,
                    onClick = { onNavigate(PlayerMenuPage.MAIN) },
                )
            }
        } else null,
    ) {
        when (page) {
            PlayerMenuPage.MAIN -> {
                BoostySheetOption(
                    label = stringResource(R.string.settings_quality),
                    trailingText = qualityLabels.getOrElse(options.qualityIndex()) { qualityLabels.first() },
                    iconRes = R.drawable.ic_tune,
                    focusRequester = firstFocus,
                    onClick = { onNavigate(PlayerMenuPage.QUALITY) },
                )
                if (!controller.isLive) BoostySheetOption(
                    label = stringResource(R.string.player_speed),
                    trailingText = "${controller.playbackSpeed}×",
                    iconRes = R.drawable.ic_speed,
                    onClick = { onNavigate(PlayerMenuPage.SPEED) },
                )
                BoostySheetOption(
                    label = stringResource(R.string.player_audio_track),
                    iconRes = R.drawable.ic_audiotrack,
                    onClick = {
                        if (controller.tracksFor(C.TRACK_TYPE_AUDIO).size <= 1) {
                            Toast.makeText(context, resources.getString(R.string.player_no_tracks), Toast.LENGTH_SHORT).show()
                        } else {
                            onNavigate(PlayerMenuPage.AUDIO)
                        }
                    },
                )
                BoostySheetOption(
                    label = stringResource(R.string.player_subtitles),
                    iconRes = R.drawable.ic_subtitles,
                    onClick = {
                        if (controller.tracksFor(C.TRACK_TYPE_TEXT).size <= 1) {
                            Toast.makeText(context, resources.getString(R.string.player_no_tracks), Toast.LENGTH_SHORT).show()
                        } else {
                            onNavigate(PlayerMenuPage.SUBTITLES)
                        }
                    },
                )
                BoostySheetOption(
                    label = stringResource(R.string.player_frame_size),
                    trailingText = frameModes.firstOrNull { it.first == controller.resizeMode }?.second,
                    iconRes = R.drawable.ic_aspect_ratio,
                    onClick = { onNavigate(PlayerMenuPage.FRAME_SIZE) },
                )
                if (!controller.isLive) BoostySheetOption(
                    label = stringResource(R.string.player_seek_time),
                    iconRes = R.drawable.ic_history,
                    onClick = onOpenSeekTime,
                )
                if (!controller.isLive) BoostySheetOption(
                    label = stringResource(R.string.player_from_start),
                    iconRes = R.drawable.ic_replay_10,
                    onClick = {
                        controller.seekTo(0L)
                        onDismiss()
                    },
                )
                BoostySheetOption(
                    label = stringResource(
                        if (controller.showStreamStats) R.string.player_hide_stats else R.string.player_stream_stats
                    ),
                    iconRes = R.drawable.ic_stats,
                    selected = controller.showStreamStats,
                    onClick = {
                        controller.toggleStreamStats()
                        onDismiss()
                    },
                )
            }

            PlayerMenuPage.QUALITY -> {
                val selectedIdx = options.qualityIndex()
                qualityLabels.forEachIndexed { idx, label ->
                    BoostySheetOption(
                        label = label,
                        selected = idx == selectedIdx,
                        focusRequester = if (idx == selectedIdx) firstFocus else null,
                        onClick = {
                            controller.setQualityIndex(idx)
                            onDismiss()
                        },
                    )
                }
            }

            PlayerMenuPage.SPEED -> {
                val selectedIndex = speeds.indexOfFirst { kotlin.math.abs(it - controller.playbackSpeed) < 0.001f }
                speeds.forEachIndexed { idx, value ->
                    val selected = idx == selectedIndex
                    BoostySheetOption(
                        label = speedLabels[idx],
                        selected = selected,
                        focusRequester = if (idx == selectedIndex.coerceAtLeast(0)) firstFocus else null,
                        onClick = {
                            controller.setSpeed(value)
                            onDismiss()
                        },
                    )
                }
            }

            PlayerMenuPage.AUDIO -> {
                val tracks = remember(controller.tracksRevision) { controller.tracksFor(C.TRACK_TYPE_AUDIO) }
                val focusIndex = tracks.indexOfFirst { it.selected }.coerceAtLeast(0)
                tracks.forEachIndexed { idx, track ->
                    BoostySheetOption(
                        label = track.label,
                        selected = track.selected,
                        focusRequester = if (idx == focusIndex) firstFocus else null,
                        onClick = {
                            controller.selectTrack(C.TRACK_TYPE_AUDIO, track)
                            onDismiss()
                        },
                    )
                }
            }

            PlayerMenuPage.SUBTITLES -> {
                val tracks = remember(controller.tracksRevision) { controller.tracksFor(C.TRACK_TYPE_TEXT) }
                val focusIndex = tracks.indexOfFirst { it.selected }.coerceAtLeast(0)
                tracks.forEachIndexed { idx, track ->
                    BoostySheetOption(
                        label = track.label,
                        selected = track.selected,
                        focusRequester = if (idx == focusIndex) firstFocus else null,
                        onClick = {
                            controller.selectTrack(C.TRACK_TYPE_TEXT, track)
                            onDismiss()
                        },
                    )
                }
            }

            PlayerMenuPage.FRAME_SIZE -> {
                val focusIndex = frameModes.indexOfFirst { it.first == controller.resizeMode }.coerceAtLeast(0)
                frameModes.forEachIndexed { idx, (mode, label) ->
                    val selected = mode == controller.resizeMode
                    BoostySheetOption(
                        label = label,
                        selected = selected,
                        focusRequester = if (idx == focusIndex) firstFocus else null,
                        onClick = {
                            controller.setFrameResizeMode(mode)
                            onDismiss()
                        },
                    )
                }
            }
        }
    }
}
