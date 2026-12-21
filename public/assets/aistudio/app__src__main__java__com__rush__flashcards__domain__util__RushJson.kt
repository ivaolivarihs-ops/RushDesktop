package com.rush.flashcards.domain.util

import kotlinx.serialization.json.Json

/**
 * Shared Kotlinx Serialization [Json] instances to avoid allocating duplicate
 * parser configurations across backup, import, export, and domain layers.
 */
object RushJson {
    /** Reads unknown keys safely with default encoding. */
    val ignoreUnknown: Json = Json {
        ignoreUnknownKeys = true
    }

    /** Reads unknown keys safely and always emits default values. */
    val defaults: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** Compact backup/metadata codec that coerces unexpected enum/null values. */
    val coerced: Json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    /** Lenient document/note codec allowing minor formatting looseness. */
    val lenient: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
        isLenient = true
    }

    /** Human-readable exporter codec. */
    val pretty: Json = Json {
        prettyPrint = true
    }
}
