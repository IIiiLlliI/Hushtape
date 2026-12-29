package com.example.hushtape.navigation

import org.junit.Assert.assertEquals
import org.junit.Test

class BackMotionTest {
    @Test
    fun dragClampsScaleAndCommitStartsAtTheReleasePosition() {
        val drag = backFrame(.325f, 0f, true, false, 400f, 40f)
        assertEquals(BackFrame(13f, .5f), drag)
        assertEquals(drag, backFrame(.325f, .325f, false, true, 400f, 40f))
        assertEquals(BackFrame(36f, 1f), backFrame(.9f, 0f, true, false, 400f, 40f))
        assertEquals(BackFrame(400f, 1f), backFrame(1f, .325f, false, true, 400f, 40f))
    }

    @Test
    fun coveredPageStaysStillAndButtonBackDoesNotScale() {
        assertEquals(BackFrame(0f, 0f), backFrame(.8f, 0f, false, false, 400f, 40f))
        assertEquals(BackFrame(400f, 0f), backFrame(1f, 0f, false, true, 400f, 40f))
    }
}
