package ru.boostyatv.client

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.util.Rational

/**
 * Picture-in-Picture support for [MainActivity]. The activity keeps the state
 * (TV mode, the video surface and the current PiP mode); this file turns it into
 * the parameters the window manager expects.
 */
internal fun MainActivity.pipFeatureAvailable(): Boolean =
    !tvMode && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

internal fun MainActivity.pipAutoEnterEnabled(): Boolean =
    pipFeatureAvailable() && !inPictureInPicture && playerController.active && playerController.isPlaying &&
        playbackOptions.automaticPip()

internal fun MainActivity.pipSourceRect(): Rect? {
    val surface = pipSurface ?: return null
    if (surface.width <= 0 || surface.height <= 0) return null
    return Rect(0, 0, surface.width, surface.height)
}

internal fun MainActivity.pipAspectRatio(): Rational {
    val size = playerController.player?.videoSize
    val w = size?.width ?: 0
    val h = size?.height ?: 0
    if (w <= 0 || h <= 0) {
        return Rational(16, 9)
    }
    // Система ограничивает соотношение сторон окна Picture-in-Picture диапазоном 1.0..2.35.
    return when {
        w >= h * 47 / 20 -> Rational(47, 20)
        w <= h -> Rational(1, 1)
        else -> Rational(w, h)
    }
}

internal fun MainActivity.pipParams(): PictureInPictureParams {
    val builder = PictureInPictureParams.Builder()
        .setAspectRatio(pipAspectRatio())
    val source = pipSourceRect()
    if (source != null) {
        builder.setSourceRectHint(source)
    }
    if (Build.VERSION.SDK_INT >= 31) {
        builder.setAutoEnterEnabled(pipAutoEnterEnabled())
    }
    return builder.build()
}

internal fun MainActivity.applyPipParams() {
    runCatching { setPictureInPictureParams(pipParams()) }
}
