package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.ApproachDirection
import com.example.data.model.LanguageRule
import com.example.data.model.RouteStop
import com.example.data.model.StopConfidence
import com.example.data.model.TrainerMessage
import com.example.data.model.TurnBehavior
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.FirebaseAIException
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ResponseStoppedException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.UnknownException
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLException

private const val TAG = "RouteAiService"
private const val PRIMARY_DECODE_TIMEOUT_MS = 40_000L
private const val FALLBACK_DECODE_TIMEOUT_MS = 50_000L
private const val PRIMARY_CHAT_TIMEOUT_MS = 25_000L
private const val FALLBACK_CHAT_TIMEOUT_MS = 35_000L
private const val TTS_TIMEOUT_MS = 25_000L
private const val MAX_CONCURRENT_PAGE_DECODES = 3
private const val REDECODE_CHUNK_SIZE = 80

class AiTimeoutException(message: String, cause: Throwable? = null) : Exception(message, cause)

private class EmptyAiResponseException(message: String) : Exception(message)

private class IncompleteJsonException(message: String, cause: Throwable? = null) : Exception(message, cause)

private class PageDecodeException(message: String, cause: Throwable? = null) : Exception(message, cause)

private const val GENERIC_SDK_UNKNOWN_MSG = "Something unexpected happened."

fun describeAiError(error: Throwable): String {
    if (error is AiTimeoutException) {
        return error.localizedMessage ?: "Gemini AI took too long to respond. Please try again."
    }
    val chain = generateSequence(error) { it.cause }.take(8).toList()
    val wrapperPrefix = if (
        error !is FirebaseAIException &&
        !error.localizedMessage.isNullOrBlank() &&
        error.localizedMessage != GENERIC_SDK_UNKNOWN_MSG
    ) {
        "${error.localizedMessage}: "
    } else {
        ""
    }
    val timeoutCause = chain.firstOrNull {
        it is TimeoutCancellationException || it is RequestTimeoutException || it is AiTimeoutException
    }
    if (timeoutCause != null) {
        if (timeoutCause is AiTimeoutException && !timeoutCause.localizedMessage.isNullOrBlank()) {
            return "$wrapperPrefix${timeoutCause.localizedMessage}"
        }
        return "${wrapperPrefix}Gemini AI timed out before finishing. Please tap Decode & Optimize again."
    }

    val networkCause = chain.firstOrNull {
        it is UnknownHostException ||
            it is ConnectException ||
            it is NoRouteToHostException ||
            it is SSLException ||
            it is SocketTimeoutException ||
            it is SocketException ||
            it is IOException
    }

    val unknownError = chain.filterIsInstance<UnknownException>().firstOrNull()
    if (unknownError != null) {
        if (networkCause != null) {
            val detail = networkCause.localizedMessage?.takeIf { it.isNotBlank() }
                ?: networkCause.javaClass.simpleName
            val hint = when (networkCause) {
                is UnknownHostException, is ConnectException, is NoRouteToHostException ->
                    "Check Wi-Fi/cellular or VPN connection and try again."
                is SSLException ->
                    "Secure SSL handshake failed (check VPN or device date/time) and try again."
                else ->
                    "Connection was interrupted during AI decoding. Try again or disable VPN temporarily."
            }
            return "$wrapperPrefix$hint ($detail)"
        }
        val inner = unknownError.cause
        return if (inner != null) {
            val innerMsg = inner.localizedMessage?.takeIf { it.isNotBlank() && it != GENERIC_SDK_UNKNOWN_MSG }
                ?: "unexpected error"
            "${wrapperPrefix}Gemini AI failed (${inner.javaClass.simpleName}): $innerMsg"
        } else {
            "${wrapperPrefix}Gemini AI returned an unexpected client error (check VPN/connection)."
        }
    }

    val firebaseErr = chain.filterIsInstance<FirebaseAIException>().firstOrNull()
    if (firebaseErr != null) {
        val base = firebaseErr.localizedMessage?.takeIf { it.isNotBlank() && it != GENERIC_SDK_UNKNOWN_MSG }
            ?: firebaseErr.javaClass.simpleName
        val innerMsg = firebaseErr.cause?.localizedMessage?.takeIf {
            it.isNotBlank() && it != base && it != GENERIC_SDK_UNKNOWN_MSG
        }
        return if (innerMsg != null) "$wrapperPrefix$base ($innerMsg)" else "$wrapperPrefix$base"
    }

    val rootCause = chain.lastOrNull() ?: error
    val msg = chain.mapNotNull { it.localizedMessage?.takeIf { m -> m.isNotBlank() && m != GENERIC_SDK_UNKNOWN_MSG } }
        .firstOrNull()
    return msg ?: rootCause.javaClass.simpleName
}

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

val GEMINI_VOICES = listOf(
    "Kore" to "Warm & Clear",
    "Puck" to "Upbeat & Fast",
    "Charon" to "Calm & Steady",
    "Fenrir" to "Deep & Bold",
    "Aoede" to "Bright & Friendly",
    "Zephyr" to "Crisp & Natural"
)

data class DecodedRouteResult(
    val routeTitle: String,
    val detectedRegion: String,
    val headerNotes: String,
    val stops: List<RouteStop>,
    val failedPageNumbers: List<Int> = emptyList()
)

data class TrainerChatResponse(
    val replyText: String,
    val hasProposedRule: Boolean,
    val proposedToken: String?,
    val proposedMeaning: String?,
    val proposedBehavior: String?,
    val proposedExample: String?
)

data class TtsAudioResult(
    val audioBytes: ByteArray,
    val mimeType: String
)

private sealed interface PageDecodeOutcome {
    data class Success(val pageIndex: Int, val result: DecodedRouteResult) : PageDecodeOutcome
    data class Failure(val pageIndex: Int, val error: Exception) : PageDecodeOutcome
}

open class RouteAiService {

    private val routeDecodeSchema = Schema.obj(
        properties = mapOf(
            "routeTitle" to Schema.string(description = "Route ID and day/title from header"),
            "detectedRegion" to Schema.string(description = "City/state inferred from street names or header"),
            "headerNotes" to Schema.string(description = "Gate codes and header notes; empty if none"),
            "stops" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "rawLine" to Schema.string(description = "Verbatim line from sheet"),
                        "shorthandCode" to Schema.string(description = "Prefix code like START, R, L, XL, XR, VL, ON, M-ON, X"),
                        "turnInstruction" to Schema.string(description = "Brief 2-6 word action; omit for standard turns", nullable = true),
                        "streetName" to Schema.string(description = "Clean street, road, highway, or complex name"),
                        "approachDirection" to Schema.enumeration(
                            values = listOf("LEFT", "RIGHT", "STRAIGHT", "MERGE", "VEER_LEFT", "VEER_RIGHT", "START"),
                            description = "Normalized turn geometry"
                        ),
                        "gateCode" to Schema.string(description = "Gate code if any; omit if none", nullable = true),
                        "deliveryNote" to Schema.string(description = "Brief delivery note if any; omit if none", nullable = true),
                        "prdCount" to Schema.integer(description = "PRD count if > 0; omit if 0", nullable = true),
                        "srvCount" to Schema.integer(description = "SRV count if > 0; omit if 0", nullable = true),
                        "drwCount" to Schema.integer(description = "DRW count if > 0; omit if 0", nullable = true),
                        "confidence" to Schema.enumeration(
                            values = listOf("HIGH", "MEDIUM", "NEEDS_REVIEW"),
                            description = "Extraction confidence"
                        )
                    ),
                    optionalProperties = listOf(
                        "turnInstruction",
                        "gateCode",
                        "deliveryNote",
                        "prdCount",
                        "srvCount",
                        "drwCount",
                        "confidence"
                    )
                ),
                description = "Ordered list of stops/turn lines top-to-bottom, left column then right column"
            )
        )
    )

    private val trainerChatSchema = Schema.obj(
        properties = mapOf(
            "replyText" to Schema.string(description = "Helpful, concise response explaining how you understood the rule or answered the carrier"),
            "hasProposedRule" to Schema.boolean(description = "True if the user taught a new or updated route shorthand token/convention"),
            "proposedToken" to Schema.string(description = "The shorthand token e.g. XL, VL, M-ON, <", nullable = true),
            "proposedMeaning" to Schema.string(description = "Plain-English meaning for the token", nullable = true),
            "proposedBehavior" to Schema.enumeration(
                values = listOf("LEFT", "RIGHT", "STRAIGHT", "MERGE", "VEER_LEFT", "VEER_RIGHT", "NOTE", "GATE_CODE"),
                description = "Category of turn/note behavior"
            ),
            "proposedExample" to Schema.string(description = "Example line from a route sheet if mentioned", nullable = true)
        ),
        optionalProperties = listOf("proposedToken", "proposedMeaning", "proposedExample")
    )

    private fun createRouteDecodeModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = routeDecodeSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private fun createTrainerChatModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = trainerChatSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    // Hydrogen (LOW thinking) gives superior layout accuracy on 2-column route sheets for 1-5 page batches;
    // Flash-Lite (LOW thinking) handles large 6-20 page batches fast and serves as automatic fallback.
    private val accurateDecodeModel by lazy {
        createRouteDecodeModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fastDecodeModel by lazy {
        createRouteDecodeModel("gemini-3.5-flash-lite", ThinkingLevel.LOW)
    }

    private val primaryTrainerModel by lazy {
        createTrainerChatModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackTrainerModel by lazy {
        createTrainerChatModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException ||
            e is QuotaExceededException ||
            e is ResponseStoppedException ||
            e is EmptyAiResponseException ||
            e is IncompleteJsonException ||
            e is AiTimeoutException ||
            e is UnknownException
        ) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun collectStreamOrUnaryText(
        model: GenerativeModel,
        promptText: String? = null,
        promptContent: Content? = null,
        preferUnary: Boolean = false,
        onStreamFallbackTriggered: () -> Unit = {},
        onCharsStreamed: (Int) -> Unit = {}
    ): String {
        suspend fun runUnary(): String {
            val response = if (promptContent != null) {
                model.generateContent(promptContent)
            } else {
                model.generateContent(requireNotNull(promptText))
            }
            val unaryText = response.text.orEmpty()
            if (unaryText.isBlank()) {
                throw EmptyAiResponseException("AI returned an empty unary response.")
            }
            return unaryText
        }

        if (preferUnary) {
            return runUnary()
        }

        suspend fun runStream(): String {
            val buffer = StringBuilder()
            val flow = if (promptContent != null) {
                model.generateContentStream(promptContent)
            } else {
                model.generateContentStream(requireNotNull(promptText))
            }
            flow.collect { chunk ->
                val delta = chunk.text.orEmpty()
                if (delta.isNotEmpty()) {
                    buffer.append(delta)
                    onCharsStreamed(buffer.length)
                }
            }
            val result = buffer.toString()
            if (result.isBlank()) {
                throw EmptyAiResponseException("AI returned an empty streamed response.")
            }
            return result
        }

        return try {
            runStream()
        } catch (e: CancellationException) {
            throw e
        } catch (streamErr: Exception) {
            if (streamErr is UnknownException || streamErr is EmptyAiResponseException) {
                Log.w(
                    TAG,
                    "Streaming failed (${describeAiError(streamErr)}); switching to unary generateContent",
                    streamErr
                )
                onStreamFallbackTriggered()
                runUnary()
            } else {
                throw streamErr
            }
        }
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        primaryTimeoutMs: Long = PRIMARY_CHAT_TIMEOUT_MS,
        fallbackTimeoutMs: Long = FALLBACK_CHAT_TIMEOUT_MS,
        onFallback: () -> Unit = {},
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(primaryTimeoutMs) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${primaryTimeoutMs}ms; falling back", e)
            onFallback()
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model stream cancelled internally; falling back", e)
            onFallback()
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                Log.e(TAG, "Primary model hit non-transient failure: ${describeAiError(e)}", e)
                throw e
            }
            Log.w(TAG, "Primary model hit transient error (${describeAiError(e)}); falling back", e)
            onFallback()
        }

        return try {
            withTimeout(fallbackTimeoutMs) { block(fallback) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw AiTimeoutException(
                "Gemini AI took too long to finish decoding this route sheet. Please tap Decode & Optimize again.",
                e
            )
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            throw IllegalStateException(
                "Gemini AI connection was interrupted before finishing. Please tap Decode & Optimize again.",
                e
            )
        } catch (e: Exception) {
            Log.e(TAG, "Fallback model failed: ${describeAiError(e)}", e)
            throw e
        }
    }

    private fun formatRulesContext(rules: List<LanguageRule>): String {
        if (rules.isEmpty()) {
            return "Standard newspaper delivery conventions: R/L = Turn Right/Left, XL/XR = Turn Left/Right at cross street, VL = Veer Left, ON/M-ON = Continue/Merge onto road, < or > = side of approach, PRD/SRV/DRW = copy counts."
        }
        return rules.joinToString("\n") { rule ->
            "- Token '${rule.token}' [${rule.turnBehavior}]: ${rule.meaning}" +
                if (rule.exampleLine.isNotBlank()) " (Ex: ${rule.exampleLine})" else ""
        }
    }

    protected open suspend fun decodeSinglePage(
        pageIndex: Int,
        totalPages: Int,
        bitmap: Bitmap,
        rules: List<LanguageRule>,
        regionHint: String,
        preferUnary: AtomicBoolean,
        onCharsProgress: (Int) -> Unit,
        onStatusMessage: (String) -> Unit
    ): DecodedRouteResult {
        val pageLabel = if (totalPages > 1) {
            "page ${pageIndex + 1}/$totalPages"
        } else {
            "route sheet"
        }
        val prompt = content {
            text(
                buildString {
                    appendLine("You are an exact newspaper delivery route sheet decoder.")
                    appendLine("Read page ${pageIndex + 1} upright (rotate mentally if sideways): left column top-to-bottom, then right column top-to-bottom.")
                    appendLine("IMPORTANT DISTINCTION — ROUTE HEADERS vs ACTUAL STOPS:")
                    appendLine("- Route sheets contain navigation turn headers (e.g. 'R -- NE 2ND TER', 'L -- NE 6TH ST', 'X -- NE 3RD TER', 'XL -- <NE 3RD ST>', 'U-TURN', 'ON -- ...') above indented house/drop numbers (e.g. '<- 2426', '<- 2420', '-> 328', '<- 1725').")
                    appendLine("- Output ONLY actual customer delivery stops (house/building numbers or named drop locations/boxes) in 'stops'.")
                    appendLine("- Do NOT emit separate stops for 'U-TURN', 'NP', 'NT', 'NF', cross-street turn markers ('X --', 'XL --', 'XR --', 'VL --', 'ON --', 'M-ON --'), or bare street headers that introduce house numbers beneath them.")
                    appendLine("- Instead, combine the street header and house number into streetName (e.g. '2426 NE 2nd Ter') and put the preceding turn direction on the first house stop on that street.")
                    appendLine("- Never repeat, duplicate, or invent stops that are not printed on page ${pageIndex + 1}.")
                    if (regionHint.isNotBlank()) {
                        appendLine("Carrier region hint: $regionHint")
                    }
                    appendLine()
                    appendLine("CUSTOM ROUTE LANGUAGE RULES TAUGHT BY THIS CARRIER:")
                    appendLine(formatRulesContext(rules))
                }
            )
            image(bitmap)
        }

        val useFastPrimary = totalPages > 5
        val primary = if (useFastPrimary) fastDecodeModel else accurateDecodeModel
        val fallback = if (useFastPrimary) accurateDecodeModel else fastDecodeModel

        return runWithFallback(
            primary = primary,
            fallback = fallback,
            primaryTimeoutMs = PRIMARY_DECODE_TIMEOUT_MS,
            fallbackTimeoutMs = FALLBACK_DECODE_TIMEOUT_MS,
            onFallback = {
                preferUnary.set(true)
                onStatusMessage("Retrying $pageLabel with backup AI model...")
            }
        ) { model ->
            val jsonString = collectStreamOrUnaryText(
                model = model,
                promptContent = prompt,
                preferUnary = preferUnary.get(),
                onStreamFallbackTriggered = {
                    preferUnary.set(true)
                    onStatusMessage("Switching $pageLabel to direct mode...")
                },
                onCharsStreamed = onCharsProgress
            )
            parseDecodedRouteJson(jsonString, regionHint, startIndex = 0)
        }
    }

    open suspend fun decodeRoutePages(
        pages: List<Bitmap>,
        rules: List<LanguageRule>,
        regionHint: String,
        onProgress: (String) -> Unit = {}
    ): DecodedRouteResult = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty()) { "At least one page image is required." }

        val total = pages.size
        val concurrency = if (total > 1) MAX_CONCURRENT_PAGE_DECODES else 1
        val semaphore = Semaphore(concurrency)
        val completedCount = AtomicInteger(0)
        val preferUnary = AtomicBoolean(false)

        if (total == 1) {
            onProgress("Analyzing route sheet with Gemini AI...")
        } else {
            onProgress("Decoding $total pages in parallel (0/$total done)...")
        }

        val outcomes: List<PageDecodeOutcome> = coroutineScope {
            pages.mapIndexed { pageIdx, bitmap ->
                async {
                    semaphore.withPermit {
                        currentCoroutineContext().ensureActive()
                        try {
                            val pageResult = decodeSinglePage(
                                pageIndex = pageIdx,
                                totalPages = total,
                                bitmap = bitmap,
                                rules = rules,
                                regionHint = regionHint,
                                preferUnary = preferUnary,
                                onCharsProgress = { chars ->
                                    if (total == 1) {
                                        onProgress("Decoding route sheet ($chars chars)...")
                                    }
                                },
                                onStatusMessage = { msg ->
                                    if (total == 1) {
                                        onProgress(msg)
                                    }
                                }
                            )
                            val done = completedCount.incrementAndGet()
                            if (total > 1) {
                                onProgress("Decoded $done/$total route pages...")
                            }
                            PageDecodeOutcome.Success(pageIdx, pageResult)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            val pageLabel = if (total > 1) "page ${pageIdx + 1}/$total" else "route sheet"
                            if (!isTransientAiFailure(e) && e !is PageDecodeException) {
                                throw PageDecodeException("Error on $pageLabel", e)
                            }
                            completedCount.incrementAndGet()
                            PageDecodeOutcome.Failure(pageIdx, e)
                        }
                    }
                }
            }.awaitAll()
        }

        val successes = outcomes.filterIsInstance<PageDecodeOutcome.Success>().sortedBy { it.pageIndex }
        val failures = outcomes.filterIsInstance<PageDecodeOutcome.Failure>().sortedBy { it.pageIndex }

        if (successes.isEmpty()) {
            val firstFailure = failures.firstOrNull()
                ?: throw IllegalStateException("No route pages could be decoded.")
            val pageLabel = if (total > 1) "page ${firstFailure.pageIndex + 1}/$total" else "route sheet"
            throw PageDecodeException("Error on $pageLabel", firstFailure.error)
        }

        var routeTitle = "Newspaper Delivery Route"
        var detectedRegion = regionHint
        val headerNotesList = mutableListOf<String>()
        val allStops = mutableListOf<RouteStop>()

        successes.forEach { outcome ->
            val parsed = outcome.result
            if (routeTitle == "Newspaper Delivery Route" && parsed.routeTitle.isNotBlank()) {
                routeTitle = parsed.routeTitle
            }
            if (detectedRegion.isBlank() && parsed.detectedRegion.isNotBlank()) {
                detectedRegion = parsed.detectedRegion
            }
            if (parsed.headerNotes.isNotBlank()) {
                headerNotesList.add(parsed.headerNotes)
            }
            parsed.stops.forEach { stop ->
                val seq = allStops.size.toLong()
                allStops.add(stop.copy(originalOrder = seq, optimizedOrder = seq))
            }
        }

        DecodedRouteResult(
            routeTitle = routeTitle.take(120),
            detectedRegion = detectedRegion.take(120),
            headerNotes = headerNotesList.distinct().joinToString(" | ").take(2000),
            stops = allStops,
            failedPageNumbers = failures.map { it.pageIndex + 1 }
        )
    }

    open suspend fun redecodeStopsWithRules(
        existingStops: List<RouteStop>,
        rules: List<LanguageRule>,
        routeTitle: String,
        headerNotes: String,
        regionHint: String
    ): List<RouteStop> = withContext(Dispatchers.IO) {
        if (existingStops.isEmpty()) return@withContext emptyList()

        val sortedStops = existingStops.sortedBy { it.originalOrder }
        val chunks = sortedStops.chunked(REDECODE_CHUNK_SIZE)
        val semaphore = Semaphore(MAX_CONCURRENT_PAGE_DECODES)

        val updatedChunks = coroutineScope {
            chunks.map { chunk ->
                async {
                    semaphore.withPermit {
                        currentCoroutineContext().ensureActive()
                        val linesText = chunk.joinToString("\n") { stop ->
                            "${stop.originalOrder}: ${stop.rawLine} [PRD=${stop.prdCount}, SRV=${stop.srvCount}, DRW=${stop.drwCount}]"
                        }
                        val prompt = buildString {
                            appendLine("Re-decode the following newspaper route lines using the updated carrier language rules.")
                            appendLine("Route: $routeTitle")
                            if (regionHint.isNotBlank()) appendLine("Region: $regionHint")
                            if (headerNotes.isNotBlank()) appendLine("Header notes & gate codes: $headerNotes")
                            appendLine()
                            appendLine("UPDATED CARRIER LANGUAGE RULES:")
                            appendLine(formatRulesContext(rules))
                            appendLine()
                            appendLine("RAW ROUTE LINES (preserve exact count and order):")
                            appendLine(linesText)
                        }

                        val parsed = runWithFallback(
                            primary = fastDecodeModel,
                            fallback = accurateDecodeModel,
                            primaryTimeoutMs = PRIMARY_DECODE_TIMEOUT_MS,
                            fallbackTimeoutMs = FALLBACK_DECODE_TIMEOUT_MS
                        ) { model ->
                            val jsonString = collectStreamOrUnaryText(model = model, promptText = prompt)
                            parseDecodedRouteJson(jsonString, regionHint, startIndex = 0)
                        }

                        chunk.mapIndexed { idx, oldStop ->
                            val updated = parsed.stops.getOrNull(idx)
                            if (updated != null) {
                                oldStop.copy(
                                    shorthandCode = updated.shorthandCode,
                                    turnInstruction = updated.turnInstruction,
                                    streetName = updated.streetName,
                                    approachDirection = updated.approachDirection,
                                    gateCode = updated.gateCode.ifBlank { oldStop.gateCode },
                                    deliveryNote = updated.deliveryNote.ifBlank { oldStop.deliveryNote },
                                    confidence = updated.confidence
                                )
                            } else {
                                oldStop
                            }
                        }
                    }
                }
            }.awaitAll()
        }

        updatedChunks.flatten()
    }

    open suspend fun sendTrainerFeedback(
        userMessage: String,
        history: List<TrainerMessage>,
        currentRules: List<LanguageRule>,
        activeRouteSummary: String
    ): TrainerChatResponse = withContext(Dispatchers.IO) {
        val contextPrompt = buildString {
            appendLine("You are the PressRoute AI Language Trainer helping a newspaper route carrier teach you their route sheet shorthand.")
            appendLine("Current saved shorthand rules:")
            appendLine(formatRulesContext(currentRules))
            if (activeRouteSummary.isNotBlank()) {
                appendLine()
                appendLine("Active route context:")
                appendLine(activeRouteSummary)
            }
            appendLine()
            if (history.isNotEmpty()) {
                appendLine("Recent conversation:")
                history.takeLast(8).forEach { msg ->
                    appendLine("${msg.role}: ${msg.text}")
                }
                appendLine()
            }
            appendLine("Carrier message: $userMessage")
            appendLine("If the carrier is defining, correcting, or clarifying a shorthand token, arrow, turn code, or gate-code convention, set hasProposedRule=true and populate proposedToken, proposedMeaning, proposedBehavior, and proposedExample.")
        }

        val jsonString = runWithFallback(
            primary = primaryTrainerModel,
            fallback = fallbackTrainerModel,
            primaryTimeoutMs = PRIMARY_CHAT_TIMEOUT_MS,
            fallbackTimeoutMs = FALLBACK_CHAT_TIMEOUT_MS
        ) { model ->
            collectStreamOrUnaryText(model = model, promptText = contextPrompt)
        }

        val cleanJson = stripMarkdownJsonFence(jsonString)
        val root = JSONObject(cleanJson)
        val hasRule = root.optBoolean("hasProposedRule", false)
        val token = root.optString("proposedToken", "").takeIf { it.isNotBlank() && it != "null" }
        val meaning = root.optString("proposedMeaning", "").takeIf { it.isNotBlank() && it != "null" }
        val behaviorRaw = root.optString("proposedBehavior", TurnBehavior.NOTE.name)
        val example = root.optString("proposedExample", "").takeIf { it.isNotBlank() && it != "null" }

        TrainerChatResponse(
            replyText = root.optString("replyText", "Got it — noted!"),
            hasProposedRule = hasRule && token != null && meaning != null,
            proposedToken = token,
            proposedMeaning = meaning,
            proposedBehavior = TurnBehavior.fromRaw(behaviorRaw).name,
            proposedExample = example
        )
    }

    @OptIn(PublicPreviewAPI::class)
    open suspend fun generateCoachVoiceAudio(
        text: String,
        voiceName: String
    ): TtsAudioResult = withContext(Dispatchers.IO) {
        val cleanText = text.trim().take(1500)
        require(cleanText.isNotEmpty()) { "Nothing to speak." }

        val ttsModel = Firebase.ai.generativeModel(
            modelName = "gemini-3.1-flash-tts-preview",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.AUDIO)
                speechConfig = SpeechConfig(Voice(voiceName))
            }
        )

        try {
            withTimeout(TTS_TIMEOUT_MS) {
                val response = ttsModel.generateContent(cleanText)
                val audioPart = response.candidates
                    .firstOrNull()
                    ?.content
                    ?.parts
                    ?.filterIsInstance<InlineDataPart>()
                    ?.firstOrNull()
                    ?: throw IllegalStateException("Gemini TTS returned no audio payload.")

                TtsAudioResult(
                    audioBytes = audioPart.inlineData,
                    mimeType = audioPart.mimeType
                )
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw AiTimeoutException("Gemini voice timed out. Please try again.", e)
        }
    }

    private fun stripMarkdownJsonFence(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        val withoutOpen = if (firstNewline != -1) trimmed.substring(firstNewline + 1) else trimmed.removePrefix("```json").removePrefix("```")
        return withoutOpen.removeSuffix("```").trim()
    }

    private fun optCleanString(obj: JSONObject, key: String): String {
        if (obj.isNull(key)) return ""
        return obj.optString(key, "").takeIf { it != "null" }?.trim().orEmpty()
    }

    private fun defaultTurnInstruction(dir: ApproachDirection, street: String): String =
        when (dir) {
            ApproachDirection.START -> "Start at $street"
            ApproachDirection.LEFT -> "Turn left onto $street"
            ApproachDirection.RIGHT -> "Turn right onto $street"
            ApproachDirection.VEER_LEFT -> "Veer left onto $street"
            ApproachDirection.VEER_RIGHT -> "Veer right onto $street"
            ApproachDirection.MERGE -> "Merge onto $street"
            ApproachDirection.STRAIGHT -> "Continue on $street"
        }

    private fun parseDecodedRouteJson(
        jsonString: String,
        fallbackRegion: String,
        startIndex: Int
    ): DecodedRouteResult {
        val cleanJson = stripMarkdownJsonFence(jsonString)
        val root = try {
            JSONObject(cleanJson)
        } catch (e: Exception) {
            throw IncompleteJsonException("AI response was incomplete JSON. Please tap Decode & Optimize again.", e)
        }
        val title = optCleanString(root, "routeTitle").ifBlank { "Newspaper Delivery Route" }
        val detectedRegion = optCleanString(root, "detectedRegion").ifBlank { fallbackRegion }
        val headerNotes = optCleanString(root, "headerNotes")
        val stopsArr = root.optJSONArray("stops")
        val stops = mutableListOf<RouteStop>()

        if (stopsArr != null) {
            for (i in 0 until stopsArr.length()) {
                val obj = stopsArr.optJSONObject(i) ?: continue
                val seq = (startIndex + i).toLong()
                val rawLine = optCleanString(obj, "rawLine").ifBlank {
                    optCleanString(obj, "streetName").ifBlank { "Stop ${seq + 1}" }
                }
                val street = optCleanString(obj, "streetName").ifBlank { rawLine }
                val dir = ApproachDirection.fromRaw(optCleanString(obj, "approachDirection").ifBlank { "STRAIGHT" })
                val conf = StopConfidence.fromRaw(optCleanString(obj, "confidence").ifBlank { "MEDIUM" })
                val instruction = optCleanString(obj, "turnInstruction")
                    .ifBlank { defaultTurnInstruction(dir, street) }
                    .take(300)
                stops.add(
                    RouteStop(
                        originalOrder = seq,
                        optimizedOrder = seq,
                        rawLine = rawLine.take(300),
                        shorthandCode = optCleanString(obj, "shorthandCode").take(40),
                        turnInstruction = instruction,
                        streetName = street.take(200),
                        approachDirection = dir.name,
                        gateCode = optCleanString(obj, "gateCode").take(80),
                        deliveryNote = optCleanString(obj, "deliveryNote").take(500),
                        prdCount = obj.optLong("prdCount", 0L).coerceAtLeast(0L),
                        srvCount = obj.optLong("srvCount", 0L).coerceAtLeast(0L),
                        drwCount = obj.optLong("drwCount", 0L).coerceAtLeast(0L),
                        latitude = 0.0,
                        longitude = 0.0,
                        geocoded = false,
                        completed = false,
                        confidence = conf.name
                    )
                )
            }
        }

        val cleanedStops = cleanAndDedupeStops(stops)

        return DecodedRouteResult(
            routeTitle = title.take(120),
            detectedRegion = detectedRegion.take(120),
            headerNotes = headerNotes.take(2000),
            stops = cleanedStops
        )
    }

    internal fun cleanAndDedupeStops(stops: List<RouteStop>): List<RouteStop> {
        if (stops.isEmpty()) return emptyList()

        val markerTokens = setOf("U-TURN", "UTURN", "U TURN", "NP", "NT", "NF", "N/P", "N/T")
        val navOnlyCodes = setOf("X", "XL", "XR", "VL", "VR", "ON", "M-ON", "U-TURN", "UTURN")
        val houseNumberRegex = Regex("(?<![A-Za-z-])\\b\\d+\\b(?!ST\\b|ND\\b|RD\\b|TH\\b)", RegexOption.IGNORE_CASE)
        fun hasHouseNumber(s: RouteStop): Boolean =
            houseNumberRegex.containsMatchIn(s.streetName) || houseNumberRegex.containsMatchIn(s.rawLine)

        val hasDeliveryDrops = stops.any { s ->
            hasHouseNumber(s) || s.prdCount > 0L || s.srvCount > 0L || s.drwCount > 0L
        }

        val seenKeys = HashSet<String>()
        val result = mutableListOf<RouteStop>()
        var pendingTurnHint: String? = null

        for (index in stops.indices) {
            val stop = stops[index]
            val rawUpper = stop.rawLine.trim().uppercase()
            val streetUpper = stop.streetName.trim().uppercase()
            val codeUpper = stop.shorthandCode.trim().uppercase()

            if (rawUpper in markerTokens || streetUpper in markerTokens) {
                continue
            }

            val stopHasHouse = hasHouseNumber(stop)
            val hasCounts = stop.prdCount > 0L || stop.srvCount > 0L || stop.drwCount > 0L
            val hasNotes = stop.gateCode.isNotBlank() || stop.deliveryNote.isNotBlank()

            if (hasDeliveryDrops && !stopHasHouse && !hasCounts && !hasNotes && codeUpper in navOnlyCodes) {
                pendingTurnHint = stop.turnInstruction.takeIf { it.isNotBlank() }
                continue
            }

            // If this entry has no house number/counts/notes and the immediately following stop
            // is a numbered house on the same street, it's a street turn header, not a separate drop.
            val nextStop = stops.getOrNull(index + 1)
            val isStreetHeaderForNextHouse = !stopHasHouse && !hasCounts && !hasNotes &&
                nextStop != null &&
                hasHouseNumber(nextStop) &&
                streetUpper.length >= 4 &&
                nextStop.streetName.uppercase().contains(streetUpper)
            if (isStreetHeaderForNextHouse) {
                pendingTurnHint = stop.turnInstruction.takeIf { it.isNotBlank() }
                continue
            }

            val dedupeKey = "${streetUpper}|${rawUpper}"
            if (!seenKeys.add(dedupeKey)) {
                continue
            }

            val finalInstruction = if (pendingTurnHint != null &&
                !stop.turnInstruction.contains(pendingTurnHint, ignoreCase = true)
            ) {
                "$pendingTurnHint → ${stop.turnInstruction}".take(300)
            } else {
                stop.turnInstruction
            }
            pendingTurnHint = null

            val seq = result.size.toLong()
            result.add(
                stop.copy(
                    originalOrder = seq,
                    optimizedOrder = seq,
                    turnInstruction = finalInstruction
                )
            )
        }

        return if (result.isNotEmpty()) result else stops
    }
}
