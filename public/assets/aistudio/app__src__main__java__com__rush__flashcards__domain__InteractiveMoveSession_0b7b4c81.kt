package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.DeckEntity

enum class MoveItemType {
    DECKS,
    CARDS
}

/**
 * Lightweight, memory-safe state representing an active interactive navigation-based Move Mode.
 * Stores only item identifiers and the current browsing location (null = Home, non-null = Deck ID).
 */
data class InteractiveMoveSession(
    val itemType: MoveItemType,
    val selectedIds: Set<String>,
    val sourceDeckId: String? = null,
    val currentBrowsingDeckId: String? = null
)

data class MoveDestinationValidation(
    val canMoveHere: Boolean,
    val reason: String? = null,
    val isSameOrigin: Boolean = false
)

object InteractiveMoveValidator {

    fun formatSessionHeader(session: InteractiveMoveSession): String {
        val count = session.selectedIds.size
        return when (session.itemType) {
            MoveItemType.DECKS -> "Moving $count deck${if (count == 1) "" else "s"}"
            MoveItemType.CARDS -> "Moving $count flashcard${if (count == 1) "" else "s"}"
        }
    }

    /**
     * Computes all deck IDs that cannot be entered or targeted during a deck move
     * (each selected deck plus all of its nested descendant subdecks) to prevent cycles.
     */
    fun computeBlockedDeckIds(
        session: InteractiveMoveSession?,
        searchIndex: DestinationSearchIndex
    ): Set<String> {
        if (session == null || session.itemType != MoveItemType.DECKS || session.selectedIds.isEmpty()) {
            return emptySet()
        }
        val blocked = HashSet<String>(session.selectedIds.size * 2)
        for (id in session.selectedIds) {
            searchIndex.collectBlockedSubtree(id, blocked)
        }
        return blocked
    }

    fun computeBlockedDeckIdsFromEntities(
        session: InteractiveMoveSession?,
        allDecks: List<DeckEntity>
    ): Set<String> {
        if (session == null || session.itemType != MoveItemType.DECKS || session.selectedIds.isEmpty()) {
            return emptySet()
        }
        val childrenByParent = allDecks.groupBy { it.parentDeckId }
        val blocked = HashSet<String>(session.selectedIds.size * 2)
        for (id in session.selectedIds) {
            blocked.addAll(DeckOrganizer.collectDescendantDeckIdsIndexed(id, childrenByParent))
        }
        return blocked
    }

    /**
     * O(1) / subtree-safe validation of whether the current browsing location [targetDeckId]
     * (null = Home, non-null = Deck/Subdeck ID) is a valid destination for [session].
     */
    fun validateMoveDestination(
        session: InteractiveMoveSession,
        targetDeckId: String?,
        searchIndex: DestinationSearchIndex
    ): MoveDestinationValidation {
        if (session.selectedIds.isEmpty()) {
            return MoveDestinationValidation(canMoveHere = false, reason = "No items selected")
        }

        return when (session.itemType) {
            MoveItemType.CARDS -> {
                if (targetDeckId == null) {
                    MoveDestinationValidation(
                        canMoveHere = false,
                        reason = "Open a deck to move flashcards here"
                    )
                } else if (targetDeckId == session.sourceDeckId) {
                    MoveDestinationValidation(
                        canMoveHere = false,
                        reason = "Flashcards are already in this deck",
                        isSameOrigin = true
                    )
                } else if (searchIndex.entriesById.isNotEmpty() && !searchIndex.entriesById.containsKey(targetDeckId)) {
                    MoveDestinationValidation(
                        canMoveHere = false,
                        reason = "Destination deck unavailable"
                    )
                } else {
                    MoveDestinationValidation(canMoveHere = true)
                }
            }

            MoveItemType.DECKS -> {
                val knownSelected = session.selectedIds.mapNotNull { searchIndex.entriesById[it] }
                if (targetDeckId == null) {
                    if (knownSelected.isNotEmpty() && knownSelected.all { it.parentDeckId == null }) {
                        MoveDestinationValidation(
                            canMoveHere = false,
                            reason = "Already at Home",
                            isSameOrigin = true
                        )
                    } else {
                        MoveDestinationValidation(canMoveHere = true)
                    }
                } else {
                    if (targetDeckId in session.selectedIds) {
                        return MoveDestinationValidation(
                            canMoveHere = false,
                            reason = "Cannot move a deck into itself"
                        )
                    }
                    val blocked = computeBlockedDeckIds(session, searchIndex)
                    if (targetDeckId in blocked) {
                        return MoveDestinationValidation(
                            canMoveHere = false,
                            reason = "Cannot move a deck into its own subdeck"
                        )
                    }
                    if (searchIndex.entriesById.isNotEmpty() && !searchIndex.entriesById.containsKey(targetDeckId)) {
                        return MoveDestinationValidation(
                            canMoveHere = false,
                            reason = "Destination deck unavailable"
                        )
                    }
                    if (knownSelected.isNotEmpty() && knownSelected.all { it.parentDeckId == targetDeckId }) {
                        return MoveDestinationValidation(
                            canMoveHere = false,
                            reason = "Already inside this deck",
                            isSameOrigin = true
                        )
                    }
                    MoveDestinationValidation(canMoveHere = true)
                }
            }
        }
    }

    fun validateMoveDestinationFromEntities(
        session: InteractiveMoveSession,
        targetDeckId: String?,
        allDecks: List<DeckEntity>
    ): MoveDestinationValidation {
        val index = DestinationSearchIndex.buildFromDecks(allDecks)
        return validateMoveDestination(session, targetDeckId, index)
    }
}
