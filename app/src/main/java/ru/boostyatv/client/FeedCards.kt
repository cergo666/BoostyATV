package ru.boostyatv.client


import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

@Composable
internal fun PostFeedCard(
    post: Post,
    progressPercent: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocusArtwork: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val isTv = BoostyTheme.isTv
    val fallbackAuthor = stringResource(R.string.post_app_name)
    val videoSuffix = stringResource(R.string.post_video_suffix)

    val titleText = remember(post.id(), post.title()) { post.displayTitle(context) }
    val authorText = remember(post.id(), post.author(), fallbackAuthor) {
        post.author().ifEmpty { fallbackAuthor }
    }
    val details = remember(post.id(), post.published(), post.views()) {
        post.displayMetadata(context)
    }
    val subtitleText = remember(authorText, details) {
        if (details.isEmpty()) authorText else "$authorText  ·  $details"
    }
    val durationLabel = remember(post.id()) { formatDurationShort(post.primaryDurationMs()) }
    val description = remember(titleText, authorText, details, videoSuffix, post.id()) {
        buildString {
            append(titleText)
            append(", ")
            append(authorText)
            if (details.isNotEmpty()) {
                append(", ")
                append(details)
            }
            if (post.hasVideo()) append(videoSuffix)
        }
    }

    if (isTv) {
        TvPostFeedCard(
            coverUrl = post.cover(),
            hasVideo = post.hasVideo(),
            authorAvatar = post.authorAvatar(),
            titleText = titleText,
            subtitleText = subtitleText,
            durationLabel = durationLabel,
            description = description,
            progressPercent = progressPercent,
            onClick = onClick,
            onFocusArtwork = onFocusArtwork,
            modifier = modifier,
        )
    } else {
        PhonePostFeedCard(
            coverUrl = post.cover(),
            hasVideo = post.hasVideo(),
            authorAvatar = post.authorAvatar(),
            titleText = titleText,
            subtitleText = subtitleText,
            durationLabel = durationLabel,
            description = description,
            progressPercent = progressPercent,
            onClick = onClick,
            modifier = modifier,
        )
    }
}

@Composable
private fun TvPostFeedCard(
    coverUrl: String,
    hasVideo: Boolean,
    authorAvatar: String,
    titleText: String,
    subtitleText: String,
    durationLabel: String,
    description: String,
    progressPercent: Int,
    onClick: () -> Unit,
    onFocusArtwork: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = BoostyTheme.palette
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.055f else 1f,
        animationSpec = tween(140, easing = FastOutSlowInEasing),
        label = "cardScale",
    )
    val elevated = focused || scale > 1.001f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (elevated) Modifier.zIndex(2f) else Modifier)
            .semantics { contentDescription = description }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused && coverUrl.isNotEmpty()) onFocusArtwork(coverUrl)
            }
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .then(
                    if (elevated) {
                        Modifier
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            .shadow(
                                elevation = if (focused) 18.dp else 0.dp,
                                shape = CardShape,
                                ambientColor = palette.accent.copy(alpha = 0.6f),
                                spotColor = Color.White.copy(alpha = 0.45f),
                            )
                    } else {
                        Modifier
                    }
                )
                .clip(CardShape)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) palette.focusRing else palette.hairline,
                    shape = CardShape,
                ),
        ) {
            VideoCoverArtwork(
                coverUrl = coverUrl,
                hasVideo = hasVideo,
                durationLabel = durationLabel,
                progressPercent = progressPercent,
            )
        }

        Spacer(Modifier.height(10.dp))

        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 2.dp),
        ) {
            BoostyAvatar(
                url = authorAvatar,
                size = 28.dp,
                modifier = Modifier.padding(top = 2.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (focused) Color.White else palette.ink,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (focused) palette.ink.copy(alpha = 0.78f) else palette.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PhonePostFeedCard(
    coverUrl: String,
    hasVideo: Boolean,
    authorAvatar: String,
    titleText: String,
    subtitleText: String,
    durationLabel: String,
    description: String,
    progressPercent: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = BoostyTheme.palette
    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = description }
            .clip(CardShape)
            .background(palette.surface)
            .border(1.dp, palette.hairline, CardShape)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
        ) {
            VideoCoverArtwork(
                coverUrl = coverUrl,
                hasVideo = hasVideo,
                durationLabel = durationLabel,
                progressPercent = progressPercent,
            )
        }
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BoostyAvatar(
                url = authorAvatar,
                size = 34.dp,
                modifier = Modifier.padding(top = 2.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun CompactVideoCard(
    title: String,
    author: String,
    coverUrl: String,
    durationMs: Long,
    progressPercent: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocusArtwork: (String) -> Unit = {},
) {
    val palette = BoostyTheme.palette
    val isTv = BoostyTheme.isTv
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (focused && isTv) 1.05f else 1f,
        animationSpec = tween(140, easing = FastOutSlowInEasing),
        label = "compactScale",
    )
    val durationLabel = remember(durationMs) { formatDurationShort(durationMs) }

    Column(
        modifier = modifier
            .zIndex(if (focused) 2f else 0f)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused && coverUrl.isNotEmpty()) onFocusArtwork(coverUrl)
            }
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(
                    elevation = if (focused && isTv) 16.dp else 0.dp,
                    shape = CardShape,
                    ambientColor = palette.accent.copy(alpha = 0.6f),
                    spotColor = Color.White.copy(alpha = 0.45f),
                )
                .clip(CardShape)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) palette.focusRing else palette.hairline,
                    shape = CardShape,
                ),
        ) {
            VideoCoverArtwork(
                coverUrl = coverUrl,
                hasVideo = true,
                durationLabel = durationLabel,
                progressPercent = progressPercent,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = if (focused) Color.White else palette.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = author,
            style = MaterialTheme.typography.bodySmall,
            color = palette.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun VideoCoverArtwork(
    coverUrl: String,
    hasVideo: Boolean,
    durationLabel: String,
    progressPercent: Int,
) {
    val palette = BoostyTheme.palette
    Box(modifier = Modifier.fillMaxSize()) {
        BoostyArtworkImage(
            url = coverUrl,
            size = Artwork.THUMBNAIL,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            placeholderIcon = if (hasVideo) R.drawable.ic_play else R.drawable.ic_subscriptions,
            modifier = Modifier.fillMaxSize(),
        )
        // Subtle bottom vignette so duration badge & progress line stay crisp on bright frames
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0x9908090D)),
                    )
                )
        )
        if (hasVideo) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 8.dp, bottom = if (progressPercent > 0) 9.dp else 8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.badgeBg)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_play),
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(11.dp),
                )
                if (durationLabel.isNotEmpty()) {
                    Text(
                        text = durationLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.ink,
                    )
                }
            }
        }
        if (hasVideo && progressPercent > 0) {
            val fraction = (progressPercent / 100f).coerceIn(0.02f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.5.dp)
                    .align(Alignment.BottomStart)
                    .background(Color(0x55FFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .background(palette.accent),
                )
            }
        }
    }
}

@Composable
internal fun PostCardSkeleton(isTv: Boolean) {
    Column(modifier = Modifier.fillMaxWidth()) {
        ShimmerBox(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
            shape = CardShape,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShimmerBox(
                modifier = Modifier.size(if (isTv) 28.dp else 34.dp),
                shape = PillShape,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ShimmerBox(
                    modifier = Modifier
                        .fillMaxWidth(0.88f)
                        .height(14.dp),
                    shape = RoundedCornerShape(6.dp),
                )
                ShimmerBox(
                    modifier = Modifier
                        .fillMaxWidth(0.54f)
                        .height(11.dp),
                    shape = RoundedCornerShape(6.dp),
                )
            }
        }
    }
}
