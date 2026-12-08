package ru.boostyatv.client


import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun AmbientBackdrop(
    modifier: Modifier = Modifier,
    oled: Boolean = false,
    accentColor: Color = BoostyTheme.palette.accent,
) {
    if (oled) return
    val animatedColor by animateColorAsState(
        targetValue = accentColor,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "ambientColor",
    )
    Spacer(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            animatedColor.copy(alpha = 0.16f),
                            animatedColor.copy(alpha = 0.05f),
                            Color.Transparent,
                        ),
                        center = Offset(380f, -60f),
                        radius = 960f,
                    )
                )
            }
    )
}

@Composable
internal fun ShimmerBox(
    modifier: Modifier = Modifier,
    shape: Shape = CardShape,
) {
    val palette = BoostyTheme.palette
    val transition = rememberInfiniteTransition(label = "shimmer")
    val shift by transition.animateFloat(
        initialValue = -300f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerShift",
    )
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        palette.surface,
                        palette.surfaceElevated,
                        palette.surface,
                    ),
                    start = Offset(shift, 0f),
                    end = Offset(shift + 320f, 180f),
                )
            )
    )
}

@Composable
internal fun BoostyArtworkImage(
    url: String,
    size: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    priority: Boolean = false,
    @DrawableRes placeholderIcon: Int? = null,
) {
    val artwork = LocalArtwork.current
    val palette = BoostyTheme.palette
    val initialBitmap = remember(url, size, artwork) { artwork?.cached(url, size) }
    var bitmap by remember(url, size) { mutableStateOf(initialBitmap) }
    val needsFade = remember(url, size) { initialBitmap == null }

    if (initialBitmap == null || size == Artwork.PREVIEW) {
        LaunchedEffect(url, size, artwork) {
            if (url.isEmpty() || artwork == null) {
                bitmap = null
                return@LaunchedEffect
            }
            val cached = artwork.cached(url, size)
            if (cached != null) {
                bitmap = cached
                if (size == Artwork.PREVIEW) {
                    artwork.loadBitmap(url, size, priority) { loaded ->
                        bitmap = loaded
                    }
                }
                return@LaunchedEffect
            }
            artwork.loadBitmap(url, size, priority) { loaded ->
                bitmap = loaded
            }
        }
    }

    Box(
        modifier = modifier.background(palette.surfaceElevated),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bitmap
        if (loaded == null) {
            if (placeholderIcon != null) {
                Icon(
                    painter = painterResource(placeholderIcon),
                    contentDescription = null,
                    tint = palette.muted.copy(alpha = 0.45f),
                    modifier = Modifier.size(28.dp),
                )
            }
        } else {
            val imageBitmap = remember(loaded) { loaded.asImageBitmap() }
            if (needsFade) {
                val alpha by animateFloatAsState(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
                    label = "artworkFade",
                )
                Image(
                    bitmap = imageBitmap,
                    contentDescription = contentDescription,
                    contentScale = contentScale,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { this.alpha = alpha },
                )
            } else {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = contentDescription,
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
internal fun BoostyAvatar(
    url: String,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val palette = BoostyTheme.palette
    BoostyArtworkImage(
        url = url,
        size = Artwork.AVATAR,
        contentDescription = null,
        placeholderIcon = R.drawable.ic_person,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .border(1.dp, palette.hairline, CircleShape),
    )
}

