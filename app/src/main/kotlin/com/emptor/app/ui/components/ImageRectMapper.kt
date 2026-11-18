package com.emptor.app.ui.components

/** D returns [x1,y1,x2,y2] in ORIGINAL-image pixels, not percentages. */
internal data class RelativeImageRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

/** Use original file dimensions even when the preview bitmap is downsampled. */
internal fun relativeImageRect(
    pixels: List<Double>?,
    originalWidth: Int,
    originalHeight: Int,
): RelativeImageRect? {
    if (pixels == null || pixels.size != 4 || originalWidth <= 0 || originalHeight <= 0) return null
    val (x1, y1, x2, y2) = pixels
    if (pixels.any { !it.isFinite() } || x1 < 0 || y1 < 0 ||
        x2 > originalWidth || y2 > originalHeight || x1 >= x2 || y1 >= y2
    ) return null
    return RelativeImageRect(
        (x1 / originalWidth).toFloat(),
        (y1 / originalHeight).toFloat(),
        ((x2 - x1) / originalWidth).toFloat(),
        ((y2 - y1) / originalHeight).toFloat(),
    )
}
