package com.rush.flashcards.domain

/**
 * Pure, side-effect-free card-navigation state shared across all RUSH study modes
 * (Recall Flashcards/Cloze/MCQ, Cram Flashcards/Cloze/MCQ, and Persistent Cram).
 *
 * Stepping backward ([stepBack]) strictly updates navigation position and history —
 * it never triggers FSRS scheduling, review writes, cram score changes, or skips.
 */
class SessionNavigationController(
    queueSize: Int,
    initialIndex: Int = 0
) {
    var queueSize: Int = queueSize.coerceAtLeast(0)
        private set

    /**
     * May equal [queueSize] when viewing the session completion screen after the last card.
     */
    var currentIndex: Int = clampIndex(initialIndex, this.queueSize)
        private set

    private val visitedHistory = ArrayList<Int>()

    init {
        if (this.queueSize > 0 && currentIndex < this.queueSize) {
            visitedHistory.add(currentIndex)
        }
    }

    val historySnapshot: List<Int>
        get() = visitedHistory.toList()

    val canGoPrevious: Boolean
        get() = queueSize > 0 && (historyStackHasPrevious() || currentIndex > 0)

    val canGoForward: Boolean
        get() = queueSize > 0 && currentIndex < queueSize

    /**
     * Navigates directly to [targetIndex] (clamped to `0..queueSize`) and records the
     * previous card index on the history stack without duplicating consecutive entries.
     */
    fun moveTo(targetIndex: Int): Int {
        if (queueSize <= 0) {
            currentIndex = 0
            visitedHistory.clear()
            return 0
        }
        val clamped = clampIndex(targetIndex, queueSize)
        if (clamped == currentIndex) return currentIndex

        if (currentIndex in 0 until queueSize && visitedHistory.lastOrNull() != currentIndex) {
            visitedHistory.add(currentIndex)
        }
        currentIndex = clamped
        if (clamped in 0 until queueSize && visitedHistory.lastOrNull() != clamped) {
            visitedHistory.add(clamped)
        }
        return currentIndex
    }

    /**
     * Advances by one card (up to [queueSize], representing session completion).
     */
    fun advance(): Int = moveTo(currentIndex + 1)

    /**
     * Reverses to the immediately preceding card in navigation history.
     * Safe no-op at index 0 or when the queue is empty.
     */
    fun stepBack(): Int {
        if (queueSize <= 0) {
            currentIndex = 0
            visitedHistory.clear()
            return 0
        }

        // Remove any stale entries at or past the current position when reversing from
        // the completion screen or after out-of-band updates.
        while (visitedHistory.isNotEmpty()) {
            val last = visitedHistory.last()
            if (last >= queueSize) {
                visitedHistory.removeAt(visitedHistory.lastIndex)
            } else if (last == currentIndex) {
                visitedHistory.removeAt(visitedHistory.lastIndex)
            } else {
                break
            }
        }

        val target = when {
            visitedHistory.isNotEmpty() -> visitedHistory.last()
            currentIndex > 0 -> (currentIndex - 1).coerceIn(0, queueSize - 1)
            else -> 0
        }

        currentIndex = target.coerceIn(0, queueSize - 1)
        if (visitedHistory.lastOrNull() != currentIndex) {
            visitedHistory.add(currentIndex)
        }
        return currentIndex
    }

    /**
     * Moves forward by one card (useful after reversing back to an earlier card).
     */
    fun stepForward(): Int = advance()

    /**
     * Synchronizes the controller when the underlying queue grows or shrinks.
     */
    fun syncQueueSize(newSize: Int) {
        val previousIndex = currentIndex
        queueSize = newSize.coerceAtLeast(0)
        if (queueSize == 0) {
            currentIndex = 0
            visitedHistory.clear()
            return
        }
        currentIndex = clampIndex(previousIndex, queueSize)
        if (currentIndex < previousIndex) {
            visitedHistory.clear()
        } else {
            visitedHistory.retainAll { it in 0 until queueSize }
        }
        if (visitedHistory.isEmpty() && currentIndex < queueSize) {
            visitedHistory.add(currentIndex)
        }
    }

    /**
     * Restores the current index from an external persisted session value (e.g., reopening
     * an in-progress Cram session) while preserving valid prior history.
     */
    fun restoreTo(persistedIndex: Int) {
        if (queueSize <= 0) {
            currentIndex = 0
            visitedHistory.clear()
            return
        }
        val clamped = persistedIndex.coerceIn(0, queueSize - 1)
        if (clamped != currentIndex) {
            currentIndex = clamped
            if (visitedHistory.lastOrNull() != clamped) {
                visitedHistory.add(clamped)
            }
        }
    }

    /**
     * Called when cards from [fromIndex] onward are shuffled.
     * Visited indices strictly before [fromIndex] remain valid and preserved.
     */
    fun onShuffleRemaining(fromIndex: Int) {
        if (queueSize <= 0) return
        val safeFrom = fromIndex.coerceIn(0, queueSize - 1)
        visitedHistory.retainAll { it in 0 until safeFrom }
        currentIndex = safeFrom
        visitedHistory.add(safeFrom)
    }

    fun reset(newQueueSize: Int, startIndex: Int = 0) {
        queueSize = newQueueSize.coerceAtLeast(0)
        currentIndex = clampIndex(startIndex, queueSize)
        visitedHistory.clear()
        if (queueSize > 0 && currentIndex < queueSize) {
            visitedHistory.add(currentIndex)
        }
    }

    private fun historyStackHasPrevious(): Boolean {
        for (i in visitedHistory.lastIndex downTo 0) {
            val idx = visitedHistory[i]
            if (idx in 0 until queueSize && idx != currentIndex) {
                return true
            }
        }
        return false
    }

    private fun clampIndex(index: Int, size: Int): Int {
        if (size <= 0) return 0
        return index.coerceIn(0, size)
    }
}
