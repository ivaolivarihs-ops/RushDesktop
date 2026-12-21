package com.rush.flashcards.data.importer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import com.rush.flashcards.domain.util.RushJson

data class ImportedCardPair(
    val front: String,
    val back: String,
    val imageUrl: String? = null
)

data class ImportedStudySet(
    val title: String,
    val sourceUrl: String?,
    val cards: List<ImportedCardPair>
)

sealed class ImportResult {
    data class Success(val studySet: ImportedStudySet) : ImportResult()
    data class RequiresWebView(
        val url: String,
        val setId: String,
        val fallbackTitle: String
    ) : ImportResult()
    data class Error(val message: String, val isAccessRestricted: Boolean = false) : ImportResult()
}

data class QuizletFolderSetPreview(
    val url: String,
    val setId: String,
    val title: String,
    val cardCount: Int? = null
)

sealed class QuizletFolderResult {
    data class Success(
        val folderTitle: String,
        val folderUrl: String,
        val sets: List<QuizletFolderSetPreview>
    ) : QuizletFolderResult()
    data class RequiresWebView(
        val url: String,
        val fallbackTitle: String
    ) : QuizletFolderResult()
    data class Error(val message: String, val isAccessRestricted: Boolean = false) : QuizletFolderResult()
}

class QuizletImporter(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    private val json = RushJson.ignoreUnknown

    fun isValidQuizletUrl(url: String): Boolean {
        val trimmed = url.trim().lowercase()
        return (trimmed.startsWith("https://") || trimmed.startsWith("http://")) &&
            trimmed.contains("quizlet.com/") &&
            extractSetId(url) != null
    }

    fun isQuizletFolderUrl(url: String): Boolean {
        val trimmed = url.trim().lowercase()
        return (trimmed.startsWith("https://") || trimmed.startsWith("http://")) &&
            trimmed.contains("quizlet.com/") &&
            trimmed.contains("/folders/")
    }

    fun extractFolderFallbackTitle(url: String): String {
        val match = Regex(
            """quizlet\.com/.*/folders/([^/?#]+)""",
            RegexOption.IGNORE_CASE
        ).find(url.trim())
        val rawSlug = match?.groupValues?.getOrNull(1) ?: return "Quizlet Folder"
        val cleaned = rawSlug.replace("-", " ").trim()
        if (cleaned.isBlank()) return "Quizlet Folder"
        return cleaned.split(Regex("\\s+")).joinToString(" ") { word ->
            word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }

    suspend fun fetchFolderSets(rawUrl: String): QuizletFolderResult = withContext(Dispatchers.IO) {
        val url = rawUrl.trim()
        if (!isQuizletFolderUrl(url)) {
            return@withContext QuizletFolderResult.Error(
                "Please enter a valid Quizlet folder URL (for example: https://quizlet.com/user/username/folders/folder-name)."
            )
        }
        val fallbackTitle = extractFolderFallbackTitle(url)
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", MOBILE_CHROME_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.code == 403 || resp.code == 429) {
                    return@withContext QuizletFolderResult.RequiresWebView(url, fallbackTitle)
                }
                if (resp.code == 404) {
                    return@withContext QuizletFolderResult.Error("Quizlet folder not found (HTTP 404). Verify the folder link is public.")
                }
                if (resp.code !in 200..299) {
                    return@withContext QuizletFolderResult.RequiresWebView(url, fallbackTitle)
                }
                val html = resp.body?.string().orEmpty()
                if (html.isBlank() || looksLikeBotChallenge(html)) {
                    return@withContext QuizletFolderResult.RequiresWebView(url, fallbackTitle)
                }
                val parsed = parseFolderHtml(html, url, fallbackTitle)
                if (parsed is QuizletFolderResult.Success && parsed.sets.isNotEmpty()) {
                    return@withContext parsed
                }
                return@withContext QuizletFolderResult.RequiresWebView(url, fallbackTitle)
            }
        } catch (_: Exception) {
            return@withContext QuizletFolderResult.RequiresWebView(url, fallbackTitle)
        }
    }

    fun parseFolderHtml(
        html: String,
        folderUrl: String,
        fallbackTitle: String = "Quizlet Folder"
    ): QuizletFolderResult {
        if (looksLikeBotChallenge(html)) {
            return QuizletFolderResult.RequiresWebView(folderUrl, fallbackTitle)
        }
        val folderTitle = extractTitle(html)
            ?.removeSuffix("Folder | Quizlet")
            ?.removeSuffix("| Quizlet")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: fallbackTitle

        val sets = linkedMapOf<String, QuizletFolderSetPreview>()

        val nextDataMatch = Regex("""<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)
        if (nextDataMatch != null) {
            collectFolderSetsFromAnyJson(nextDataMatch.groupValues[1], sets)
        }

        // Also scan anchor tags pointing to study sets
        val anchorRegex = Regex(
            """<a[^>]*href="(https?://quizlet\.com/(?:[a-z]{2}(?:-[a-z]{2})?/)?\d+[^"]*|/(?:[a-z]{2}(?:-[a-z]{2})?/)?\d+[^"]*)"[^>]*>(.*?)</a>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        anchorRegex.findAll(html).forEach { match ->
            val rawHref = match.groupValues[1].trim()
            val fullUrl = if (rawHref.startsWith("http")) rawHref else "https://quizlet.com$rawHref"
            val setId = extractSetId(fullUrl) ?: return@forEach
            val anchorText = cleanHtmlText(match.groupValues[2])
            val title = anchorText.takeIf { it.isNotBlank() && !it.all { ch -> ch.isDigit() } }
                ?: extractFallbackTitle(fullUrl)
            if (!sets.containsKey(setId)) {
                sets[setId] = QuizletFolderSetPreview(
                    url = fullUrl.substringBefore("?"),
                    setId = setId,
                    title = title
                )
            }
        }

        return if (sets.isNotEmpty()) {
            QuizletFolderResult.Success(
                folderTitle = folderTitle,
                folderUrl = folderUrl,
                sets = sets.values.toList()
            )
        } else {
            QuizletFolderResult.RequiresWebView(folderUrl, fallbackTitle)
        }
    }

    fun parseFolderWebViewPayload(
        payloadJson: String,
        folderUrl: String,
        fallbackTitle: String
    ): QuizletFolderResult {
        return try {
            val root = json.parseToJsonElement(payloadJson).jsonObject
            val rawTitle = root["title"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.removeSuffix("Folder | Quizlet")
                ?.removeSuffix("| Quizlet")
                ?.trim()
                ?.takeIf { it.isNotBlank() && !it.contains("Just a moment", ignoreCase = true) }
            val folderTitle = rawTitle ?: fallbackTitle

            val sets = linkedMapOf<String, QuizletFolderSetPreview>()
            val domSets = root["folderSets"] as? JsonArray
            domSets?.forEach { elem ->
                val obj = elem as? JsonObject ?: return@forEach
                val url = obj["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val setId = obj["setId"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?: extractSetId(url)
                    ?: return@forEach
                val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: extractFallbackTitle(url)
                val count = obj["cardCount"]?.jsonPrimitive?.intOrNull
                if (!sets.containsKey(setId)) {
                    sets[setId] = QuizletFolderSetPreview(
                        url = if (url.startsWith("http")) url else "https://quizlet.com/$setId/",
                        setId = setId,
                        title = title,
                        cardCount = count
                    )
                }
            }

            if (sets.isEmpty()) {
                val nextData = root["nextData"]?.jsonPrimitive?.contentOrNull
                if (!nextData.isNullOrBlank()) {
                    collectFolderSetsFromAnyJson(nextData, sets)
                }
            }

            if (sets.isNotEmpty()) {
                QuizletFolderResult.Success(
                    folderTitle = folderTitle,
                    folderUrl = folderUrl,
                    sets = sets.values.toList()
                )
            } else {
                val errorMsg = root["error"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                QuizletFolderResult.Error(
                    errorMsg ?: "No study sets found in this folder yet. If Quizlet shows a security check or login prompt, complete it in the browser view and tap Extract again.",
                    isAccessRestricted = true
                )
            }
        } catch (e: Exception) {
            QuizletFolderResult.Error("Failed to parse Quizlet folder: ${e.localizedMessage ?: "Unknown error"}")
        }
    }

    private fun collectFolderSetsFromAnyJson(
        jsonStr: String,
        out: MutableMap<String, QuizletFolderSetPreview>
    ) {
        runCatching {
            val root = json.parseToJsonElement(jsonStr)
            collectFolderSets(root, out)
        }
    }

    private fun collectFolderSets(
        element: JsonElement,
        out: MutableMap<String, QuizletFolderSetPreview>
    ) {
        when (element) {
            is JsonObject -> {
                val idVal = element["id"]?.jsonPrimitive?.contentOrNull
                val webUrl = element["webUrl"]?.jsonPrimitive?.contentOrNull
                    ?: element["_webUrl"]?.jsonPrimitive?.contentOrNull
                    ?: element["url"]?.jsonPrimitive?.contentOrNull
                val title = element["title"]?.jsonPrimitive?.contentOrNull?.trim()
                val numTerms = element["numTerms"]?.jsonPrimitive?.intOrNull
                if (idVal != null && idVal.all { it.isDigit() } && !title.isNullOrBlank()) {
                    val candidateUrl = when {
                        !webUrl.isNullOrBlank() && webUrl.startsWith("http") -> webUrl
                        !webUrl.isNullOrBlank() -> "https://quizlet.com$webUrl"
                        else -> "https://quizlet.com/$idVal/"
                    }
                    if (extractSetId(candidateUrl) != null && !out.containsKey(idVal)) {
                        out[idVal] = QuizletFolderSetPreview(
                            url = candidateUrl.substringBefore("?"),
                            setId = idVal,
                            title = title,
                            cardCount = numTerms
                        )
                    }
                }
                element.values.forEach { collectFolderSets(it, out) }
            }
            is JsonArray -> element.forEach { collectFolderSets(it, out) }
            else -> Unit
        }
    }

    fun extractSetId(url: String): String? {
        val match = Regex(
            """quizlet\.com/(?:[a-z]{2}(?:-[a-z]{2})?/)?(\d+)(?:/|\?|$)""",
            RegexOption.IGNORE_CASE
        ).find(url.trim())
        return match?.groupValues?.getOrNull(1)
    }

    fun extractFallbackTitle(url: String): String {
        val slugMatch = Regex(
            """quizlet\.com/(?:[a-z]{2}(?:-[a-z]{2})?/)?\d+/([^/?#]+)""",
            RegexOption.IGNORE_CASE
        ).find(url.trim())
        val rawSlug = slugMatch?.groupValues?.getOrNull(1) ?: return "Imported Quizlet Set"
        val cleaned = rawSlug
            .removeSuffix("-flash-cards")
            .removeSuffix("-flashcards")
            .replace("-", " ")
            .trim()
        if (cleaned.isBlank()) return "Imported Quizlet Set"
        return cleaned.split(Regex("\\s+")).joinToString(" ") { word ->
            word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }

    suspend fun importFromUrl(rawUrl: String): ImportResult = withContext(Dispatchers.IO) {
        val url = rawUrl.trim()
        val setId = extractSetId(url)
        if (!url.lowercase().startsWith("http") || !url.lowercase().contains("quizlet.com/") || setId == null) {
            return@withContext ImportResult.Error(
                "Please enter a valid Quizlet study set URL (for example: https://quizlet.com/ph/1242110989/familiarize-all-flash-cards/)."
            )
        }

        val fallbackTitle = extractFallbackTitle(url)
        var hitBotProtection = false

        // 1. Try Quizlet's paginated WebAPI 3.4 directly
        try {
            val apiResult = fetchAllPagesFromWebApi(setId, fallbackTitle, url)
            if (apiResult is ImportResult.Success) return@withContext apiResult
            if (apiResult is ImportResult.RequiresWebView) hitBotProtection = true
            if (apiResult is ImportResult.Error && apiResult.isAccessRestricted) hitBotProtection = true
        } catch (_: Exception) {
            // Fall through to HTML strategies
        }

        // 2. Try direct HTML fetch
        try {
            val htmlRes = fetchHtmlAndParse(url, url, setId, fallbackTitle)
            if (htmlRes is ImportResult.Success) return@withContext htmlRes
            if (htmlRes is ImportResult.RequiresWebView) hitBotProtection = true
            if (htmlRes is ImportResult.Error && !htmlRes.isAccessRestricted) return@withContext htmlRes
        } catch (e: Exception) {
            // Fall through to embed URL
        }

        // 3. Try Quizlet embed endpoint (often lighter markup)
        try {
            val embedUrl = "https://quizlet.com/$setId/flashcards/embed"
            val embedRes = fetchHtmlAndParse(embedUrl, url, setId, fallbackTitle)
            if (embedRes is ImportResult.Success) return@withContext embedRes
            if (embedRes is ImportResult.RequiresWebView) hitBotProtection = true
        } catch (_: Exception) {
            // Fall through
        }

        if (hitBotProtection) {
            return@withContext ImportResult.RequiresWebView(
                url = url,
                setId = setId,
                fallbackTitle = fallbackTitle
            )
        }

        ImportResult.RequiresWebView(
            url = url,
            setId = setId,
            fallbackTitle = fallbackTitle
        )
    }

    private fun fetchAllPagesFromWebApi(setId: String, title: String, sourceUrl: String): ImportResult {
        val allCards = mutableListOf<ImportedCardPair>()
        var page = 1
        var pagingToken: String? = null
        val perPage = 200

        while (page <= 50) {
            val apiUrl = buildString {
                append("https://quizlet.com/webapi/3.4/studiable-item-documents")
                append("?filters%5BstudiableContainerId%5D=").append(setId)
                append("&filters%5BstudiableContainerType%5D=1")
                append("&perPage=").append(perPage)
                append("&page=").append(page)
                if (!pagingToken.isNullOrBlank()) {
                    append("&pagingToken=").append(pagingToken)
                }
            }

            val req = Request.Builder()
                .url(apiUrl)
                .header("User-Agent", MOBILE_CHROME_UA)
                .header("Accept", "application/json, text/plain, */*")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Referer", sourceUrl)
                .build()

            client.newCall(req).execute().use { resp ->
                if (resp.code == 403 || resp.code == 429) {
                    return ImportResult.RequiresWebView(sourceUrl, setId, title)
                }
                if (resp.code == 404) {
                    return ImportResult.Error("This Quizlet set was not found (HTTP 404). Verify the link is public and active.")
                }
                if (resp.code !in 200..299) {
                    return ImportResult.Error("Quizlet returned HTTP ${resp.code}.", isAccessRestricted = true)
                }
                val body = resp.body?.string().orEmpty()
                if (looksLikeBotChallenge(body)) {
                    return ImportResult.RequiresWebView(sourceUrl, setId, title)
                }
                val parsed = parseWebApiResponsePage(body)
                allCards.addAll(parsed.cards)
                if (parsed.cards.size < perPage || parsed.nextPagingToken.isNullOrBlank()) {
                    return if (allCards.isNotEmpty()) {
                        ImportResult.Success(
                            ImportedStudySet(
                                title = title,
                                sourceUrl = sourceUrl,
                                cards = allCards.distinctBy { it.front to it.back }
                            )
                        )
                    } else {
                        ImportResult.Error("No cards found in Quizlet API response.", isAccessRestricted = true)
                    }
                }
                pagingToken = parsed.nextPagingToken
                page++
            }
        }

        return if (allCards.isNotEmpty()) {
            ImportResult.Success(ImportedStudySet(title = title, sourceUrl = sourceUrl, cards = allCards.distinctBy { it.front to it.back }))
        } else {
            ImportResult.Error("Could not retrieve flashcards from Quizlet.", isAccessRestricted = true)
        }
    }

    private fun fetchHtmlAndParse(
        fetchUrl: String,
        originalUrl: String,
        setId: String,
        fallbackTitle: String
    ): ImportResult {
        val request = Request.Builder()
            .url(fetchUrl)
            .header("User-Agent", MOBILE_CHROME_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()

        client.newCall(request).execute().use { response ->
            when (response.code) {
                403, 429 -> return ImportResult.RequiresWebView(originalUrl, setId, fallbackTitle)
                404 -> return ImportResult.Error("This Quizlet set was not found (404). Check that the link is public.")
                !in 200..299 -> return ImportResult.Error("Unable to fetch Quizlet set (HTTP ${response.code}).", isAccessRestricted = true)
            }
            val html = response.body?.string().orEmpty()
            if (html.isBlank()) {
                return ImportResult.Error("Received an empty response from Quizlet.", isAccessRestricted = true)
            }
            return parseQuizletHtml(html, originalUrl, fallbackTitle)
        }
    }

    fun parseQuizletHtml(
        html: String,
        sourceUrl: String,
        fallbackTitle: String = "Imported Quizlet Set"
    ): ImportResult {
        if (looksLikeBotChallenge(html)) {
            val setId = extractSetId(sourceUrl)
            return if (setId != null) {
                ImportResult.RequiresWebView(sourceUrl, setId, fallbackTitle)
            } else {
                ImportResult.Error(
                    "Quizlet is protected by anti-bot verification on this link. Use the built-in browser extractor or file/text import.",
                    isAccessRestricted = true
                )
            }
        }

        val title = extractTitle(html) ?: fallbackTitle

        val nextDataRegex = Regex("""<script[^>]*id="__NEXT_DATA__"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
        val nextDataMatch = nextDataRegex.find(html)
        if (nextDataMatch != null) {
            val cards = extractCardsFromAnyJson(nextDataMatch.groupValues[1])
            if (cards.isNotEmpty()) {
                return ImportResult.Success(ImportedStudySet(title = title, sourceUrl = sourceUrl, cards = cards))
            }
        }

        val termRegex = Regex(
            """SetPageTerm-wordText[^>]*>.*?<span[^>]*>(.*?)</span>.*?SetPageTerm-definitionText[^>]*>.*?<span[^>]*>(.*?)</span>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val htmlPairs = termRegex.findAll(html).mapNotNull { m ->
            val q = cleanHtmlText(m.groupValues[1])
            val a = cleanHtmlText(m.groupValues[2])
            if (q.isNotBlank() && a.isNotBlank()) ImportedCardPair(q, a) else null
        }.toList()

        if (htmlPairs.isNotEmpty()) {
            return ImportResult.Success(ImportedStudySet(title = title, sourceUrl = sourceUrl, cards = htmlPairs))
        }

        val setId = extractSetId(sourceUrl)
        return if (setId != null) {
            ImportResult.RequiresWebView(sourceUrl, setId, fallbackTitle)
        } else {
            ImportResult.Error(
                "Could not extract flashcards from this Quizlet page. The set may be private or require sign-in.",
                isAccessRestricted = true
            )
        }
    }

    /**
     * Parses the JSON payload sent by our in-app WebView JS bridge.
     */
    fun parseWebViewPayload(payloadJson: String, sourceUrl: String, fallbackTitle: String): ImportResult {
        return try {
            val root = json.parseToJsonElement(payloadJson).jsonObject
            val rawTitle = root["title"]?.jsonPrimitive?.contentOrNull?.trim()
                ?.removeSuffix("Flashcards | Quizlet")
                ?.removeSuffix("| Quizlet")
                ?.trim()
                ?.removeSuffix("Flashcards")
                ?.trim()
                ?.takeIf { it.isNotBlank() && !it.contains("Just a moment", ignoreCase = true) }
            val title = rawTitle ?: fallbackTitle

            val errorMsg = root["error"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

            val collected = mutableListOf<ImportedCardPair>()

            // 1. Check WebAPI items array
            root["apiItems"]?.let { collectTermPairs(it, collected) }

            // 2. Check __NEXT_DATA__ string if present
            if (collected.isEmpty()) {
                val nextData = root["nextData"]?.jsonPrimitive?.contentOrNull
                if (!nextData.isNullOrBlank()) {
                    collected.addAll(extractCardsFromAnyJson(nextData))
                }
            }

            // 3. Check DOM scraped pairs
            if (collected.isEmpty()) {
                val domPairs = root["domPairs"] as? JsonArray
                domPairs?.forEach { elem ->
                    val obj = elem as? JsonObject ?: return@forEach
                    val f = obj["front"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val b = obj["back"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (f.isNotBlank() && b.isNotBlank()) {
                        collected.add(ImportedCardPair(f, b))
                    }
                }
            }

            val distinct = collected.distinctBy { it.front to it.back }
            if (distinct.isNotEmpty()) {
                ImportResult.Success(ImportedStudySet(title = title, sourceUrl = sourceUrl, cards = distinct))
            } else {
                ImportResult.Error(
                    errorMsg ?: "No flashcards found yet. If Quizlet shows a verification check or login prompt, complete it in the browser view and tap Extract again.",
                    isAccessRestricted = true
                )
            }
        } catch (e: Exception) {
            ImportResult.Error("Failed to parse Quizlet data: ${e.localizedMessage ?: "Unknown error"}")
        }
    }

    fun parseManualText(title: String, rawText: String): ImportResult {
        val cleanTitle = title.trim().ifBlank { "Imported Study Set" }
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        val pairs = mutableListOf<ImportedCardPair>()

        for (line in lines) {
            val parts = when {
                line.contains("\t") -> line.split("\t", limit = 2)
                line.contains(" :: ") -> line.split(" :: ", limit = 2)
                line.contains(" - ") -> line.split(" - ", limit = 2)
                line.contains(";") -> line.split(";", limit = 2)
                line.contains(",") -> line.split(",", limit = 2)
                else -> emptyList()
            }
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                pairs.add(ImportedCardPair(parts[0].trim(), parts[1].trim()))
            }
        }

        if (pairs.isEmpty()) {
            return ImportResult.Error(
                "No valid term/definition pairs found. Separate each question and answer with Tab, ' :: ', ' - ', semicolon, or comma."
            )
        }
        return ImportResult.Success(ImportedStudySet(title = cleanTitle, sourceUrl = null, cards = pairs))
    }

    private data class WebApiPage(
        val cards: List<ImportedCardPair>,
        val nextPagingToken: String?
    )

    private fun parseWebApiResponsePage(jsonStr: String): WebApiPage {
        val cards = mutableListOf<ImportedCardPair>()
        var nextToken: String? = null
        runCatching {
            val root = json.parseToJsonElement(jsonStr).jsonObject
            val responses = root["responses"]?.jsonArray
            val firstResp = responses?.firstOrNull()?.jsonObject
            nextToken = firstResp?.get("paging")?.jsonObject?.get("token")?.jsonPrimitive?.contentOrNull
            val models = firstResp?.get("models")
            if (models != null) {
                collectTermPairs(models, cards)
            } else {
                collectTermPairs(root, cards)
            }
        }
        return WebApiPage(cards, nextToken)
    }

    fun extractCardsFromAnyJson(jsonStr: String): List<ImportedCardPair> {
        val results = mutableListOf<ImportedCardPair>()
        runCatching {
            val root = json.parseToJsonElement(jsonStr)
            collectTermPairs(root, results)
        }
        return results.distinctBy { it.front to it.back }
    }

    private fun collectTermPairs(element: JsonElement, out: MutableList<ImportedCardPair>) {
        when (element) {
            is JsonObject -> {
                // Format 1: Quizlet WebAPI 3.4 studiableItem with cardSides
                val cardSides = element["cardSides"] as? JsonArray
                if (cardSides != null && cardSides.size >= 2) {
                    val frontSide = cardSides.firstOrNull { side ->
                        val obj = side as? JsonObject ?: return@firstOrNull false
                        obj["sideId"]?.jsonPrimitive?.intOrNull == 0 ||
                            obj["label"]?.jsonPrimitive?.contentOrNull.equals("word", ignoreCase = true)
                    } ?: cardSides.getOrNull(0)
                    val backSide = cardSides.firstOrNull { side ->
                        val obj = side as? JsonObject ?: return@firstOrNull false
                        obj["sideId"]?.jsonPrimitive?.intOrNull == 1 ||
                            obj["label"]?.jsonPrimitive?.contentOrNull.equals("definition", ignoreCase = true)
                    } ?: cardSides.getOrNull(1)

                    val frontText = extractSideText(frontSide)
                    val backText = extractSideText(backSide)
                    if (frontText.isNotBlank() && backText.isNotBlank()) {
                        out.add(ImportedCardPair(frontText, backText))
                        return
                    }
                }

                // Format 2: Legacy / __NEXT_DATA__ word + definition
                val word = element["word"]?.jsonPrimitive?.contentOrNull
                val def = element["definition"]?.jsonPrimitive?.contentOrNull
                if (!word.isNullOrBlank() && !def.isNullOrBlank()) {
                    out.add(ImportedCardPair(word.trim(), def.trim()))
                }

                element.values.forEach { collectTermPairs(it, out) }
            }
            is JsonArray -> element.forEach { collectTermPairs(it, out) }
            else -> Unit
        }
    }

    private fun extractSideText(sideElement: JsonElement?): String {
        val obj = sideElement as? JsonObject ?: return ""
        val mediaArr = obj["media"] as? JsonArray ?: return ""
        val textParts = mediaArr.mapNotNull { m ->
            val mObj = m as? JsonObject ?: return@mapNotNull null
            mObj["plainText"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                ?: mObj["text"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
        }
        return textParts.joinToString("\n").trim()
    }

    private fun looksLikeBotChallenge(content: String): Boolean {
        return content.contains("cf-browser-verification", ignoreCase = true) ||
            content.contains("Just a moment...", ignoreCase = true) ||
            content.contains("challenge-platform", ignoreCase = true) ||
            content.contains("Enable JavaScript and cookies to continue", ignoreCase = true)
    }

    private fun extractTitle(html: String): String? {
        val ogTitle = Regex("<meta[^>]*property=\"og:title\"[^>]*content=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)
        val tagTitle = Regex("""<title>(.*?)</title>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .find(html)?.groupValues?.getOrNull(1)
        val raw = (ogTitle ?: tagTitle)?.let { cleanHtmlText(it) } ?: return null
        return raw.removeSuffix("Flashcards | Quizlet").removeSuffix("| Quizlet").trim().removeSuffix("Flashcards").trim().ifBlank { null }
    }

    private fun cleanHtmlText(raw: String): String {
        return raw
            .replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    companion object {
        const val MOBILE_CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        fun buildWebViewFolderExtractionJs(): String {
            return """
                (function() {
                    try {
                        var h1 = document.querySelector('h1');
                        var og = document.querySelector('meta[property="og:title"]');
                        var title = (h1 && h1.innerText ? h1.innerText.trim() : '') ||
                                    (og ? og.getAttribute('content') : '') ||
                                    document.title || '';
                        var seen = {};
                        var folderSets = [];
                        var links = document.querySelectorAll('a[href]');
                        for (var i = 0; i < links.length; i++) {
                            var a = links[i];
                            var href = a.href || a.getAttribute('href') || '';
                            var m = href.match(/quizlet\.com\/(?:[a-z]{2}(?:-[a-z]{2})?\/)?(\d+)(?:\/|\?|$)/i);
                            if (m && m[1]) {
                                var sid = m[1];
                                if (!seen[sid]) {
                                    seen[sid] = true;
                                    var cleanUrl = href.split('?')[0];
                                    var label = (a.innerText || '').trim().split('\n')[0].trim();
                                    folderSets.push({
                                        url: cleanUrl,
                                        setId: sid,
                                        title: label
                                    });
                                }
                            }
                        }
                        var nextEl = document.getElementById('__NEXT_DATA__');
                        var nextData = nextEl ? nextEl.textContent : '';
                        window.RushQuizletBridge.onExtracted(JSON.stringify({
                            title: title,
                            folderSets: folderSets,
                            nextData: nextData
                        }));
                    } catch (e) {
                        window.RushQuizletBridge.onExtracted(JSON.stringify({
                            title: document.title || '',
                            folderSets: [],
                            nextData: '',
                            error: String(e)
                        }));
                    }
                })();
            """.trimIndent()
        }

        fun buildWebViewExtractionJs(setId: String): String {
            return """
                (async function() {
                    try {
                        var h1 = document.querySelector('h1');
                        var og = document.querySelector('meta[property="og:title"]');
                        var title = (h1 && h1.innerText ? h1.innerText.trim() : '') ||
                                    (og ? og.getAttribute('content') : '') ||
                                    document.title || '';
                        var apiItems = [];
                        var page = 1;
                        var pagingToken = '';
                        var perPage = 200;
                        while (page <= 50) {
                            var qs = 'filters%5BstudiableContainerId%5D=$setId&filters%5BstudiableContainerType%5D=1&perPage=' + perPage + '&page=' + page;
                            if (pagingToken) qs += '&pagingToken=' + encodeURIComponent(pagingToken);
                            var resp = await fetch('https://quizlet.com/webapi/3.4/studiable-item-documents?' + qs, { credentials: 'include' });
                            if (!resp.ok) break;
                            var data = await resp.json();
                            var firstResp = data && data.responses && data.responses[0];
                            var items = (firstResp && firstResp.models && firstResp.models.studiableItem) || [];
                            if (items.length === 0) break;
                            for (var i = 0; i < items.length; i++) apiItems.push(items[i]);
                            pagingToken = (firstResp && firstResp.paging && firstResp.paging.token) || '';
                            if (items.length < perPage || !pagingToken) break;
                            page++;
                        }
                        var nextEl = document.getElementById('__NEXT_DATA__');
                        var nextData = nextEl ? nextEl.textContent : '';
                        var domPairs = [];
                        if (apiItems.length === 0) {
                            var words = document.querySelectorAll('.SetPageTerm-wordText');
                            var defs = document.querySelectorAll('.SetPageTerm-definitionText');
                            for (var j = 0; j < Math.min(words.length, defs.length); j++) {
                                var f = (words[j].innerText || '').trim();
                                var b = (defs[j].innerText || '').trim();
                                if (f && b) domPairs.push({ front: f, back: b });
                            }
                            if (domPairs.length === 0) {
                                var sides = document.querySelectorAll('[data-testid="set-page-card-side"]');
                                for (var k = 0; k + 1 < sides.length; k += 2) {
                                    var sf = (sides[k].innerText || '').trim();
                                    var sb = (sides[k + 1].innerText || '').trim();
                                    if (sf && sb) domPairs.push({ front: sf, back: sb });
                                }
                            }
                        }
                        window.RushQuizletBridge.onExtracted(JSON.stringify({
                            title: title,
                            apiItems: apiItems,
                            nextData: nextData,
                            domPairs: domPairs
                        }));
                    } catch (e) {
                        window.RushQuizletBridge.onExtracted(JSON.stringify({
                            title: document.title || '',
                            apiItems: [],
                            nextData: '',
                            domPairs: [],
                            error: String(e)
                        }));
                    }
                })();
            """.trimIndent()
        }
    }
}
