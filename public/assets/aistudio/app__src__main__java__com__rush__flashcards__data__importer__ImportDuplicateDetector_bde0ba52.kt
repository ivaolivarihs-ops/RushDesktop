package com.rush.flashcards.data.importer

/** A likely duplicate found by comparing both the question and answer. */
data class ImportDuplicateMatch(
    val matchedFront: String,
    val matchedBack: String,
    val similarityPercent: Int
)

/** Shared duplicate matcher for every import source. */
object ImportDuplicateDetector {
    private val htmlTag = Regex("<[^>]*>")
    private val nonAlphaNumeric = Regex("[^\\p{L}\\p{N}]")
    private val whitespace = Regex("\\s+")

    fun normalize(text: String): String = text
        .replace(htmlTag, " ")
        .replace("&nbsp;", " ", ignoreCase = true)
        .replace("&amp;", "&", ignoreCase = true)
        .replace("&lt;", "<", ignoreCase = true)
        .replace("&gt;", ">", ignoreCase = true)
        .replace("&quot;", "\"", ignoreCase = true)
        .replace("&apos;", "'", ignoreCase = true)
        .replace("&#39;", "'", ignoreCase = true)
        .replace("&#x27;", "'", ignoreCase = true)
        .replace("&rsquo;", "'", ignoreCase = true)
        .replace("&lsquo;", "'", ignoreCase = true)
        .lowercase()
        .replace(whitespace, " ")
        .replace(nonAlphaNumeric, "")

    fun index(candidates: Iterable<Pair<String, String>>) = DuplicateIndex(candidates)

    fun findMatch(
        front: String,
        back: String,
        candidates: Iterable<Pair<String, String>>
    ): ImportDuplicateMatch? = index(candidates).findMatch(front, back)

    class DuplicateIndex(candidates: Iterable<Pair<String, String>>) {
        private data class NormalizedPair(
            val front: String,
            val back: String,
            val normalizedFront: String,
            val normalizedBack: String
        )

        private val pairsByFrontLength = mutableMapOf<Int, MutableList<NormalizedPair>>()

        init {
            candidates.forEach { (front, back) -> add(front, back) }
        }

        fun add(front: String, back: String) {
            val pair = NormalizedPair(front, back, normalize(front), normalize(back))
            pairsByFrontLength.getOrPut(pair.normalizedFront.length) { mutableListOf() }.add(pair)
        }

        fun findMatch(front: String, back: String): ImportDuplicateMatch? {
            val normalizedFront = normalize(front)
            val normalizedBack = normalize(back)
            if (normalizedFront.isEmpty() || normalizedBack.isEmpty()) return null

            var best: ImportDuplicateMatch? = null
            val minLength = kotlin.math.ceil(normalizedFront.length * 0.8).toInt()
            val maxLength = kotlin.math.floor(normalizedFront.length * 1.25).toInt()
            for (length in minLength..maxLength) for (candidate in pairsByFrontLength[length].orEmpty()) {
                val maxFrontDistance = (maxOf(normalizedFront.length, candidate.normalizedFront.length) * 0.20).toInt()
                val maxBackDistance = (maxOf(normalizedBack.length, candidate.normalizedBack.length) * 0.20).toInt()
                if (kotlin.math.abs(normalizedFront.length - candidate.normalizedFront.length) > maxFrontDistance ||
                    kotlin.math.abs(normalizedBack.length - candidate.normalizedBack.length) > maxBackDistance
                ) continue
                val frontScore = similarityPercent(normalizedFront, candidate.normalizedFront)
                if (frontScore < 80) continue
                val backScore = similarityPercent(normalizedBack, candidate.normalizedBack)
                if (backScore < 80) continue
                val combined = (frontScore + backScore) / 2
                if (best == null || combined > best.similarityPercent) {
                    best = ImportDuplicateMatch(candidate.front, candidate.back, combined)
                    if (combined == 100) break
                }
            }
            return best
        }
    }

    fun similarityPercent(left: String, right: String): Int {
        if (left == right) return 100
        val longest = maxOf(left.length, right.length)
        if (longest == 0) return 100
        val maxDistance = (longest * 0.20).toInt()
        if (kotlin.math.abs(left.length - right.length) > maxDistance) return 0

        // Banded Levenshtein keeps the work proportional to the 20% edit window.
        val cap = maxDistance + 1
        var previous = IntArray(right.length + 1) { index -> if (index <= maxDistance) index else cap }
        var current = IntArray(right.length + 1) { cap }
        for (i in 1..left.length) {
            java.util.Arrays.fill(current, cap)
            if (i <= maxDistance) current[0] = i
            val start = maxOf(1, i - maxDistance)
            val end = minOf(right.length, i + maxDistance)
            var rowMin = cap
            for (j in start..end) {
                current[j] = minOf(
                    previous[j] + 1,
                    current[j - 1] + 1,
                    previous[j - 1] + if (left[i - 1] == right[j - 1]) 0 else 1
                ).coerceAtMost(cap)
                rowMin = minOf(rowMin, current[j])
            }
            if (rowMin > maxDistance) return 0
            val swap = previous
            previous = current
            current = swap
        }
        val distance = previous[right.length]
        if (distance > maxDistance) return 0
        return ((longest - distance) * 100.0 / longest).toInt()
    }
}
