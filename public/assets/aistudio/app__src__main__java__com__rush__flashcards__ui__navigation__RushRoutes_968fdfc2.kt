package com.rush.flashcards.ui.navigation

import com.rush.flashcards.data.local.entity.StudyCardFilter

object RushRoutes {
    const val HOME = "home"
    const val ALL_DECKS = "all_decks"
    const val CATEGORIES = "categories"
    const val FAVORITES = "favorites"
    const val RECENTLY_STUDIED = "recently_studied"
    const val HISTORY = "history"
    const val IMPORT = "import"
    const val CREATE = "create"
    const val EXPORT = "export"
    const val TRASH = "trash"
    const val SETTINGS = "settings"
    const val SEARCH = "search"
    const val DECK_DETAIL = "deck/{deckId}"
    const val DECK_NOTES = "deck/{deckId}/notes"
    const val REVIEWER = "review/{deckId}?cardType={cardType}"
    const val REVIEW_MAIN_DECK = "review_main/{deckId}?cardType={cardType}"
    const val REVIEW_CRAM = "review_cram/{deckId}/{filter}?cardType={cardType}&reset={reset}"
    const val DIAGNOSTIC_INTRO = "diagnostic_intro"
    const val DIAGNOSTIC_SESSION = "diagnostic_session/{assessmentId}"
    const val DIAGNOSTIC_RESULTS = "diagnostic_results?assessmentId={assessmentId}"

    fun deckDetail(deckId: String) = "deck/$deckId"

    fun deckNotes(deckId: String) = "deck/$deckId/notes"

    fun diagnosticSession(assessmentId: String) = "diagnostic_session/$assessmentId"

    fun diagnosticResults(assessmentId: String? = null): String =
        if (!assessmentId.isNullOrBlank()) "diagnostic_results?assessmentId=$assessmentId"
        else "diagnostic_results"

    fun reviewer(deckId: String, cardFilter: StudyCardFilter? = null): String =
        if (cardFilter != null) "review/$deckId?cardType=${cardFilter.name}" else "review/$deckId"

    fun reviewMainDeck(deckId: String, cardFilter: StudyCardFilter? = null): String =
        if (cardFilter != null) "review_main/$deckId?cardType=${cardFilter.name}" else "review_main/$deckId"

    fun reviewCram(
        deckId: String,
        filter: String = "ALL",
        cardFilter: StudyCardFilter? = null,
        reset: Boolean = false
    ): String {
        val params = buildList {
            if (cardFilter != null) add("cardType=${cardFilter.name}")
            if (reset) add("reset=true")
        }
        return if (params.isEmpty()) {
            "review_cram/$deckId/$filter"
        } else {
            "review_cram/$deckId/$filter?${params.joinToString("&")}"
        }
    }
}
