package io.legado.app.help.ai

import io.legado.app.help.http.KmpHttpClient
import io.legado.app.help.http.OkHttpClientProviders
import io.legado.app.help.http.newCallResponse
import io.legado.app.help.http.postJson
import io.legado.app.help.http.text
import io.legado.app.utils.KS_JSON
import io.legado.app.utils.parseToJsonElementLenient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * 底层 HTTP 传输抽象，便于单元测试注入桩实现而不依赖真实网络或平台初始化。
 */
fun interface AiHttpTransport {
    suspend fun postJson(
        url: String,
        headers: Map<String, String>,
        body: String,
        timeoutMs: Long,
    ): AiHttpResponse

    suspend fun getJson(
        url: String,
        headers: Map<String, String>,
        timeoutMs: Long,
    ): AiHttpResponse {
        throw UnsupportedOperationException("getJson is not implemented by this AiHttpTransport")
    }

    /**
     * 可选流式 POST（SSE / 普通 JSON 兼容）。未覆盖该方法的桩实现默认回退到 [postJson]。
     */
    suspend fun postJsonStream(
        url: String,
        headers: Map<String, String>,
        body: String,
        readTimeoutMs: Long,
        callTimeoutMs: Long,
        onSseLine: suspend (String) -> Unit,
    ): AiHttpStreamResult {
        val resp = postJson(url, headers, body, readTimeoutMs)
        return AiHttpStreamResult(
            code = resp.code,
            isEventStream = false,
            body = resp.body,
        )
    }
}

data class AiHttpResponse(
    val code: Int,
    val body: String,
) {
    val isSuccessful: Boolean get() = code in 200..299
}

data class AiHttpStreamResult(
    val code: Int,
    val isEventStream: Boolean,
    val body: String = "",
) {
    val isSuccessful: Boolean get() = code in 200..299
}

/** 流式输出实时进度快照。 */
data class AiStreamProgress(
    val contentChars: Int,
    val reasoningChars: Int = 0,
    val elapsedMs: Long = 0L,
) {
    val totalChars: Int get() = contentChars + reasoningChars
}

/**
 * 单次或累计 AI Token 消耗统计。
 *
 * 优先解析 OpenAI / Gemini / DeepSeek 接口返回的真实 `usage` 字段；
 * 若中转接口未返回 `usage`，则按字符数给出保守估算并标记 [estimated] = true。
 */
data class AiTokenUsage(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    val reasoningTokens: Int = 0,
    val estimated: Boolean = false,
) {
    val hasData: Boolean
        get() = totalTokens > 0 || promptTokens > 0 || completionTokens > 0

    operator fun plus(other: AiTokenUsage?): AiTokenUsage {
        if (other == null || !other.hasData) return this
        if (!this.hasData) return other
        val p = promptTokens + other.promptTokens
        val c = completionTokens + other.completionTokens
        val t = (totalTokens + other.totalTokens).coerceAtLeast(p + c)
        return AiTokenUsage(
            promptTokens = p,
            completionTokens = c,
            totalTokens = t,
            reasoningTokens = reasoningTokens + other.reasoningTokens,
            estimated = estimated || other.estimated,
        )
    }

    fun formatCompact(): String {
        if (!hasData) return ""
        val prefix = if (estimated) "约 " else ""
        val total = totalTokens.coerceAtLeast(promptTokens + completionTokens)
        return "${prefix}${formatTokenCount(total)} tokens"
    }

    fun formatDetailed(): String {
        if (!hasData) return ""
        val prefix = if (estimated) "约 " else ""
        val total = totalTokens.coerceAtLeast(promptTokens + completionTokens)
        return buildString {
            append(prefix)
            append("输入 ")
            append(formatTokenCount(promptTokens))
            append(" · 输出 ")
            append(formatTokenCount(completionTokens))
            if (reasoningTokens > 0) {
                append("（含思考 ")
                append(formatTokenCount(reasoningTokens))
                append("）")
            }
            append(" · 共 ")
            append(formatTokenCount(total))
            append(" tokens")
        }
    }

    companion object {
        fun formatTokenCount(count: Int): String = when {
            count >= 100_000 -> "${(count + 500) / 1_000}k"
            count >= 1_000 -> {
                val tenths = (count + 50) / 100
                "${tenths / 10}.${tenths % 10}k"
            }
            else -> count.toString()
        }

        /** 按字符粗略估算 Token（中文/全角约 1 字符≈1 token，ASCII 约 3.5 字符≈1 token）。 */
        fun estimateTokensFromText(text: String): Int {
            if (text.isEmpty()) return 0
            var cjk = 0
            var other = 0
            for (ch in text) {
                if (ch.code > 0x7F) cjk++ else other++
            }
            return (cjk + (other + 3) / 4).coerceAtLeast(1)
        }

        fun estimateTokensFromCharCount(chars: Int): Int {
            if (chars <= 0) return 0
            return ((chars + 1) / 2).coerceAtLeast(1)
        }

        fun estimate(promptText: String, completionText: String, reasoningChars: Int = 0): AiTokenUsage {
            val p = estimateTokensFromText(promptText)
            val cBody = estimateTokensFromText(completionText)
            val r = estimateTokensFromCharCount(reasoningChars)
            val c = (cBody + r).coerceAtLeast(if (completionText.isNotEmpty() || reasoningChars > 0) 1 else 0)
            return AiTokenUsage(
                promptTokens = p,
                completionTokens = c,
                totalTokens = p + c,
                reasoningTokens = r,
                estimated = true,
            )
        }
    }
}

/** 结构化错误分类，便于界面清晰告知用户具体错因。 */
enum class AiErrorCategory {
    CONFIG_INVALID,
    DNS_FAILED,
    CONNECT_FAILED,
    TLS_FAILED,
    MODEL_TIMEOUT,
    SITE_FETCH_TIMEOUT,
    HTTP_ERROR,
    PARSE_ERROR,
    UNKNOWN,
}

/** 结构化排障诊断信息，绝不包含明文 API Key。 */
data class AiErrorDiagnostics(
    val category: AiErrorCategory,
    val stage: String,
    val summary: String,
    val detail: String = "",
    val model: String = "",
    val endpoint: String = "",
    val promptChars: Int = 0,
    val elapsedMs: Long = 0L,
    val streamedChars: Int = 0,
    val httpCode: Int? = null,
    val completedSteps: List<String> = emptyList(),
    val tokenUsage: AiTokenUsage? = null,
    val suggestion: String = "",
) {
    fun withCompletedSteps(steps: List<String>): AiErrorDiagnostics {
        if (steps.isEmpty() || completedSteps.isNotEmpty()) return this
        return copy(completedSteps = steps)
    }

    fun withStageIfBlank(fallbackStage: String): AiErrorDiagnostics {
        if (stage.isNotBlank() || fallbackStage.isBlank()) return this
        return copy(stage = fallbackStage)
    }

    fun withTokenUsage(usage: AiTokenUsage?): AiErrorDiagnostics {
        if (usage == null || !usage.hasData || tokenUsage?.hasData == true) return this
        return copy(tokenUsage = usage)
    }
}

@Serializable
data class AiChatMessage(
    val role: String,
    val content: String,
)

data class AiChatCompletionResult(
    val content: String,
    val model: String,
    val finishReason: String? = null,
    val latencyMs: Long = 0L,
    val tokenUsage: AiTokenUsage? = null,
)

data class AiConnectionTestResult(
    val success: Boolean,
    val latencyMs: Long,
    val model: String = "",
    val replyPreview: String = "",
    val errorMessage: String? = null,
)

data class AiModelListResult(
    val success: Boolean,
    val models: List<String> = emptyList(),
    val latencyMs: Long = 0L,
    val errorMessage: String? = null,
)

/**
 * AI 服务调用异常；[message] 已做凭据脱敏与可读格式化，可直接展示给用户。
 */
class AiServiceException(
    message: String,
    val httpCode: Int? = null,
    cause: Throwable? = null,
    val diagnostics: AiErrorDiagnostics? = null,
) : Exception(message, cause)

/**
 * 默认跨平台 HTTP 传输：委托 [OkHttpClientProviders] 并按请求放宽 read/call 超时。
 */
object KmpAiHttpTransport : AiHttpTransport {
    private fun buildClient(readTimeoutMs: Long, callTimeoutMs: Long = readTimeoutMs): KmpHttpClient {
        val effectiveRead = readTimeoutMs.coerceAtLeast(5_000L)
        val effectiveCall = callTimeoutMs.coerceAtLeast(effectiveRead)
        return OkHttpClientProviders.get().okHttpClient
            .newBuilder()
            .readTimeout(effectiveRead.milliseconds)
            .callTimeout(effectiveCall.milliseconds)
            .build()
    }

    override suspend fun postJson(
        url: String,
        headers: Map<String, String>,
        body: String,
        timeoutMs: Long,
    ): AiHttpResponse {
        val client = buildClient(timeoutMs)
        val response = client.newCallResponse(retry = 0) {
            url(url)
            headers.forEach { (name, value) ->
                // Content-Type 统一由 postJson(body) 的 RequestBody 携带，避免 OkHttp/Ktor 重复头
                if (!name.equals("Content-Type", ignoreCase = true)) {
                    header(name, value)
                }
            }
            postJson(body)
        }
        return try {
            val responseText = response.body.text("UTF-8")
            AiHttpResponse(code = response.code, body = responseText)
        } finally {
            response.close()
        }
    }

    override suspend fun postJsonStream(
        url: String,
        headers: Map<String, String>,
        body: String,
        readTimeoutMs: Long,
        callTimeoutMs: Long,
        onSseLine: suspend (String) -> Unit,
    ): AiHttpStreamResult {
        val client = buildClient(readTimeoutMs = readTimeoutMs, callTimeoutMs = callTimeoutMs)
        val response = client.newCallResponse(retry = 0) {
            url(url)
            headers.forEach { (name, value) ->
                if (!name.equals("Content-Type", ignoreCase = true)) {
                    header(name, value)
                }
            }
            postJson(body)
        }
        return try {
            val code = response.code
            val contentType = response.headers("Content-Type").joinToString(";").lowercase()
            if (code !in 200..299) {
                return AiHttpStreamResult(
                    code = code,
                    isEventStream = false,
                    body = response.body.text("UTF-8"),
                )
            }
            val looksSseHeader = "text/event-stream" in contentType
            if (!looksSseHeader && "application/json" in contentType) {
                return AiHttpStreamResult(
                    code = code,
                    isEventStream = false,
                    body = response.body.text("UTF-8"),
                )
            }
            // 逐块读取 byteStream，兼容真 SSE 流与未标 Content-Type 的流式/普通 JSON 响应
            val input = response.body.byteStream()
            val chunkBuf = ByteArray(4096)
            var lineBytes = ByteArray(1024)
            var lineLen = 0
            val fallbackBody = StringBuilder()
            var detectedSse = looksSseHeader
            var sawAnyByte = false

            suspend fun flushLine() {
                if (lineLen == 0) {
                    if (detectedSse) onSseLine("")
                    return
                }
                val rawLen = if (lineBytes[lineLen - 1] == '\r'.code.toByte()) lineLen - 1 else lineLen
                val line = lineBytes.decodeToString(0, rawLen)
                lineLen = 0
                if (!detectedSse) {
                    val trimmed = line.trimStart()
                    if (trimmed.startsWith("data:") || trimmed.startsWith("event:") || trimmed.startsWith(":")) {
                        detectedSse = true
                        if (fallbackBody.isNotEmpty()) {
                            fallbackBody.toString().lineSequence().forEach { prev -> onSseLine(prev) }
                            fallbackBody.clear()
                        }
                        onSseLine(line)
                    } else {
                        if (fallbackBody.isNotEmpty()) fallbackBody.append('\n')
                        fallbackBody.append(line)
                    }
                } else {
                    onSseLine(line)
                }
            }

            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(chunkBuf)
                if (read <= 0) break
                sawAnyByte = true
                for (i in 0 until read) {
                    val b = chunkBuf[i]
                    if (b == '\n'.code.toByte()) {
                        flushLine()
                    } else {
                        if (lineLen == lineBytes.size) {
                            lineBytes = lineBytes.copyOf(lineBytes.size * 2)
                        }
                        lineBytes[lineLen++] = b
                    }
                }
            }
            if (lineLen > 0) flushLine()
            AiHttpStreamResult(
                code = code,
                isEventStream = detectedSse && sawAnyByte,
                body = if (detectedSse) "" else fallbackBody.toString(),
            )
        } finally {
            response.close()
        }
    }

    override suspend fun getJson(
        url: String,
        headers: Map<String, String>,
        timeoutMs: Long,
    ): AiHttpResponse {
        val client = buildClient(timeoutMs)
        val response = client.newCallResponse(retry = 0) {
            url(url)
            var hasAccept = false
            headers.forEach { (name, value) ->
                if (name.equals("Accept", ignoreCase = true)) {
                    hasAccept = true
                }
                header(name, value)
            }
            if (!hasAccept) {
                header("Accept", "application/json")
            }
            get()
        }
        return try {
            val responseText = response.body.text("UTF-8")
            AiHttpResponse(code = response.code, body = responseText)
        } finally {
            response.close()
        }
    }
}

/**
 * OpenAI 兼容 `/chat/completions` 客户端。
 *
 * 兼容 Google Gemini OpenAI 兼容接口 (`https://generativelanguage.googleapis.com/v1beta/openai`)、
 * OpenAI、DeepSeek、OpenRouter、Ollama 及各类自建转发端点。
 * 严禁在任何日志或异常信息中输出明文 API Key。
 */
class OpenAiCompatClient(
    private val transport: AiHttpTransport = KmpAiHttpTransport,
) {

    /**
     * 发送一次 `/chat/completions` 请求并返回助手回复文本。
     *
     * @throws CancellationException 协程取消原样上抛
     * @throws AiServiceException 配置无效、网络异常、HTTP 非 2xx 或响应结构不可解析时抛出（已脱敏）
     */
    suspend fun chatCompletions(
        config: AiApiConfig,
        messages: List<AiChatMessage>,
        temperature: Double? = null,
        maxTokens: Int? = null,
        timeoutMs: Long = DEFAULT_COMPLETION_TIMEOUT_MS,
        stream: Boolean = true,
        stageLabel: String = "AI 模型推理",
        onStreamProgress: ((AiStreamProgress) -> Unit)? = null,
    ): AiChatCompletionResult {
        val clean = config.normalized()
        validateConfig(clean)
        val endpoint = try {
            normalizeChatCompletionsUrl(clean.baseUrl)
        } catch (e: IllegalArgumentException) {
            val msg = e.message ?: "Base URL 格式无效"
            throw AiServiceException(
                message = msg,
                diagnostics = AiErrorDiagnostics(
                    category = AiErrorCategory.CONFIG_INVALID,
                    stage = stageLabel,
                    summary = msg,
                    model = clean.model,
                    endpoint = sanitizeEndpointForDisplay(clean.baseUrl, clean.apiKey),
                    suggestion = "请检查 AI 接口配置中的 Base URL 是否为合法的 http/https 地址。",
                ),
            )
        }

        val promptChars = messages.sumOf { it.content.length }
        val promptJoined = messages.joinToString("\n") { it.content }
        val displayEndpoint = sanitizeEndpointForDisplay(endpoint, clean.apiKey)

        if (!stream) {
            return executeNonStreamingCompletion(
                clean = clean,
                endpoint = endpoint,
                displayEndpoint = displayEndpoint,
                messages = messages,
                promptChars = promptChars,
                promptJoined = promptJoined,
                temperature = temperature,
                maxTokens = maxTokens,
                timeoutMs = timeoutMs,
                stageLabel = stageLabel,
            )
        }

        return executeStreamingCompletion(
            clean = clean,
            endpoint = endpoint,
            displayEndpoint = displayEndpoint,
            messages = messages,
            promptChars = promptChars,
            promptJoined = promptJoined,
            temperature = temperature,
            maxTokens = maxTokens,
            timeoutMs = timeoutMs,
            stageLabel = stageLabel,
            includeUsage = true,
            onStreamProgress = onStreamProgress,
        )
    }

    private suspend fun executeStreamingCompletion(
        clean: AiApiConfig,
        endpoint: String,
        displayEndpoint: String,
        messages: List<AiChatMessage>,
        promptChars: Int,
        promptJoined: String,
        temperature: Double?,
        maxTokens: Int?,
        timeoutMs: Long,
        stageLabel: String,
        includeUsage: Boolean,
        onStreamProgress: ((AiStreamProgress) -> Unit)?,
    ): AiChatCompletionResult {
        val streamPayload = buildRequestPayload(
            model = clean.model,
            messages = messages,
            temperature = temperature,
            maxTokens = maxTokens,
            stream = true,
            includeUsage = includeUsage,
        )
        val headers = mapOf(
            "Authorization" to "Bearer ${clean.apiKey}",
            "Content-Type" to "application/json",
            "Accept" to "text/event-stream, application/json",
        )

        val mark = TimeSource.Monotonic.markNow()
        val accumulator = SseCompletionAccumulator(requestedModel = clean.model)
        var lastReportedChars = 0

        val streamResult = try {
            transport.postJsonStream(
                url = endpoint,
                headers = headers,
                body = streamPayload,
                readTimeoutMs = timeoutMs,
                callTimeoutMs = maxOf(timeoutMs, DEFAULT_STREAM_CALL_TIMEOUT_MS),
            ) { line ->
                accumulator.consumeLine(line)
                val totalChars = accumulator.contentLength + accumulator.reasoningLength
                if (onStreamProgress != null && (totalChars - lastReportedChars >= 32 || (lastReportedChars == 0 && totalChars > 0))) {
                    lastReportedChars = totalChars
                    onStreamProgress(
                        AiStreamProgress(
                            contentChars = accumulator.contentLength,
                            reasoningChars = accumulator.reasoningLength,
                            elapsedMs = mark.elapsedNow().inWholeMilliseconds,
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val elapsedMs = mark.elapsedNow().inWholeMilliseconds
            val streamedChars = accumulator.contentLength + accumulator.reasoningLength
            val diag = buildTransportDiagnostics(
                e = e,
                apiKey = clean.apiKey,
                stageLabel = stageLabel,
                model = clean.model,
                endpoint = displayEndpoint,
                promptChars = promptChars,
                elapsedMs = elapsedMs,
                streamedChars = streamedChars,
                timeoutMs = timeoutMs,
            )
            throw AiServiceException(
                message = diag.summary,
                cause = e,
                diagnostics = diag,
            )
        }
        val latencyMs = mark.elapsedNow().inWholeMilliseconds

        if (!streamResult.isSuccessful) {
            val detail = extractApiErrorMessage(streamResult.body)
            if ((streamResult.code == 400 || streamResult.code == 422) && detail != null) {
                if (includeUsage && detail.contains("stream_options", ignoreCase = true)) {
                    return executeStreamingCompletion(
                        clean = clean,
                        endpoint = endpoint,
                        displayEndpoint = displayEndpoint,
                        messages = messages,
                        promptChars = promptChars,
                        promptJoined = promptJoined,
                        temperature = temperature,
                        maxTokens = maxTokens,
                        timeoutMs = timeoutMs,
                        stageLabel = stageLabel,
                        includeUsage = false,
                        onStreamProgress = onStreamProgress,
                    )
                }
                if (detail.contains("stream", ignoreCase = true)) {
                    return executeNonStreamingCompletion(
                        clean = clean,
                        endpoint = endpoint,
                        displayEndpoint = displayEndpoint,
                        messages = messages,
                        promptChars = promptChars,
                        promptJoined = promptJoined,
                        temperature = temperature,
                        maxTokens = maxTokens,
                        timeoutMs = timeoutMs,
                        stageLabel = stageLabel,
                    )
                }
            }
            val rawMessage = formatHttpError(streamResult.code, detail)
            val safeMessage = sanitizeErrorMessage(rawMessage, clean.apiKey)
            throw AiServiceException(
                message = safeMessage,
                httpCode = streamResult.code,
                diagnostics = AiErrorDiagnostics(
                    category = AiErrorCategory.HTTP_ERROR,
                    stage = stageLabel,
                    summary = safeMessage,
                    detail = sanitizeErrorMessage(detail.orEmpty(), clean.apiKey),
                    model = clean.model,
                    endpoint = displayEndpoint,
                    promptChars = promptChars,
                    elapsedMs = latencyMs,
                    streamedChars = accumulator.contentLength + accumulator.reasoningLength,
                    httpCode = streamResult.code,
                    suggestion = suggestForHttpError(streamResult.code),
                ),
            )
        }

        if (streamResult.isEventStream) {
            accumulator.streamError?.let { err ->
                val safeErr = sanitizeErrorMessage(err, clean.apiKey)
                throw AiServiceException(
                    message = safeErr,
                    diagnostics = AiErrorDiagnostics(
                        category = AiErrorCategory.HTTP_ERROR,
                        stage = stageLabel,
                        summary = safeErr,
                        model = clean.model,
                        endpoint = displayEndpoint,
                        promptChars = promptChars,
                        elapsedMs = latencyMs,
                        streamedChars = accumulator.contentLength + accumulator.reasoningLength,
                        suggestion = "模型流式响应中途返回错误，可更换模型或稍后重试。",
                    ),
                )
            }
            val finalContent = accumulator.buildContent()
            if (finalContent.isBlank()) {
                val msg = "AI 流式接口返回了空内容"
                throw AiServiceException(
                    message = msg,
                    diagnostics = AiErrorDiagnostics(
                        category = AiErrorCategory.PARSE_ERROR,
                        stage = stageLabel,
                        summary = msg,
                        model = clean.model,
                        endpoint = displayEndpoint,
                        promptChars = promptChars,
                        elapsedMs = latencyMs,
                        streamedChars = accumulator.reasoningLength,
                        suggestion = "若该接口不兼容 SSE，可尝试切换模型或检查代理设置。",
                    ),
                )
            }
            if (onStreamProgress != null) {
                onStreamProgress(
                    AiStreamProgress(
                        contentChars = accumulator.contentLength,
                        reasoningChars = accumulator.reasoningLength,
                        elapsedMs = latencyMs,
                    )
                )
            }
            val usage = accumulator.usage?.takeIf { it.hasData }
                ?: AiTokenUsage.estimate(promptJoined, finalContent, accumulator.reasoningLength)
            return AiChatCompletionResult(
                content = finalContent,
                model = accumulator.actualModel,
                finishReason = accumulator.finishReason,
                latencyMs = latencyMs,
                tokenUsage = usage,
            )
        }

        return parseCompletionResponseWithDiagnostics(
            responseBody = streamResult.body,
            requestedModel = clean.model,
            apiKey = clean.apiKey,
            latencyMs = latencyMs,
            stageLabel = stageLabel,
            endpoint = displayEndpoint,
            promptChars = promptChars,
            promptJoined = promptJoined,
        )
    }

    private suspend fun executeNonStreamingCompletion(
        clean: AiApiConfig,
        endpoint: String,
        displayEndpoint: String,
        messages: List<AiChatMessage>,
        promptChars: Int,
        promptJoined: String,
        temperature: Double?,
        maxTokens: Int?,
        timeoutMs: Long,
        stageLabel: String,
    ): AiChatCompletionResult {
        val requestPayload = buildRequestPayload(
            model = clean.model,
            messages = messages,
            temperature = temperature,
            maxTokens = maxTokens,
            stream = false,
        )
        val headers = mapOf(
            "Authorization" to "Bearer ${clean.apiKey}",
            "Content-Type" to "application/json",
            "Accept" to "application/json",
        )

        val mark = TimeSource.Monotonic.markNow()
        val httpResponse = try {
            transport.postJson(
                url = endpoint,
                headers = headers,
                body = requestPayload,
                timeoutMs = timeoutMs,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val elapsedMs = mark.elapsedNow().inWholeMilliseconds
            val diag = buildTransportDiagnostics(
                e = e,
                apiKey = clean.apiKey,
                stageLabel = stageLabel,
                model = clean.model,
                endpoint = displayEndpoint,
                promptChars = promptChars,
                elapsedMs = elapsedMs,
                streamedChars = 0,
                timeoutMs = timeoutMs,
            )
            throw AiServiceException(
                message = diag.summary,
                cause = e,
                diagnostics = diag,
            )
        }
        val latencyMs = mark.elapsedNow().inWholeMilliseconds

        if (!httpResponse.isSuccessful) {
            val detail = extractApiErrorMessage(httpResponse.body)
            val rawMessage = formatHttpError(httpResponse.code, detail)
            val safeMessage = sanitizeErrorMessage(rawMessage, clean.apiKey)
            throw AiServiceException(
                message = safeMessage,
                httpCode = httpResponse.code,
                diagnostics = AiErrorDiagnostics(
                    category = AiErrorCategory.HTTP_ERROR,
                    stage = stageLabel,
                    summary = safeMessage,
                    detail = sanitizeErrorMessage(detail.orEmpty(), clean.apiKey),
                    model = clean.model,
                    endpoint = displayEndpoint,
                    promptChars = promptChars,
                    elapsedMs = latencyMs,
                    httpCode = httpResponse.code,
                    suggestion = suggestForHttpError(httpResponse.code),
                ),
            )
        }

        return parseCompletionResponseWithDiagnostics(
            responseBody = httpResponse.body,
            requestedModel = clean.model,
            apiKey = clean.apiKey,
            latencyMs = latencyMs,
            stageLabel = stageLabel,
            endpoint = displayEndpoint,
            promptChars = promptChars,
            promptJoined = promptJoined,
        )
    }

    private fun parseCompletionResponseWithDiagnostics(
        responseBody: String,
        requestedModel: String,
        apiKey: String,
        latencyMs: Long,
        stageLabel: String,
        endpoint: String,
        promptChars: Int,
        promptJoined: String,
    ): AiChatCompletionResult {
        return try {
            parseCompletionResponse(
                responseBody = responseBody,
                requestedModel = requestedModel,
                apiKey = apiKey,
                latencyMs = latencyMs,
                promptJoined = promptJoined,
            )
        } catch (e: AiServiceException) {
            if (e.diagnostics != null) throw e
            throw AiServiceException(
                message = e.message ?: "AI 响应解析失败",
                httpCode = e.httpCode,
                cause = e.cause,
                diagnostics = AiErrorDiagnostics(
                    category = AiErrorCategory.PARSE_ERROR,
                    stage = stageLabel,
                    summary = e.message ?: "AI 响应解析失败",
                    model = requestedModel,
                    endpoint = endpoint,
                    promptChars = promptChars,
                    elapsedMs = latencyMs,
                    suggestion = "检查 Base URL 是否指向标准 OpenAI 兼容接口，或切换模型重试。",
                ),
            )
        }
    }

    /**
     * 测试当前配置是否可用，返回耗时、模型回复摘要或脱敏错误消息。
     */
    suspend fun testConnection(
        config: AiApiConfig,
        timeoutMs: Long = DEFAULT_TEST_TIMEOUT_MS,
    ): AiConnectionTestResult {
        val trimmedKey = config.apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return AiConnectionTestResult(
                success = false,
                latencyMs = 0L,
                errorMessage = "请先填写 API Key",
            )
        }
        val trimmedBaseUrl = config.baseUrl.trim()
        if (trimmedBaseUrl.isEmpty()) {
            return AiConnectionTestResult(
                success = false,
                latencyMs = 0L,
                errorMessage = "请先填写 Base URL",
            )
        }
        val trimmedModel = config.model.trim()
        if (trimmedModel.isEmpty()) {
            return AiConnectionTestResult(
                success = false,
                latencyMs = 0L,
                errorMessage = "请先填写模型名称",
            )
        }
        val testConfig = AiApiConfig(
            baseUrl = trimmedBaseUrl,
            apiKey = trimmedKey,
            model = trimmedModel,
        )
        val mark = TimeSource.Monotonic.markNow()
        return try {
            // 不设过小 max_tokens，避免 Gemini 2.5 等思考模型把额度耗尽在内部推理阶段
            val result = chatCompletions(
                config = testConfig,
                messages = listOf(
                    AiChatMessage(role = "user", content = "Reply with OK."),
                ),
                temperature = null,
                maxTokens = null,
                timeoutMs = timeoutMs,
                stream = false,
                stageLabel = "连接测试",
            )
            val preview = result.content
                .replace(WHITESPACE_REGEX, " ")
                .trim()
                .take(80)
                .ifEmpty { "OK" }
            AiConnectionTestResult(
                success = true,
                latencyMs = result.latencyMs,
                model = result.model.ifBlank { trimmedModel },
                replyPreview = preview,
                errorMessage = null,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val elapsed = mark.elapsedNow().inWholeMilliseconds
            val msg = sanitizeErrorMessage(
                e.message?.takeIf { it.isNotBlank() } ?: "连接失败",
                trimmedKey,
            )
            AiConnectionTestResult(
                success = false,
                latencyMs = elapsed,
                model = trimmedModel,
                errorMessage = msg,
            )
        }
    }

    /**
     * 从 OpenAI 兼容 `/models` 接口拉取可用模型列表。
     *
     * 不要求 [AiApiConfig.model] 非空；兼容标准 `{"data":[{"id":"..."}]}`
     * 与 `{"models":[{"name":"..."}]}` 结构，并自动剥离 Gemini 常见的 `"models/"` 前缀。
     * 协程取消 [CancellationException] 原样上抛，其余错误均脱敏返回。
     */
    suspend fun fetchModels(
        config: AiApiConfig,
        timeoutMs: Long = DEFAULT_TEST_TIMEOUT_MS,
    ): AiModelListResult {
        val trimmedKey = config.apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return AiModelListResult(
                success = false,
                errorMessage = "请先填写 API Key",
            )
        }
        val trimmedBaseUrl = config.baseUrl.trim()
        if (trimmedBaseUrl.isEmpty()) {
            return AiModelListResult(
                success = false,
                errorMessage = "请先填写 Base URL",
            )
        }
        val endpoint = try {
            normalizeModelsUrl(trimmedBaseUrl)
        } catch (e: IllegalArgumentException) {
            return AiModelListResult(
                success = false,
                errorMessage = sanitizeErrorMessage(e.message ?: "Base URL 格式无效", trimmedKey),
            )
        }

        val headers = mapOf(
            "Authorization" to "Bearer $trimmedKey",
            "Accept" to "application/json",
        )

        val mark = TimeSource.Monotonic.markNow()
        val httpResponse = try {
            transport.getJson(
                url = endpoint,
                headers = headers,
                timeoutMs = timeoutMs,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val elapsed = mark.elapsedNow().inWholeMilliseconds
            return AiModelListResult(
                success = false,
                latencyMs = elapsed,
                errorMessage = formatTransportFailure(e, trimmedKey),
            )
        }
        val latencyMs = mark.elapsedNow().inWholeMilliseconds

        if (!httpResponse.isSuccessful) {
            val detail = extractApiErrorMessage(httpResponse.body)
            val rawMessage = formatHttpError(httpResponse.code, detail)
            return AiModelListResult(
                success = false,
                latencyMs = latencyMs,
                errorMessage = sanitizeErrorMessage(rawMessage, trimmedKey),
            )
        }

        return parseModelsResponse(
            responseBody = httpResponse.body,
            apiKey = trimmedKey,
            latencyMs = latencyMs,
        )
    }

    private fun validateConfig(config: AiApiConfig) {
        if (config.apiKey.isBlank()) {
            throw AiServiceException("尚未配置 AI API Key，请先在设置中填写")
        }
        if (config.baseUrl.isBlank()) {
            throw AiServiceException("尚未配置 AI Base URL")
        }
        if (config.model.isBlank()) {
            throw AiServiceException("尚未配置 AI 模型名称")
        }
    }

    private fun buildRequestPayload(
        model: String,
        messages: List<AiChatMessage>,
        temperature: Double?,
        maxTokens: Int?,
        stream: Boolean = false,
        includeUsage: Boolean = false,
    ): String {
        val jsonObject = buildJsonObject {
            put("model", model)
            put("messages", buildJsonArray {
                messages.forEach { msg ->
                    add(buildJsonObject {
                        put("role", msg.role)
                        put("content", msg.content)
                    })
                }
            })
            if (stream) {
                put("stream", true)
                if (includeUsage) {
                    put("stream_options", buildJsonObject {
                        put("include_usage", true)
                    })
                }
            }
            if (temperature != null && supportsTemperature(model)) {
                put("temperature", temperature)
            }
            if (maxTokens != null && maxTokens > 0) {
                put("max_tokens", maxTokens)
            }
        }
        return KS_JSON.encodeToString(JsonObject.serializer(), jsonObject)
    }

    private fun parseCompletionResponse(
        responseBody: String,
        requestedModel: String,
        apiKey: String,
        latencyMs: Long,
        promptJoined: String = "",
    ): AiChatCompletionResult {
        if (responseBody.isBlank()) {
            throw AiServiceException("AI 接口返回了空响应")
        }
        val root = try {
            parseToJsonElementLenient(responseBody) as? JsonObject
        } catch (e: Throwable) {
            throw AiServiceException(
                sanitizeErrorMessage("AI 响应不是有效 JSON: ${e.message ?: "解析失败"}", apiKey),
                cause = e,
            )
        } ?: throw AiServiceException("AI 响应格式无效（期望 JSON 对象）")

        // 某些代理服务 HTTP 200 但 body 里带 error 字段
        if (root["error"] != null && root["choices"] == null) {
            val detail = extractErrorFromElement(root["error"]) ?: "服务返回错误"
            throw AiServiceException(sanitizeErrorMessage(detail, apiKey))
        }

        val choices = root["choices"] as? JsonArray
            ?: throw AiServiceException("AI 响应缺少 choices 字段")
        if (choices.isEmpty()) {
            throw AiServiceException("AI 未返回任何候选结果 (choices 为空)")
        }

        val firstChoice = choices[0] as? JsonObject
            ?: throw AiServiceException("AI 响应 choices[0] 格式无效")
        val finishReason = (firstChoice["finish_reason"] as? JsonPrimitive)?.contentOrNull
        val messageObj = firstChoice["message"] as? JsonObject
            ?: firstChoice["delta"] as? JsonObject
        val content = extractContentText(messageObj?.get("content"))
            ?: (firstChoice["text"] as? JsonPrimitive)?.contentOrNull
            ?: ""
        val actualModel = (root["model"] as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?: requestedModel
        val parsedUsage = parseUsageObject(root["usage"] as? JsonObject)
            ?: if (promptJoined.isNotEmpty() || content.isNotEmpty()) {
                AiTokenUsage.estimate(promptJoined, content)
            } else {
                null
            }

        return AiChatCompletionResult(
            content = content,
            model = actualModel,
            finishReason = finishReason,
            latencyMs = latencyMs,
            tokenUsage = parsedUsage,
        )
    }

    private fun parseModelsResponse(
        responseBody: String,
        apiKey: String,
        latencyMs: Long,
    ): AiModelListResult {
        if (responseBody.isBlank()) {
            return AiModelListResult(
                success = false,
                latencyMs = latencyMs,
                errorMessage = "AI 接口返回了空响应",
            )
        }
        val parsed = try {
            parseToJsonElementLenient(responseBody)
        } catch (e: Throwable) {
            return AiModelListResult(
                success = false,
                latencyMs = latencyMs,
                errorMessage = sanitizeErrorMessage(
                    "AI 响应不是有效 JSON: ${e.message ?: "解析失败"}",
                    apiKey,
                ),
            )
        }

        val rawList: JsonArray = when (parsed) {
            is JsonObject -> {
                if (parsed["error"] != null && parsed["data"] == null && parsed["models"] == null) {
                    val detail = extractErrorFromElement(parsed["error"]) ?: "服务返回错误"
                    return AiModelListResult(
                        success = false,
                        latencyMs = latencyMs,
                        errorMessage = sanitizeErrorMessage(detail, apiKey),
                    )
                }
                (parsed["data"] as? JsonArray)
                    ?: (parsed["models"] as? JsonArray)
                    ?: return AiModelListResult(
                        success = false,
                        latencyMs = latencyMs,
                        errorMessage = "AI 响应缺少模型列表字段 (data/models)",
                    )
            }
            is JsonArray -> {
                val firstObj = parsed.firstOrNull() as? JsonObject
                if (firstObj != null && firstObj["error"] != null && firstObj["id"] == null && firstObj["name"] == null) {
                    val detail = extractErrorFromElement(parsed) ?: "服务返回错误"
                    return AiModelListResult(
                        success = false,
                        latencyMs = latencyMs,
                        errorMessage = sanitizeErrorMessage(detail, apiKey),
                    )
                }
                parsed
            }
            else -> {
                return AiModelListResult(
                    success = false,
                    latencyMs = latencyMs,
                    errorMessage = "AI 响应格式无效（期望 JSON 对象）",
                )
            }
        }

        val seen = LinkedHashSet<String>()
        for (item in rawList) {
            val rawId = when (item) {
                is JsonObject -> {
                    (item["id"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: (item["name"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                }
                is JsonPrimitive -> item.takeIf { it.isString }?.contentOrNull
                else -> null
            } ?: continue
            val normalized = normalizeModelId(rawId)
            if (normalized.isNotEmpty()) {
                seen.add(normalized)
            }
        }

        if (seen.isEmpty()) {
            return AiModelListResult(
                success = false,
                latencyMs = latencyMs,
                errorMessage = "服务端未返回任何可用模型",
            )
        }

        return AiModelListResult(
            success = true,
            models = seen.toList(),
            latencyMs = latencyMs,
            errorMessage = null,
        )
    }

    companion object {
        const val DEFAULT_COMPLETION_TIMEOUT_MS: Long = 180_000L
        const val DEFAULT_STREAM_CALL_TIMEOUT_MS: Long = 300_000L
        const val DEFAULT_TEST_TIMEOUT_MS: Long = 25_000L

        internal class SseCompletionAccumulator(
            requestedModel: String,
        ) {
            private val contentBuilder = StringBuilder()
            private val reasoningBuilder = StringBuilder()
            var actualModel: String = requestedModel
                private set
            var finishReason: String? = null
                private set
            var streamError: String? = null
                private set
            var usage: AiTokenUsage? = null
                private set
            val contentLength: Int get() = contentBuilder.length
            val reasoningLength: Int get() = reasoningBuilder.length

            fun consumeLine(rawLine: String) {
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty() || trimmed.startsWith(":")) return
                if (!trimmed.startsWith("data:")) return
                val payload = trimmed.removePrefix("data:").trim()
                if (payload.isEmpty() || payload == "[DONE]") return
                val root = runCatching { parseToJsonElementLenient(payload) as? JsonObject }.getOrNull() ?: return
                if (root["error"] != null && root["choices"] == null) {
                    streamError = extractErrorFromElement(root["error"]) ?: "流式服务返回错误"
                    return
                }
                (root["model"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                    actualModel = it
                }
                // 注意：OpenAI / Gemini / DeepSeek 常在最后一个 choices 为空的 chunk 中返回 usage，需先于 choices 解析
                parseUsageObject(root["usage"] as? JsonObject)?.let { parsed ->
                    usage = parsed
                }
                val choices = root["choices"] as? JsonArray ?: return
                val first = choices.firstOrNull() as? JsonObject ?: return
                (first["finish_reason"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                    finishReason = it
                }
                val delta = first["delta"] as? JsonObject ?: first["message"] as? JsonObject
                extractContentText(delta?.get("content"))?.let { contentBuilder.append(it) }
                val reasoning = extractContentText(delta?.get("reasoning_content"))
                    ?: extractContentText(delta?.get("reasoning"))
                    ?: extractContentText(delta?.get("thought"))
                    ?: extractContentText(((delta?.get("extra_content") as? JsonObject)?.get("google") as? JsonObject)?.get("thought"))
                if (reasoning != null) reasoningBuilder.append(reasoning)
                if (delta == null) {
                    (first["text"] as? JsonPrimitive)?.contentOrNull?.let { contentBuilder.append(it) }
                }
            }

            fun buildContent(): String = contentBuilder.toString()
        }

        internal fun parseUsageObject(usageObj: JsonObject?): AiTokenUsage? {
            if (usageObj == null) return null
            fun intField(obj: JsonObject?, vararg keys: String): Int {
                if (obj == null) return 0
                for (k in keys) {
                    val v = (obj[k] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                    if (v != null && v >= 0) return v
                }
                return 0
            }
            val prompt = intField(usageObj, "prompt_tokens", "input_tokens")
            val completion = intField(usageObj, "completion_tokens", "output_tokens")
            val total = intField(usageObj, "total_tokens").coerceAtLeast(prompt + completion)
            val detailsObj = (usageObj["completion_tokens_details"] as? JsonObject)
                ?: (usageObj["output_tokens_details"] as? JsonObject)
            val reasoning = intField(detailsObj, "reasoning_tokens", "thoughts_token_count")
                .takeIf { it > 0 }
                ?: intField(usageObj, "reasoning_tokens", "thoughts_token_count")
            val parsed = AiTokenUsage(
                promptTokens = prompt,
                completionTokens = completion,
                totalTokens = total,
                reasoningTokens = reasoning,
                estimated = false,
            )
            return parsed.takeIf { it.hasData }
        }

        internal fun sanitizeEndpointForDisplay(rawUrl: String, apiKey: String): String {
            return sanitizeErrorMessage(rawUrl.substringBefore('?').substringBefore('#'), apiKey)
        }

        private fun suggestForHttpError(code: Int): String = when (code) {
            401 -> "请检查 AI 接口配置里的 API Key 是否正确、是否有多余空格。"
            403 -> "当前 Key 无权访问该模型或地区受限，请更换模型或检查代理节点。"
            404 -> "请核对 Base URL 路径和模型名称是否正确（可使用「拉取模型」选择）。"
            429 -> "触发频率限制或额度不足，请稍后重试或切换其他模型。"
            in 500..599 -> "AI 服务端临时异常，建议稍后重试或临时切换备用模型。"
            else -> "请核对接口地址、模型名称及网络代理后重试。"
        }

        private fun buildTransportDiagnostics(
            e: Throwable,
            apiKey: String,
            stageLabel: String,
            model: String,
            endpoint: String,
            promptChars: Int,
            elapsedMs: Long,
            streamedChars: Int,
            timeoutMs: Long,
        ): AiErrorDiagnostics {
            val raw = e.message?.takeIf { it.isNotBlank() } ?: e::class.simpleName ?: "网络请求失败"
            val lower = raw.lowercase()
            val sec = ((elapsedMs + 500L) / 1000L).coerceAtLeast(1L)
            val category = when {
                "unable to resolve host" in lower || "unknownhost" in lower -> AiErrorCategory.DNS_FAILED
                "connect" in lower && ("refused" in lower || "reset" in lower || "failed" in lower) -> AiErrorCategory.CONNECT_FAILED
                "ssl" in lower || "tls" in lower || "certificate" in lower -> AiErrorCategory.TLS_FAILED
                "timeout" in lower || "timed out" in lower -> {
                    if ("connect" in lower || (elapsedMs in 18_000L..23_000L && streamedChars == 0 && timeoutMs >= 30_000L)) {
                        AiErrorCategory.CONNECT_FAILED
                    } else {
                        AiErrorCategory.MODEL_TIMEOUT
                    }
                }
                else -> AiErrorCategory.UNKNOWN
            }
            val summary = when (category) {
                AiErrorCategory.DNS_FAILED -> "无法解析 AI 接口域名（$endpoint）"
                AiErrorCategory.CONNECT_FAILED -> "无法连接到 AI 接口（已等待 ${sec}s，可能连接超时或代理不通）"
                AiErrorCategory.TLS_FAILED -> "AI 接口 TLS/证书校验失败"
                AiErrorCategory.MODEL_TIMEOUT -> if (streamedChars > 0) {
                    "等待模型继续输出超时（已等 ${sec}s，已接收 $streamedChars 字，输入约 $promptChars 字）"
                } else {
                    "等待模型首字节响应超时（已等 ${sec}s，输入约 $promptChars 字）"
                }
                else -> sanitizeErrorMessage("网络请求失败: $raw", apiKey)
            }
            val suggestion = when (category) {
                AiErrorCategory.DNS_FAILED, AiErrorCategory.CONNECT_FAILED ->
                    "请检查网络与代理是否畅通，并在「AI 接口配置」里点一次「测试连接」。"
                AiErrorCategory.TLS_FAILED ->
                    "请检查系统时间、代理证书或更换官方 HTTPS 端点。"
                AiErrorCategory.MODEL_TIMEOUT ->
                    "思考模型处理大上下文耗时较长：建议切换更快的模型（如 gemini-3.8-flash），或在编辑页关闭「联网探测并自动验证」缩小输入。"
                else -> "可参考下方详情排查网络或接口状态后再重试。"
            }
            return AiErrorDiagnostics(
                category = category,
                stage = stageLabel,
                summary = sanitizeErrorMessage(summary, apiKey),
                detail = sanitizeErrorMessage("${e::class.simpleName ?: "Error"}: $raw", apiKey),
                model = model,
                endpoint = endpoint,
                promptChars = promptChars,
                elapsedMs = elapsedMs,
                streamedChars = streamedChars,
                suggestion = suggestion,
            )
        }

        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val BEARER_TOKEN_REGEX = Regex("""Bearer\s+[A-Za-z0-9._\-+/=]+""", RegexOption.IGNORE_CASE)
        private val GOOGLE_API_KEY_REGEX = Regex("""AIza[0-9A-Za-z_\-]{16,}""")
        private val SK_API_KEY_REGEX = Regex("""sk-[A-Za-z0-9_\-]{12,}""")
        private val QUERY_KEY_REGEX = Regex(
            """([?&](?:api[_-]?key|key|token)=)[^&\s"'<>]+""",
            RegexOption.IGNORE_CASE,
        )
        private val HTML_TAG_REGEX = Regex("""<[^>]+>""")

        private data class ParsedBaseUrl(
            val origin: String,
            val cleanPath: String,
            val queryPart: String,
        )

        private fun parseBaseUrl(rawBaseUrl: String): ParsedBaseUrl {
            val trimmed = rawBaseUrl.trim()
            require(trimmed.isNotEmpty()) { "Base URL 不能为空" }

            val schemeEnd = trimmed.indexOf("://")
            require(schemeEnd > 0) { "Base URL 必须以 http:// 或 https:// 开头" }
            val scheme = trimmed.substring(0, schemeEnd).lowercase()
            require(scheme == "http" || scheme == "https") {
                "Base URL 仅支持 http:// 或 https:// 协议"
            }

            // 剥离 fragment，保留 query（如 Azure api-version）
            val withoutFragment = trimmed.substringBefore('#')
            val queryIdx = withoutFragment.indexOf('?')
            val basePart = if (queryIdx >= 0) withoutFragment.substring(0, queryIdx) else withoutFragment
            val queryPart = if (queryIdx >= 0) withoutFragment.substring(queryIdx) else ""

            val afterScheme = basePart.substring(schemeEnd + 3)
            require(afterScheme.isNotBlank() && !afterScheme.startsWith("/")) {
                "Base URL 缺少主机名"
            }

            val firstSlash = afterScheme.indexOf('/')
            val authority = if (firstSlash < 0) afterScheme else afterScheme.substring(0, firstSlash)
            val origin = "$scheme://$authority"
            val rawPath = if (firstSlash < 0) "" else afterScheme.substring(firstSlash)
            val cleanPath = rawPath.trimEnd('/')
            return ParsedBaseUrl(origin = origin, cleanPath = cleanPath, queryPart = queryPart)
        }

        private fun normalizeModelId(raw: String): String {
            val trimmed = raw.trim()
            val stripped = if (trimmed.startsWith("models/", ignoreCase = true)) {
                trimmed.substring("models/".length)
            } else {
                trimmed
            }
            return stripped.trim()
        }

        /**
         * 规范化 OpenAI 兼容 Base URL 为完整 `/chat/completions` 地址。
         *
         * 规则：
         * - 校验 `http://` 或 `https://` 协议；
         * - 路径已以 `/chat/completions` 结尾（含保留查询串如 Azure `api-version`）则直接保留（去掉末尾多余 `/`）；
         * - 仅域名/端口无路径（如 `https://api.openai.com`）则补 `/v1/chat/completions`；
         * - 已有路径前缀（如 `/v1`、`/v1beta/openai`、`/api/v1`）则去尾斜杠后补 `/chat/completions`。
         */
        fun normalizeChatCompletionsUrl(rawBaseUrl: String): String {
            val (origin, cleanPath, queryPart) = parseBaseUrl(rawBaseUrl)
            return when {
                cleanPath.endsWith("/chat/completions") -> "$origin$cleanPath$queryPart"
                cleanPath.isEmpty() -> "$origin/v1/chat/completions$queryPart"
                else -> "$origin$cleanPath/chat/completions$queryPart"
            }
        }

        /**
         * 规范化 OpenAI 兼容 Base URL 为完整 `/models` 地址。
         *
         * 规则：
         * - 校验 `http://` 或 `https://` 协议；
         * - 路径已以 `/models` 结尾则直接保留（去掉末尾多余 `/`）；
         * - 路径以 `/chat/completions` 结尾则剥离 `/chat/completions` 后补 `/models`；
         * - 仅域名/端口无路径（如 `https://api.openai.com`）则补 `/v1/models`；
         * - 已有路径前缀（如 `/v1`、`/v1beta/openai`、`/api/v1`）则去尾斜杠后补 `/models`。
         */
        fun normalizeModelsUrl(rawBaseUrl: String): String {
            val (origin, cleanPath, queryPart) = parseBaseUrl(rawBaseUrl)
            return when {
                cleanPath.endsWith("/models") -> "$origin$cleanPath$queryPart"
                cleanPath.endsWith("/chat/completions") -> {
                    val prefix = cleanPath.removeSuffix("/chat/completions").trimEnd('/')
                    "$origin$prefix/models$queryPart"
                }
                cleanPath.isEmpty() -> "$origin/v1/models$queryPart"
                else -> "$origin$cleanPath/models$queryPart"
            }
        }

        /**
         * 清洗错误文本中的 API Key、Bearer Token 与过长 HTML 噪声，确保绝不泄漏用户凭据。
         */
        fun sanitizeErrorMessage(rawMessage: String, apiKey: String = ""): String {
            var text = rawMessage
            val cleanKey = apiKey.trim()
            if (cleanKey.length >= 4) {
                text = text.replace(cleanKey, "***")
            }
            text = BEARER_TOKEN_REGEX.replace(text, "Bearer ***")
            text = GOOGLE_API_KEY_REGEX.replace(text, "AIza***")
            text = SK_API_KEY_REGEX.replace(text, "sk-***")
            text = QUERY_KEY_REGEX.replace(text, "$1***")

            // 避免把 Cloudflare / Nginx 整页 HTML 错误响应直接塞进弹窗
            val trimmed = text.trim()
            if (trimmed.startsWith("<!DOCTYPE", ignoreCase = true) ||
                trimmed.startsWith("<html", ignoreCase = true)
            ) {
                val plain = HTML_TAG_REGEX.replace(trimmed, " ")
                    .replace(WHITESPACE_REGEX, " ")
                    .trim()
                text = plain.ifEmpty { "服务端返回了 HTML 错误页" }
            }

            text = text.replace(WHITESPACE_REGEX, " ").trim()
            return if (text.length > 320) text.take(317) + "..." else text
        }

        internal fun supportsTemperature(model: String): Boolean {
            val lower = model.trim().lowercase()
            return !(lower == "deepseek-reasoner" ||
                lower.startsWith("o1") ||
                lower.startsWith("o3") ||
                lower.startsWith("o4") ||
                lower.startsWith("gpt-5"))
        }

        internal fun extractApiErrorMessage(responseBody: String): String? {
            if (responseBody.isBlank()) return null
            val parsed = runCatching { parseToJsonElementLenient(responseBody) }.getOrNull()
            if (parsed != null) {
                extractErrorFromElement(parsed)?.let { return it }
            }
            return responseBody.trim().take(240).takeIf { it.isNotEmpty() }
        }

        private fun extractErrorFromElement(element: JsonElement?): String? {
            return when (element) {
                null -> null
                is JsonPrimitive -> element.contentOrNull?.takeIf { it.isNotBlank() }
                is JsonArray -> element.firstNotNullOfOrNull { extractErrorFromElement(it) }
                is JsonObject -> {
                    element["error"]?.let { err ->
                        extractErrorFromElement(err)?.let { return it }
                    }
                    val message = (element["message"] as? JsonPrimitive)?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                    val code = (element["code"] as? JsonPrimitive)?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                    val type = (element["type"] as? JsonPrimitive)?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                    when {
                        message != null && code != null && !message.contains(code) -> "[$code] $message"
                        message != null -> message
                        type != null && code != null -> "$type ($code)"
                        type != null -> type
                        else -> element["detail"]?.let { extractErrorFromElement(it) }
                    }
                }
            }
        }

        private fun extractContentText(contentElement: JsonElement?): String? {
            return when (contentElement) {
                null -> null
                is JsonPrimitive -> contentElement.contentOrNull
                is JsonArray -> {
                    val parts = contentElement.mapNotNull { item ->
                        when (item) {
                            is JsonPrimitive -> item.contentOrNull
                            is JsonObject -> (item["text"] as? JsonPrimitive)?.contentOrNull
                            else -> null
                        }
                    }
                    parts.joinToString("\n").takeIf { it.isNotEmpty() }
                }
                is JsonObject -> (contentElement["text"] as? JsonPrimitive)?.contentOrNull
            }
        }

        private fun formatHttpError(code: Int, detail: String?): String {
            val base = when (code) {
                400 -> "请求参数错误 (HTTP 400)"
                401 -> "API Key 无效或未授权 (HTTP 401)"
                403 -> "无权限访问该接口或模型 (HTTP 403)"
                404 -> "接口路径或模型不存在 (HTTP 404)"
                429 -> "请求过于频繁或配额不足 (HTTP 429)"
                in 500..599 -> "AI 服务端异常 (HTTP $code)"
                else -> "请求失败 (HTTP $code)"
            }
            return if (detail.isNullOrBlank()) base else "$base: $detail"
        }

        private fun formatTransportFailure(e: Throwable, apiKey: String): String {
            val raw = e.message?.takeIf { it.isNotBlank() } ?: e::class.simpleName ?: "网络请求失败"
            val lower = raw.lowercase()
            val prefix = when {
                "timeout" in lower || "timed out" in lower -> "请求超时"
                "unable to resolve host" in lower || "unknownhost" in lower -> "无法解析服务器域名"
                "connect" in lower && "refused" in lower -> "无法连接到服务器"
                "ssl" in lower || "tls" in lower || "certificate" in lower -> "TLS/证书校验失败"
                else -> "网络请求失败"
            }
            return sanitizeErrorMessage("$prefix: $raw", apiKey)
        }
    }
}
