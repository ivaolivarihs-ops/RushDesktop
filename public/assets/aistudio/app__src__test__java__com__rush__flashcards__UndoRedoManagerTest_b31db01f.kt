package com.rush.flashcards

import com.rush.flashcards.data.local.entity.*
import com.rush.flashcards.domain.UndoRedoManager
import com.rush.flashcards.domain.UndoableAction
import org.junit.Assert.*
import org.junit.Test

class UndoRedoManagerTest {
    @Test
    fun `undo and redo preserve exact action order and clear redo on new action`() {
        val mgr = UndoRedoManager()
        val a1 = UndoableAction.ToggleDeckFavorite("d1", false)
        val a2 = UndoableAction.ToggleCardFavorite("c1", false)

        mgr.record(a1)
        mgr.record(a2)
        assertTrue(mgr.canUndo)
        assertEquals(a2, mgr.popUndo())
        assertTrue(mgr.canRedo)
        assertEquals(a2, mgr.popRedo())
        assertEquals(a2, mgr.popUndo())

        mgr.record(UndoableAction.SoftDeleteCard("c2", 1234L))
        assertFalse(mgr.canRedo)
    }
}
