package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.data.local.entity.ReviewHistoryEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
sealed interface UndoableAction {
    val description: String

    @Serializable
    data class ReviewAction(
        val previousCardState: CardEntity,
        val updatedCardState: CardEntity,
        val previousDeckLastStudied: Long?,
        val newDeckLastStudied: Long,
        val historyEntry: ReviewHistoryEntity,
        val parentDeckId: String? = null,
        val previousParentDeckLastStudied: Long? = null
    ) : UndoableAction {
        override val description: String = "Review card"
    }

    @Serializable
    data class ToggleDeckFavorite(
        val deckId: String,
        val previousFavorite: Boolean
    ) : UndoableAction {
        override val description: String = "Toggle deck favorite"
    }

    @Serializable
    data class ToggleCardFavorite(
        val cardId: String,
        val previousFavorite: Boolean
    ) : UndoableAction {
        override val description: String = "Toggle card favorite"
    }

    @Serializable
    data class SoftDeleteDeck(
        val deckId: String,
        val deletedAt: Long
    ) : UndoableAction {
        override val description: String = "Move deck to Trash"
    }

    @Serializable
    data class SoftDeleteCard(
        val cardId: String,
        val deletedAt: Long
    ) : UndoableAction {
        override val description: String = "Move card to Trash"
    }

    @Serializable
    data class CreateCard(
        val card: CardEntity,
        val images: List<CardImageEntity> = emptyList()
    ) : UndoableAction {
        override val description: String = "Create card"
    }

    @Serializable
    data class UpdateCards(
        override val description: String,
        val beforeCards: List<CardEntity>,
        val afterCards: List<CardEntity>,
        val beforeImages: List<CardImageEntity> = emptyList(),
        val afterImages: List<CardImageEntity> = emptyList(),
        val includeImages: Boolean = false
    ) : UndoableAction

    @Serializable
    data class MoveCards(
        val beforeCards: List<CardEntity>,
        val afterCards: List<CardEntity>,
        val beforeHistory: List<ReviewHistoryEntity> = emptyList(),
        val afterHistory: List<ReviewHistoryEntity> = emptyList()
    ) : UndoableAction {
        override val description: String = if (beforeCards.size == 1) "Move card" else "Move ${beforeCards.size} cards"
    }

    @Serializable
    data class CreateDeck(
        val deck: DeckEntity
    ) : UndoableAction {
        override val description: String = "Create deck '${deck.title}'"
    }

    @Serializable
    data class UpdateDecks(
        override val description: String,
        val beforeDecks: List<DeckEntity>,
        val afterDecks: List<DeckEntity>
    ) : UndoableAction

    @Serializable
    data class SoftDeleteDecksBatch(
        val beforeDecks: List<DeckEntity>,
        val afterDecks: List<DeckEntity>,
        val beforeCards: List<CardEntity>,
        val afterCards: List<CardEntity>
    ) : UndoableAction {
        override val description: String = "Move deck(s) to Trash"
    }

    @Serializable
    data class SoftDeleteCardsBatch(
        val beforeCards: List<CardEntity>,
        val afterCards: List<CardEntity>
    ) : UndoableAction {
        override val description: String = if (beforeCards.size == 1) "Move card to Trash" else "Move ${beforeCards.size} cards to Trash"
    }

    @Serializable
    data class CategoryMutation(
        override val description: String,
        val beforeCategory: CategoryEntity?,
        val afterCategory: CategoryEntity?,
        val beforeAffectedDecks: List<DeckEntity> = emptyList(),
        val afterAffectedDecks: List<DeckEntity> = emptyList()
    ) : UndoableAction
}

@Serializable
data class UndoRedoSerializedState(
    val undoStack: List<UndoableAction> = emptyList(),
    val redoStack: List<UndoableAction> = emptyList()
)

class UndoRedoManager(private val maxHistory: Int = 50) {
    private val undoStack = ArrayDeque<UndoableAction>()
    private val redoStack = ArrayDeque<UndoableAction>()
    private var lastGroupKey: String? = null
    private var lastGroupTimestampMs: Long = 0L
    @Volatile
    private var suppressionDepth: Int = 0

    val isSuppressed: Boolean get() = suppressionDepth > 0
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoCount: Int get() = undoStack.size
    val redoCount: Int get() = redoStack.size

    fun beginApplying() {
        suppressionDepth += 1
    }

    fun endApplying() {
        suppressionDepth = (suppressionDepth - 1).coerceAtLeast(0)
    }

    inline fun <T> withoutRecording(block: () -> T): T {
        beginApplying()
        return try {
            block()
        } finally {
            endApplying()
        }
    }

    fun peekUndo(): UndoableAction? = undoStack.lastOrNull()
    fun peekRedo(): UndoableAction? = redoStack.lastOrNull()

    fun record(action: UndoableAction) {
        if (isSuppressed) return
        lastGroupKey = null
        lastGroupTimestampMs = 0L
        if (undoStack.size >= maxHistory) undoStack.removeFirst()
        undoStack.addLast(action)
        redoStack.clear()
    }

    /**
     * Records an action and merges rapid consecutive edits sharing the same [groupKey]
     * within [windowMs] into a single logical Undo/Redo entry while preserving the initial
     * before-state and latest after-state. Unrelated actions or separate bulk operations
     * are never merged.
     */
    fun recordGrouped(
        action: UndoableAction,
        groupKey: String,
        windowMs: Long = 1500L,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (isSuppressed) return
        val top = undoStack.lastOrNull()
        val withinWindow = lastGroupKey == groupKey && (nowMs - lastGroupTimestampMs) in 0L..windowMs
        if (withinWindow && top is UndoableAction.UpdateCards && action is UndoableAction.UpdateCards) {
            val topIds = top.beforeCards.map { it.id }
            val nextIds = action.beforeCards.map { it.id }
            if (topIds == nextIds) {
                undoStack.removeLast()
                undoStack.addLast(
                    top.copy(
                        description = action.description,
                        afterCards = action.afterCards,
                        afterImages = if (action.includeImages) action.afterImages else top.afterImages,
                        includeImages = top.includeImages || action.includeImages
                    )
                )
                lastGroupTimestampMs = nowMs
                redoStack.clear()
                return
            }
        }
        if (withinWindow && top is UndoableAction.UpdateDecks && action is UndoableAction.UpdateDecks) {
            val topIds = top.beforeDecks.map { it.id }
            val nextIds = action.beforeDecks.map { it.id }
            if (topIds == nextIds) {
                undoStack.removeLast()
                undoStack.addLast(
                    top.copy(
                        description = action.description,
                        afterDecks = action.afterDecks
                    )
                )
                lastGroupTimestampMs = nowMs
                redoStack.clear()
                return
            }
        }
        if (withinWindow && top is UndoableAction.CategoryMutation && action is UndoableAction.CategoryMutation) {
            val topId = top.beforeCategory?.id
            val nextId = action.beforeCategory?.id
            if (topId != null && topId == nextId && action.afterCategory != null) {
                undoStack.removeLast()
                undoStack.addLast(
                    top.copy(
                        description = action.description,
                        afterCategory = action.afterCategory,
                        afterAffectedDecks = action.afterAffectedDecks
                    )
                )
                lastGroupTimestampMs = nowMs
                redoStack.clear()
                return
            }
        }
        if (undoStack.size >= maxHistory) undoStack.removeFirst()
        undoStack.addLast(action)
        redoStack.clear()
        lastGroupKey = groupKey
        lastGroupTimestampMs = nowMs
    }

    fun popUndo(): UndoableAction? {
        val action = undoStack.removeLastOrNull() ?: return null
        lastGroupKey = null
        lastGroupTimestampMs = 0L
        redoStack.addLast(action)
        return action
    }

    fun popRedo(): UndoableAction? {
        val action = redoStack.removeLastOrNull() ?: return null
        lastGroupKey = null
        lastGroupTimestampMs = 0L
        undoStack.addLast(action)
        return action
    }

    fun serializeState(): String {
        val snapshot = UndoRedoSerializedState(
            undoStack = undoStack.toList(),
            redoStack = redoStack.toList()
        )
        return snapshotJson.encodeToString(snapshot)
    }

    fun restoreSerializedState(raw: String?) {
        if (raw.isNullOrBlank()) return
        runCatching {
            val decoded = snapshotJson.decodeFromString<UndoRedoSerializedState>(raw)
            undoStack.clear()
            redoStack.clear()
            decoded.undoStack.takeLast(maxHistory).forEach { undoStack.addLast(it) }
            decoded.redoStack.takeLast(maxHistory).forEach { redoStack.addLast(it) }
            lastGroupKey = null
            lastGroupTimestampMs = 0L
        }
    }

    companion object {
        private val snapshotJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
