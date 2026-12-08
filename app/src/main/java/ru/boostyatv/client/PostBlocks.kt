package ru.boostyatv.client


import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

@Composable
internal fun PostHeaderRow(
    post: Post,
    showBack: Boolean,
    isSaved: Boolean,
    onToggleSave: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val palette = BoostyTheme.palette
    val isTv = BoostyTheme.isTv
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (showBack) {
                BoostyIconButton(
                    iconRes = R.drawable.ic_back,
                    contentDescription = stringResource(R.string.nav_back),
                    onClick = onBack,
                    containerColor = palette.surfaceElevated.copy(alpha = 0.8f),
                )
            }
            Text(
                text = post.displayTitle(context),
                style = if (isTv) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineMedium,
                color = palette.ink,
                modifier = Modifier.weight(1f),
            )
            if (post.slug().isNotEmpty() && post.id().isNotEmpty()) {
                BoostyIconButton(
                    iconRes = if (isSaved) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark,
                    contentDescription = stringResource(R.string.post_watch_later_add),
                    onClick = onToggleSave,
                    containerColor = if (isSaved) palette.accentSoft else palette.surfaceElevated.copy(alpha = 0.8f),
                )
                if (!isTv) {
                    BoostyIconButton(
                        iconRes = R.drawable.ic_share,
                        contentDescription = stringResource(R.string.post_share),
                        onClick = {
                            val url = "${BoostyApi.ORIGIN}/${post.slug()}/posts/${post.id()}"
                            val share = android.content.Intent(android.content.Intent.ACTION_SEND)
                                .setType("text/plain")
                                .putExtra(android.content.Intent.EXTRA_SUBJECT, post.displayTitle(context))
                                .putExtra(android.content.Intent.EXTRA_TEXT, url)
                            context.startActivity(android.content.Intent.createChooser(share, null))
                        },
                        containerColor = palette.surfaceElevated.copy(alpha = 0.8f),
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BoostyAvatar(url = post.authorAvatar(), size = 30.dp)
            val meta = post.displayMetadata(context)
            val subtitle = when {
                post.author().isEmpty() -> meta
                meta.isEmpty() -> post.author()
                else -> "${post.author()}  ·  $meta"
            }
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.muted,
                )
            }
        }
    }
}

@Composable
internal fun PostArticleContent(
    post: Post,
    featuredIndex: Int,
    watchHistory: WatchHistory,
    progressRevision: Int,
    primaryPlayFocus: FocusRequester,
    localReactions: Map<String, Reactions>,
    pendingReactions: Map<String, Boolean>,
    onOpenPlayer: (Post, Post.Block, Boolean) -> Unit,
    onOpenTag: (Post, BoostyApi.Tag) -> Unit,
    onToggleWatched: (Post.Block, Boolean) -> Unit,
    onOpenPlaylist: (() -> Unit)?,
    onOpenReactionPicker: (String, Reactions) -> Unit,
) {
    val palette = BoostyTheme.palette
    var assignedPrimaryFocus = false

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (!post.allowed()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CardShape)
                    .background(palette.accentSoft)
                    .border(1.dp, palette.accent.copy(alpha = 0.4f), CardShape)
                    .padding(14.dp),
            ) {
                Text(
                    text = stringResource(R.string.post_access_required),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.accent,
                )
            }
        }

        if (featuredIndex >= 0) {
            val block = post.blocks()[featuredIndex]
            assignedPrimaryFocus = true
            VideoBlockCard(
                post = post,
                block = block,
                watchHistory = watchHistory,
                progressRevision = progressRevision,
                priority = true,
                playFocusRequester = primaryPlayFocus,
                onOpenPlayer = onOpenPlayer,
                onToggleWatched = onToggleWatched,
            )
        }

        if (onOpenPlaylist != null) {
            BoostyButton(
                text = stringResource(R.string.post_playlist_title),
                iconRes = R.drawable.ic_playlist,
                primary = false,
                onClick = onOpenPlaylist,
            )
        }

        if (post.tags().isNotEmpty() && post.slug().isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(post.tags(), key = { it.id() }) { tag ->
                    BoostyActionChip(
                        text = "#${tag.name()}",
                        iconRes = R.drawable.ic_tag,
                        onClick = { onOpenTag(post, tag) },
                    )
                }
            }
        }

        post.blocks().forEachIndexed { index, block ->
            if (index == featuredIndex) return@forEachIndexed
            when (block.kind()) {
                "text" -> {
                    Text(
                        text = block.text(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = palette.ink.copy(alpha = 0.92f),
                    )
                }
                "image" -> {
                    BoostyArtworkImage(
                        url = block.image(),
                        size = Artwork.PREVIEW,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 180.dp, max = if (BoostyTheme.isTv) 320.dp else 280.dp)
                            .clip(CardShape)
                            .border(1.dp, palette.hairline, CardShape),
                    )
                }
                "video" -> {
                    val usePrimaryFocus = !assignedPrimaryFocus && block.sources().isNotEmpty()
                    if (usePrimaryFocus) assignedPrimaryFocus = true
                    VideoBlockCard(
                        post = post,
                        block = block,
                        watchHistory = watchHistory,
                        progressRevision = progressRevision,
                        priority = usePrimaryFocus,
                        playFocusRequester = if (usePrimaryFocus) primaryPlayFocus else null,
                        onOpenPlayer = onOpenPlayer,
                        onToggleWatched = onToggleWatched,
                    )
                }
            }
        }

        if (post.allowed() && !post.reactionsDisabled() && post.slug().isNotEmpty()) {
            ReactionsBar(
                reactions = localReactions[""] ?: post.reactions(),
                pending = pendingReactions[""] == true,
                onClick = { onOpenReactionPicker("", post.reactions()) },
            )
        }
    }
}

@Composable
private fun VideoBlockCard(
    post: Post,
    block: Post.Block,
    watchHistory: WatchHistory,
    progressRevision: Int,
    priority: Boolean,
    playFocusRequester: FocusRequester?,
    onOpenPlayer: (Post, Post.Block, Boolean) -> Unit,
    onToggleWatched: (Post.Block, Boolean) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val palette = BoostyTheme.palette
    val isTv = BoostyTheme.isTv
    val progress = remember(block.videoId(), progressRevision) { watchHistory.get(block) }
    val resumeMs = progress.resume()
    val durationLabel = remember(block.durationMs(), progress.duration()) {
        formatDurationShort(progress.duration().takeIf { it > 0L } ?: block.durationMs())
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (block.image().isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = if (isTv) 290.dp else 240.dp)
                    .aspectRatio(16f / 9f)
                    .clip(CardShape)
                    .border(1.dp, palette.hairline, CardShape),
            ) {
                BoostyArtworkImage(
                    url = block.image(),
                    size = Artwork.PREVIEW,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    priority = priority,
                    placeholderIcon = R.drawable.ic_play,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA08090D)))
                        )
                )
                if (durationLabel.isNotEmpty()) {
                    Text(
                        text = durationLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.ink,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 10.dp, bottom = if (progress.percentage() > 0) 11.dp else 10.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(palette.badgeBg)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                if (progress.percentage() > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .align(Alignment.BottomStart)
                            .background(Color(0x55FFFFFF)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((progress.percentage() / 100f).coerceIn(0.02f, 1f))
                                .fillMaxHeight()
                                .background(palette.accent),
                        )
                    }
                }
            }
        }

        if (block.sources().isEmpty()) {
            Text(
                text = stringResource(R.string.post_video_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted,
            )
        } else {
            val downloadOptions = remember(block.videoId(), block.sources()) {
                VideoDownloader.availableOptions(block.sources())
            }
            var showDownloadSheet by remember { mutableStateOf(false) }
            val videoTitle = remember(block.text(), post.id()) {
                block.text().ifBlank { post.displayTitle(context) }
            }
            val defaultPlayLabel = stringResource(if (isTv) R.string.post_play else R.string.post_play_from_start)
            val playLabel = if (resumeMs > 0L) {
                stringResource(R.string.post_continue_watching, TimeFormat.format(context, resumeMs))
            } else {
                defaultPlayLabel
            }
            if (isTv) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BoostyButton(
                        text = playLabel,
                        iconRes = R.drawable.ic_play,
                        primary = true,
                        onClick = { onOpenPlayer(post, block, false) },
                        modifier = Modifier
                            .weight(1f)
                            .then(if (playFocusRequester != null) Modifier.focusRequester(playFocusRequester) else Modifier),
                    )
                    if (resumeMs > 0L) {
                        BoostyButton(
                            text = stringResource(R.string.post_play_from_start),
                            primary = false,
                            onClick = { onOpenPlayer(post, block, true) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (downloadOptions.isNotEmpty()) {
                        BoostyButton(
                            text = stringResource(R.string.post_download),
                            iconRes = R.drawable.ic_download,
                            primary = false,
                            onClick = { showDownloadSheet = true },
                        )
                    }
                }
            } else {
                BoostyButton(
                    text = playLabel,
                    iconRes = R.drawable.ic_play,
                    primary = true,
                    onClick = { onOpenPlayer(post, block, false) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (resumeMs > 0L || downloadOptions.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (resumeMs > 0L) {
                            BoostyButton(
                                text = stringResource(R.string.post_play_from_start),
                                primary = false,
                                onClick = { onOpenPlayer(post, block, true) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (downloadOptions.isNotEmpty()) {
                            BoostyButton(
                                text = stringResource(R.string.post_download),
                                iconRes = R.drawable.ic_download,
                                primary = false,
                                onClick = { showDownloadSheet = true },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            val isWatched = progress.percentage() >= 95
            if (block.videoId().isNotEmpty() && (progress.duration() > 0L || block.durationMs() > 0L)) {
                BoostyButton(
                    text = stringResource(if (isWatched) R.string.post_mark_unwatched else R.string.post_mark_watched),
                    iconRes = R.drawable.ic_check_circle,
                    primary = false,
                    onClick = { onToggleWatched(block, !isWatched) },
                    modifier = if (isTv) Modifier else Modifier.fillMaxWidth(),
                )
            }

            if (showDownloadSheet) {
                BoostyOverlaySheet(
                    title = stringResource(R.string.post_download_title),
                    subtitle = videoTitle,
                    onDismiss = { showDownloadSheet = false },
                ) {
                    downloadOptions.forEach { option ->
                        BoostySheetOption(
                            label = option.label,
                            iconRes = R.drawable.ic_download,
                            onClick = {
                                showDownloadSheet = false
                                val started = VideoDownloader.enqueue(context, videoTitle, option, post, block)
                                val message = if (started) {
                                    resources.getString(R.string.post_download_started, option.label)
                                } else {
                                    resources.getString(R.string.post_download_failed)
                                }
                                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                }
            }
        }
    }
}

