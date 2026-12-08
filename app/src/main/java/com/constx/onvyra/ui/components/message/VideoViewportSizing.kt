package com.constx.onvyra.ui.components.message

internal const val DEFAULT_VIDEO_ASPECT_RATIO = 16f / 9f
internal const val PORTRAIT_VIDEO_ASPECT_RATIO = 9f / 16f

private const val INLINE_VIDEO_SCREEN_FRACTION = 0.70f
private const val INLINE_VIDEO_FALLBACK_HEIGHT_DP = 420f
private const val INLINE_VIDEO_MIN_WIDTH_DP = 192f
private const val INLINE_VIDEO_MIN_HEIGHT_DP = 132f

internal data class VideoViewportSize(val width: Float, val height: Float)

/** Keep the inline card within the window while leaving room for its playback controls. */
internal fun inlineVideoViewport(widthDp: Float, screenHeightDp: Float, aspectRatio: Float?): VideoViewportSize {
    val width = widthDp.takeIf { it.isFinite() && it > 0f } ?: 0f
    val heightLimit = screenHeightDp.takeIf { it.isFinite() && it > 0f }
        ?.times(INLINE_VIDEO_SCREEN_FRACTION) ?: INLINE_VIDEO_FALLBACK_HEIGHT_DP
    val ratio = aspectRatio?.takeIf { it.isFinite() && it > 0f } ?: DEFAULT_VIDEO_ASPECT_RATIO
    val fittedHeight = (width / ratio).coerceAtMost(heightLimit)
    return VideoViewportSize(
        width = (fittedHeight * ratio).coerceIn(minOf(width, INLINE_VIDEO_MIN_WIDTH_DP), width),
        height = fittedHeight.coerceAtLeast(minOf(heightLimit, INLINE_VIDEO_MIN_HEIGHT_DP)),
    )
}

/** Ratio of the displayed video, not necessarily the ratio of its encoded pixel counts. */
internal fun videoDisplayAspectRatio(
    width: Int,
    height: Int,
    pixelWidthHeightRatio: Float = 1f,
    unappliedRotationDegrees: Int = 0,
): Float? {
    if (width <= 0 || height <= 0) return null
    // Missing/invalid pixel aspect metadata should not invalidate otherwise known dimensions.
    val pixelRatio = pixelWidthHeightRatio.takeIf { it.isFinite() && it > 0f } ?: 1f
    var ratio = width.toDouble() * pixelRatio / height.toDouble()
    val rotation = ((unappliedRotationDegrees % 360) + 360) % 360
    if (rotation == 90 || rotation == 270) ratio = 1.0 / ratio
    return ratio.toFloat().takeIf { it.isFinite() && it > 0f }
}
