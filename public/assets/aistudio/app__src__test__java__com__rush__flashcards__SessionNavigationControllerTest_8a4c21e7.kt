package com.rush.flashcards

import com.rush.flashcards.domain.SessionNavigationController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionNavigationControllerTest {

    @Test
    fun `stepBack at index zero and on empty queue is safe no-op`() {
        val empty = SessionNavigationController(queueSize = 0)
        assertFalse(empty.canGoPrevious)
        assertEquals(0, empty.stepBack())
        assertEquals(0, empty.currentIndex)

        val single = SessionNavigationController(queueSize = 1)
        assertFalse(single.canGoPrevious)
        assertEquals(0, single.stepBack())
        assertEquals(0, single.currentIndex)
    }

    @Test
    fun `repeated backward and forward navigation stays synchronized without duplicates`() {
        val nav = SessionNavigationController(queueSize = 5)
        assertEquals(1, nav.advance())
        assertEquals(2, nav.advance())
        assertEquals(3, nav.advance())
        assertTrue(nav.canGoPrevious)

        // Repeated reverse
        assertEquals(2, nav.stepBack())
        assertEquals(1, nav.stepBack())
        assertEquals(0, nav.stepBack())
        assertFalse(nav.canGoPrevious)

        // Extra reverse at start remains safe
        assertEquals(0, nav.stepBack())

        // Forward again
        assertEquals(1, nav.stepForward())
        assertEquals(2, nav.stepForward())
        assertTrue(nav.canGoPrevious)
        assertEquals(1, nav.stepBack())
    }

    @Test
    fun `reversing from session completion returns cleanly to last card`() {
        val nav = SessionNavigationController(queueSize = 3)
        assertEquals(1, nav.advance())
        assertEquals(2, nav.advance())
        assertEquals(3, nav.advance()) // completion index == queueSize
        assertTrue(nav.canGoPrevious)

        assertEquals(2, nav.stepBack())
        assertEquals(1, nav.stepBack())
        assertEquals(0, nav.stepBack())
    }

    @Test
    fun `restoreTo and shuffle preserve valid history without crashing`() {
        val nav = SessionNavigationController(queueSize = 6)
        nav.advance() // 1
        nav.advance() // 2
        nav.advance() // 3
        nav.onShuffleRemaining(fromIndex = 2)
        assertEquals(2, nav.currentIndex)
        assertTrue(nav.canGoPrevious)
        assertEquals(1, nav.stepBack())
        assertEquals(0, nav.stepBack())

        nav.restoreTo(4)
        assertEquals(4, nav.currentIndex)
        nav.syncQueueSize(3)
        assertEquals(3, nav.currentIndex)
        assertEquals(2, nav.stepBack())
    }
}
