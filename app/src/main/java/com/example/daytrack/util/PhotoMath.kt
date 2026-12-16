package com.example.daytrack.util

/*
 * Pure functions for photo sizing and rotation: no Android, so they are unit-tested on the JVM.
 */

/** Longest side of a saved photo, in pixels. */
const val PHOTO_MAX_SIDE = 1080

/** JPEG quality of a saved photo. */
const val PHOTO_JPEG_QUALITY = 80

// The values of ExifInterface.ORIENTATION_ROTATE_90 / 180 / 270.
private const val EXIF_ROTATE_90 = 6
private const val EXIF_ROTATE_180 = 3
private const val EXIF_ROTATE_270 = 8

/** How far a photo with this EXIF orientation must be rotated clockwise to be upright: 0, 90, 180 or 270. */
fun exifRotationDegrees(orientation: Int): Int = when (orientation) {
    EXIF_ROTATE_90 -> 90
    EXIF_ROTATE_180 -> 180
    EXIF_ROTATE_270 -> 270
    else -> 0
}

/**
 * The size of a photo after scaling so its long side is at most [maxSide], keeping the aspect ratio.
 * A photo that is already small enough keeps its size: photos are never scaled up.
 */
fun scaledSize(width: Int, height: Int, maxSide: Int = PHOTO_MAX_SIDE): Pair<Int, Int> {
    require(width > 0 && height > 0) { "size must be positive: ${width}x$height" }
    val longSide = maxOf(width, height)
    if (longSide <= maxSide) return width to height
    val scale = maxSide.toDouble() / longSide
    return Math.round(width * scale).toInt().coerceAtLeast(1) to Math.round(height * scale).toInt().coerceAtLeast(1)
}

/**
 * The largest power-of-two shrink factor (for BitmapFactory.inSampleSize) that still leaves the decoded
 * long side at least [maxSide], so a big camera photo is not decoded at full size just to be shrunk.
 */
fun sampleSize(longSide: Int, maxSide: Int = PHOTO_MAX_SIDE): Int {
    var sample = 1
    while (longSide / (sample * 2) >= maxSide) sample *= 2
    return sample
}
