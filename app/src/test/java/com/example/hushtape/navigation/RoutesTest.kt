package com.example.hushtape.navigation

import androidx.navigation3.runtime.NavKey
import org.junit.Assert.assertEquals
import org.junit.Test

class RoutesTest {
    @Test
    fun openingCurrentTaskRetainsSearchAndPlaybackTarget() {
        val detail = Detail("one", showText = true, positionMillis = 3260L)
        val stack = mutableListOf<NavKey>(Main, Search, detail, Tasks("one"))

        stack.openTaskResult("one")

        assertEquals(listOf(Main, Search, detail), stack)
    }

    @Test
    fun openingAnotherRecordingDropsPreviousSearchAndPlaybackTarget() {
        val stack = mutableListOf<NavKey>(Main, Search, Detail("one", true, 3260L), Tasks("one"))

        stack.openTaskResult("two")

        assertEquals(listOf(Main, Detail("two", showText = true)), stack)
    }
}
