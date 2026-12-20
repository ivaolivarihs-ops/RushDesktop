package com.rush.flashcards.domain.move

data class MoveSelectionState(
    val selectedDeckIds: Set<Long> = emptySet(),
    val selectedCardIds: Set<Long> = emptySet(),
    // Precomputed self + descendant deck IDs for O(1) cycle prevention
    val forbiddenDestinationIds: Set<Long> = emptySet()
) {
    val isMoveModeActive: Boolean
        get() = selectedDeckIds.isNotEmpty() || selectedCardIds.isNotEmpty()

    val totalSelectedCount: Int
        get() = selectedDeckIds.size + selectedCardIds.size
}
