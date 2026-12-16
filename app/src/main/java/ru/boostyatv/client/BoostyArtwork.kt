package ru.boostyatv.client


import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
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
            .drawWithCache {
                val color = animatedColor
                val radius = maxOf(size.width, size.height, 1f) * 0.65f
                val brush = Brush.radialGradient(
                    colors = listOf(
                        color.copy(alpha = 0.16f),
                        color.copy(alpha = 0.05f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.25f, -size.height * 0.06f),
                    radius = radius,
                )
                onDrawBehind {
                    drawRect(brush = brush)
                }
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
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerShift",
    )
    Box(
        modifier = modifier
            .clip(shape)
            .drawWithCache {
                val band = 160.dp.toPx()
                val highlight = Brush.horizontalGradient(
                    listOf(palette.surface, palette.surfaceElevated, palette.surface),
                    startX = 0f,
                    endX = band,
                )
                onDrawBehind {
                    drawRect(palette.surface)
                    translate(left = phase * (size.width + band) - band) {
                        drawRect(highlight, size = size.copy(width = band))
                    }
                }
            },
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
    var bitmap by remember(url, size, artwork) { mutableStateOf(initialBitmap) }

    // A cached preview may only be a thumbnail. The loader checks the exact cache key.
    if (initialBitmap == null || size == Artwork.PREVIEW) {
        DisposableEffect(url, size, artwork, priority) {
            val unsubscribe = artwork?.loadBitmap(url, size, priority) { bitmap = it }
            onDispose { unsubscribe?.run() }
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
            Image(
                bitmap = imageBitmap,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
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

