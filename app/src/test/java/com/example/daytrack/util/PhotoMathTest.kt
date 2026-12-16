package com.example.daytrack.util

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoMathTest {

    @Test
    fun aLandscapeCameraPhotoIsScaledToA1080LongSide() {
        assertEquals(1080 to 810, scaledSize(4032, 3024))
        assertEquals(1080 to 810, scaledSize(4000, 3000))
    }

    @Test
    fun aPortraitPhotoIsScaledToA1080LongSide() {
        assertEquals(810 to 1080, scaledSize(3024, 4032))
    }

    @Test
    fun aSquarePhotoIsScaledToo() {
        assertEquals(1080 to 1080, scaledSize(2000, 2000))
    }

    @Test
    fun aPhotoThatIsAlreadySmallEnoughKeepsItsSize() {
        assertEquals(1000 to 800, scaledSize(1000, 800))
        assertEquals(1080 to 600, scaledSize(1080, 600))
        assertEquals(10 to 10, scaledSize(10, 10))
    }

    @Test
    fun aVeryThinPhotoNeverShrinksToZero() {
        assertEquals(1080 to 1, scaledSize(100_000, 10))
    }

    @Test
    fun aSmallerMaximumWorksForThumbnails() {
        assertEquals(240 to 180, scaledSize(4000, 3000, 240))
    }

    @Test
    fun theSampleSizeKeepsTheDecodedPhotoAtLeastAsBigAsTheTarget() {
        assertEquals(1, sampleSize(1080))
        assertEquals(1, sampleSize(2159))
        assertEquals(2, sampleSize(2160))
        assertEquals(2, sampleSize(4000))
        assertEquals(4, sampleSize(8000))
        assertEquals(1, sampleSize(500))
    }

    @Test
    fun exifOrientationsMapToClockwiseRotations() {
        assertEquals(0, exifRotationDegrees(1))
        assertEquals(90, exifRotationDegrees(6))
        assertEquals(180, exifRotationDegrees(3))
        assertEquals(270, exifRotationDegrees(8))
    }

    @Test
    fun unknownOrMirroredOrientationsAreLeftAlone() {
        assertEquals(0, exifRotationDegrees(0))
        assertEquals(0, exifRotationDegrees(2))
        assertEquals(0, exifRotationDegrees(99))
    }
}
