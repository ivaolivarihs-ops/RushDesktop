package com.rush.flashcards.data.export

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.DeckEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.OutputStream
import com.rush.flashcards.domain.util.RushJson

enum class ExportFormat(
    val label: String,
    val extension: String,
    val mimeType: String
) {
    RUSH("RUSH (.rush)", "rush", "application/octet-stream"),
    APKG("Anki (.apkg)", "apkg", "application/octet-stream"),
    CSV("CSV", "csv", "text/csv"),
    TSV("TSV", "tsv", "text/tab-separated-values"),
    TXT("TXT", "txt", "text/plain"),
    JSON("JSON", "json", "application/json")
}

@Serializable
data class ExportedCardJson(
    val deck: String,
    val front: String,
    val back: String,
    val notes: String = "",
    val isFavorite: Boolean = false
)

class DeckExporter(
    private val json: Json = RushJson.pretty
) {
    fun exportTextFormat(
        format: ExportFormat,
        decks: List<DeckEntity>,
        cardsByDeck: Map<String, List<CardEntity>>,
        outputStream: OutputStream
    ): Int {
        val content = buildTextExport(format, decks, cardsByDeck)
        outputStream.write(content.toByteArray(Charsets.UTF_8))
        return decks.sumOf { cardsByDeck[it.id]?.size ?: 0 }
    }

    fun buildTextExport(
        format: ExportFormat,
        decks: List<DeckEntity>,
        cardsByDeck: Map<String, List<CardEntity>>
    ): String {
        val sb = StringBuilder()
        when (format) {
            ExportFormat.CSV -> {
                sb.appendLine("Front,Back,Notes,Deck")
                decks.forEach { deck ->
                    cardsByDeck[deck.id].orEmpty().forEach { card ->
                        sb.append(csvEscape(card.front)).append(',')
                        sb.append(csvEscape(card.back)).append(',')
                        sb.append(csvEscape(card.notes)).append(',')
                        sb.appendLine(csvEscape(deck.title))
                    }
                }
            }
            ExportFormat.TSV -> {
                sb.appendLine("Front\tBack\tNotes\tDeck")
                decks.forEach { deck ->
                    cardsByDeck[deck.id].orEmpty().forEach { card ->
                        sb.append(tsvEscape(card.front)).append('\t')
                        sb.append(tsvEscape(card.back)).append('\t')
                        sb.append(tsvEscape(card.notes)).append('\t')
                        sb.appendLine(tsvEscape(deck.title))
                    }
                }
            }
            ExportFormat.TXT -> {
                decks.forEachIndexed { idx, deck ->
                    if (decks.size > 1) {
                        if (idx > 0) sb.appendLine()
                        sb.appendLine("# Deck: ${deck.title}")
                    }
                    cardsByDeck[deck.id].orEmpty().forEach { card ->
                        val f = card.front.replace("\n", " ").replace("\t", " ")
                        val b = card.back.replace("\n", " ").replace("\t", " ")
                        sb.append(f).append('\t').appendLine(b)
                    }
                }
            }
            ExportFormat.JSON -> {
                val list = mutableListOf<ExportedCardJson>()
                decks.forEach { deck ->
                    cardsByDeck[deck.id].orEmpty().forEach { card ->
                        list.add(
                            ExportedCardJson(
                                deck = deck.title,
                                front = card.front,
                                back = card.back,
                                notes = card.notes,
                                isFavorite = card.isFavorite
                            )
                        )
                    }
                }
                sb.append(json.encodeToString(list))
            }
            ExportFormat.RUSH, ExportFormat.APKG -> Unit
        }
        return sb.toString()
    }

    private fun csvEscape(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        return if (needsQuotes) "\"${value.replace("\"", "\"\"")}\"" else value
    }

    private fun tsvEscape(value: String): String {
        return value.replace("\t", "    ").replace("\r\n", "\\n").replace("\n", "\\n")
    }
}
