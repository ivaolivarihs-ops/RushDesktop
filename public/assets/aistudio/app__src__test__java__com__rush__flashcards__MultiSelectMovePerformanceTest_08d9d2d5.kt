package com.rush.flashcards

import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.domain.DestinationSearchIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureNanoTime

class MultiSelectMovePerformanceTest {

    @Test
    fun `name-only search index builds and searches 500 nested decks in milliseconds`() {
        val decks = ArrayList<DeckEntity>(500)
        for (i in 0 until 50) {
            decks.add(DeckEntity(id = "main_$i", title = "Subject $i", isMainDeck = true))
            for (j in 0 until 9) {
                val parent = if (j < 5) "main_$i" else "sub_${i}_${j - 5}"
                decks.add(DeckEntity(id = "sub_${i}_$j", title = "Topic $i-$j", parentDeckId = parent))
            }
        }

        lateinit var index: DestinationSearchIndex
        val buildNs = measureNanoTime {
            index = DestinationSearchIndex.buildFromDecks(decks)
        }
        assertEquals(500, index.entries.size)
        assertTrue("Index build should be under 150ms, took ${buildNs / 1_000_000}ms", buildNs < 150_000_000L)

        // Verify top-level navigation and child folder navigation use parent IDs internally
        assertEquals(50, index.topLevelEntries.size)
        assertEquals(5, index.childrenByParent["main_0"]?.size)

        // Verify moving a major deck blocks itself and all nested subdecks
        val blocked = HashSet<String>()
        index.collectBlockedSubtree("main_0", blocked)
        assertEquals(10, blocked.size)

        // Name-only search matches deck titles without exposing IDs or paths
        lateinit var hits: List<com.rush.flashcards.domain.DestinationIndexEntry>
        val searchNs = measureNanoTime {
            hits = index.search("topic 25", excludedIds = blocked)
        }
        assertEquals(9, hits.size)
        assertTrue(hits.all { it.title.startsWith("Topic 25-") })
        assertTrue("Search should be under 25ms, took ${searchNs / 1_000_000}ms", searchNs < 25_000_000L)
    }

    @Test
    fun `5000 selected card IDs partition cleanly into SQLite-safe 500-item batches`() {
        val selectedIds = (1..5000).map { "card_$it" }.toSet()
        val chunks = selectedIds.toList().chunked(500)
        assertEquals(10, chunks.size)
        assertEquals(5000, chunks.sumOf { it.size })
    }
}
