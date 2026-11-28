package io.github.meet46.omnibar

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FlingPhotoRulesTest {

    @Test
    fun googlePhotosLabelsGiveTheMinute() {
        // As seen on the user's phone.
        assertEquals(PhotoTime(2026, 11, 23, 18, 32), FlingPhotoRules.photoTime("Photo taken on 23 Nov 2026 6:32 pm"))
        assertEquals(PhotoTime(2026, 11, 25, 6, 22), FlingPhotoRules.photoTime("Photo taken on 25 Nov 2026 6:22 am"))
        // US order, upper case, 12 o'clock both ways, 24-hour.
        assertEquals(PhotoTime(2026, 11, 23, 18, 32), FlingPhotoRules.photoTime("Photo taken on Nov 23, 2026 6:32 PM"))
        assertEquals(PhotoTime(2026, 1, 2, 0, 5), FlingPhotoRules.photoTime("Photo taken on 2 Jan 2026 12:05 am"))
        assertEquals(PhotoTime(2026, 1, 2, 12, 5), FlingPhotoRules.photoTime("Photo taken on 2 January 2026 12:05 pm"))
        assertEquals(PhotoTime(2026, 9, 30, 21, 7), FlingPhotoRules.photoTime("Photo taken on 30 Sept 2026 21:07"))
    }

    @Test
    fun otherLabelsAreNotPhotos() {
        assertNull(FlingPhotoRules.photoTime("Video taken on 23 Nov 2026 6:32 pm"))
        assertNull(FlingPhotoRules.photoTime("Photo"))
        assertNull(FlingPhotoRules.photoTime("Photo taken on 23 Foo 2026 6:32 pm"))
        assertNull(FlingPhotoRules.photoTime(null))
    }

    @Test
    fun theClosestLookingPhotoWins() {
        // Logged for three photos from one minute (the middle one was on screen).
        assertEquals(1, FlingPhotoRules.closest(listOf(41.0, 36.0, 88.0)))
        assertEquals(2, FlingPhotoRules.closest(listOf(55.0, 45.0, 5.0)))
        assertEquals(-1, FlingPhotoRules.closest(emptyList()))
        assertEquals(0.0, FlingPhotoRules.distance(intArrayOf(1, 2, 3), intArrayOf(1, 2, 3)), 0.0)
        assertEquals(2.0, FlingPhotoRules.distance(intArrayOf(0, 4), intArrayOf(2, 2)), 0.0)
        assertEquals(Double.MAX_VALUE, FlingPhotoRules.distance(intArrayOf(1), intArrayOf(1, 2)), 0.0)
    }

    @Test
    fun whereAPhotoSitsOnTheScreen() {
        // A landscape photo on a portrait screen: full width, centred.
        assertArrayEquals(intArrayOf(0, 900, 1080, 810), FlingPhotoRules.fitted(4000, 3000, 1080, 2610))
        // A portrait photo on a landscape screen: full height, centred.
        assertArrayEquals(intArrayOf(612, 0, 810, 1080), FlingPhotoRules.fitted(3000, 4000, 2034, 1080))
    }

    @Test
    fun sizes() {
        assertEquals("8.3 MB", FlingPhotoRules.sizeLabel(8_268_429))
        assertEquals("640 KB", FlingPhotoRules.sizeLabel(640_000))
        assertEquals("Original photo · 6.7 MB", FlingItem.Photo(SnapPicture(ByteArray(6_744_335), "image/jpeg"), "x.jpg").label)
    }
}
