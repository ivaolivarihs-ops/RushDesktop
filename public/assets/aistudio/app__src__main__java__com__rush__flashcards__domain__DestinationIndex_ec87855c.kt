package com.rush.flashcards.domain

import com.rush.flashcards.data.local.entity.DeckEntity

/**
 * Lightweight internal destination entry.
 * Holds internal deck/parent identifiers exclusively for navigation and move execution,
 * while exposing only clean display titles to the UI.
 */
data class DestinationIndexEntry(
    val id: String,
    val title: String,
    val parentDeckId: String?,
    val isMainDeck: Boolean,
    val lowerTitle: String,
    val hasChildren: Boolean
)

/**
 * Precomputed, immutable destination registry built off the main thread whenever
 * decks are created, renamed, moved, or deleted.
 * Completely decoupled from flashcard contents, media, and Anki export structures.
 */
data class DestinationSearchIndex(
    val entries: List<DestinationIndexEntry> = emptyList(),
    val entriesById: Map<String, DestinationIndexEntry> = emptyMap(),
    val childrenByParent: Map<String?, List<DestinationIndexEntry>> = emptyMap(),
    val topLevelEntries: List<DestinationIndexEntry> = emptyList()
) {
    /**
     * Collects all descendant IDs (inclusive of [rootId]) using the pre-grouped adjacency map
     * so a deck cannot be moved into itself or any nested subdeck.
     */
    fun collectBlockedSubtree(rootId: String, out: MutableSet<String>) {
        val queue = ArrayDeque<String>()
        if (out.add(rootId)) queue.add(rootId)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            childrenByParent[current].orEmpty().forEach { child ->
                if (out.add(child.id)) queue.add(child.id)
            }
        }
    }

    /**
     * Fast, indexed name-only search over pre-lowercased deck and subdeck titles.
     * Supports multi-token queries (e.g. "cardio rhythm") and ranks prefix matches first.
     */
    fun search(
        rawQuery: String,
        excludedIds: Set<String> = emptySet(),
        limit: Int = 250
    ): List<DestinationIndexEntry> {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) {
            return if (excludedIds.isEmpty()) entries else entries.filter { it.id !in excludedIds }
        }
        val tokens = trimmed.lowercase().split(' ').filter { it.isNotEmpty() }
        if (tokens.isEmpty()) {
            return if (excludedIds.isEmpty()) entries else entries.filter { it.id !in excludedIds }
        }

        val prefixHits = ArrayList<DestinationIndexEntry>()
        val substringHits = ArrayList<DestinationIndexEntry>()
        val firstToken = tokens[0]

        for (entry in entries) {
            if (entry.id in excludedIds) continue
            var matchesAll = true
            for (i in tokens.indices) {
                if (!entry.lowerTitle.contains(tokens[i])) {
                    matchesAll = false
                    break
                }
            }
            if (matchesAll) {
                if (entry.lowerTitle.startsWith(firstToken)) {
                    prefixHits.add(entry)
                } else {
                    substringHits.add(entry)
                }
                if (prefixHits.size + substringHits.size >= limit) break
            }
        }

        if (substringHits.isEmpty()) return prefixHits
        if (prefixHits.isEmpty()) return substringHits
        return ArrayList<DestinationIndexEntry>(prefixHits.size + substringHits.size).apply {
            addAll(prefixHits)
            addAll(substringHits)
        }
    }

    companion object {
        val EMPTY = DestinationSearchIndex()

        fun buildFromDecks(decks: List<DeckEntity>): DestinationSearchIndex {
            if (decks.isEmpty()) return EMPTY
            val activeDecks = decks.filter { it.deletedAt == null && !it.isArchived }
            if (activeDecks.isEmpty()) return EMPTY

            val rawChildren = HashMap<String?, MutableList<DeckEntity>>()
            for (d in activeDecks) {
                rawChildren.getOrPut(d.parentDeckId) { ArrayList() }.add(d)
            }

            val builtEntries = ArrayList<DestinationIndexEntry>(activeDecks.size)
            val entryMap = HashMap<String, DestinationIndexEntry>(activeDecks.size * 2)

            for (d in activeDecks) {
                val item = DestinationIndexEntry(
                    id = d.id,
                    title = d.title,
                    parentDeckId = d.parentDeckId,
                    isMainDeck = d.isMainDeck,
                    lowerTitle = d.title.lowercase(),
                    hasChildren = !rawChildren[d.id].isNullOrEmpty()
                )
                builtEntries.add(item)
                entryMap[d.id] = item
            }

            builtEntries.sortBy { it.lowerTitle }

            val childrenByParent = HashMap<String?, List<DestinationIndexEntry>>(rawChildren.size * 2)
            for ((parentId, children) in rawChildren) {
                childrenByParent[parentId] = children
                    .mapNotNull { entryMap[it.id] }
                    .sortedBy { it.lowerTitle }
            }

            return DestinationSearchIndex(
                entries = builtEntries,
                entriesById = entryMap,
                childrenByParent = childrenByParent,
                topLevelEntries = childrenByParent[null].orEmpty()
            )
        }
    }
}
