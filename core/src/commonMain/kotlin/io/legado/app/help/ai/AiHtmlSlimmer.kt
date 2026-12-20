package io.legado.app.help.ai

import io.legado.app.utils.KS_JSON
import io.legado.app.utils.parseToJsonElementLenient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 书源调试抓取内容与日志的上下文瘦身器。
 *
 * 目标：在控制 Token 占用的前提下，尽可能保留与 Legado 规则编写相关的 DOM 结构（标签/class/id/href/src/meta）、
 * JSON 键结构与列表样本，以及调试报错日志。
 */
object AiHtmlSlimmer {

    private val SCRIPT_REGEX = Regex("""<script\b[^>]*>[\s\S]*?</script>""", RegexOption.IGNORE_CASE)
    private val STYLE_REGEX = Regex("""<style\b[^>]*>[\s\S]*?</style>""", RegexOption.IGNORE_CASE)
    private val SVG_REGEX = Regex("""<svg\b[^>]*>[\s\S]*?</svg>""", RegexOption.IGNORE_CASE)
    private val NOSCRIPT_REGEX = Regex("""<noscript\b[^>]*>[\s\S]*?</noscript>""", RegexOption.IGNORE_CASE)
    private val HTML_COMMENT_REGEX = Regex("""<!--[\s\S]*?-->""")
    private val BASE64_DATA_URI_REGEX = Regex(
        """data:[a-zA-Z0-9/+.\-]+;base64,[A-Za-z0-9+/=\s]{64,}""",
        RegexOption.IGNORE_CASE,
    )
    private val MULTI_HORIZONTAL_SPACE_REGEX = Regex("""[ \t\u00A0]+""")
    private val MULTI_NEWLINE_REGEX = Regex("""\n{2,}""")
    private val SPACE_AROUND_NEWLINE_REGEX = Regex("""[ \t]*\n[ \t]*""")

    const val DEFAULT_MAX_SOURCE_CHARS = 8_000
    const val DEFAULT_MAX_HOMEPAGE_CHARS = 9_000
    const val DEFAULT_MAX_TOTAL_SOURCES_CHARS = 22_000
    const val DEFAULT_MAX_LOGS_CHARS = 6_000

    /**
     * 瘦身站点首页响应，供“按网址自动生成书源”阶段 1 分析使用。
     *
     * 除常规 HTML 去噪外，在页面超长需截断时优先保活 `<title>`、`<meta>`、`<form>`（含搜索 `<input>`）
     * 与 `<nav>` 片段，避免关键搜索表单被截断在中段省略区，同时保留正文头部与尾部的书籍 `<a href>` 链接。
     */
    fun slimHomepageHtml(raw: String, maxChars: Int = DEFAULT_MAX_HOMEPAGE_CHARS): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val effectiveMax = maxChars.coerceAtLeast(400)

        if (looksLikeJson(trimmed)) {
            return slimCapturedSource(trimmed, effectiveMax)
        }
        if (!looksLikeHtml(trimmed)) {
            return truncateHeadAndTail(collapseWhitespace(trimmed), effectiveMax)
        }

        val slimmed = slimHtml(trimmed)
        if (slimmed.length <= effectiveMax) return slimmed

        val forms = extractTagBlocks(slimmed, tagName = "form", maxBlocks = 4, maxTotalChars = 2_400)
        val navs = extractTagBlocks(slimmed, tagName = "nav", maxBlocks = 2, maxTotalChars = 1_400)

        // 先按常规头尾截断估算可见区域，再补充被截掉的关键表单/导航块
        val prelimBody = truncateHeadAndTail(slimmed, effectiveMax, headRatio = 0.78)
        val missingSnippets = buildList {
            for (form in forms) {
                if (form !in prelimBody) add(form)
            }
            for (nav in navs) {
                if (nav !in prelimBody) add(nav)
            }
        }
        if (missingSnippets.isEmpty()) return prelimBody

        val highlighted = buildString {
            append("<!-- 关键表单与导航片段 -->\n")
            for (snippet in missingSnippets) {
                append(snippet)
                append('\n')
            }
        }.trim()
        val highlightedCap = (effectiveMax * 0.4).toInt().coerceAtLeast(300)
        val trimmedHighlight = if (highlighted.length > highlightedCap) {
            highlighted.take(highlightedCap)
        } else {
            highlighted
        }
        val remainingBudget = (effectiveMax - trimmedHighlight.length - 32).coerceAtLeast(240)
        val bodyPart = truncateHeadAndTail(slimmed, remainingBudget, headRatio = 0.78)
        return "$trimmedHighlight\n<!-- 首页主体片段 -->\n$bodyPart"
    }

    /**
     * 线性扫描提取指定配对标签块（无正则回溯，iOS/OHOS Native 安全）。
     */
    internal fun extractTagBlocks(
        html: String,
        tagName: String,
        maxBlocks: Int,
        maxTotalChars: Int,
    ): List<String> {
        if (html.isEmpty() || maxBlocks <= 0 || maxTotalChars <= 0) return emptyList()
        val openPrefix = "<$tagName"
        val closeTag = "</$tagName>"
        val blocks = mutableListOf<String>()
        var total = 0
        var pos = 0

        while (pos < html.length && blocks.size < maxBlocks && total < maxTotalChars) {
            val start = html.indexOf(openPrefix, startIndex = pos, ignoreCase = true)
            if (start < 0) break
            val nextIdx = start + openPrefix.length
            if (nextIdx < html.length) {
                val boundary = html[nextIdx]
                val validBoundary = boundary == '>' || boundary == '/' || boundary.isWhitespace()
                if (!validBoundary) {
                    pos = nextIdx
                    continue
                }
            }
            val endStart = html.indexOf(closeTag, startIndex = nextIdx, ignoreCase = true)
            if (endStart < 0) break
            val end = endStart + closeTag.length
            val rawBlock = html.substring(start, end).trim()
            if (rawBlock.isNotEmpty()) {
                val remaining = maxTotalChars - total
                val kept = if (rawBlock.length <= remaining) {
                    rawBlock
                } else if (remaining >= 80) {
                    rawBlock.take(remaining - 3) + "..."
                } else {
                    break
                }
                blocks.add(kept)
                total += kept.length
            }
            pos = end
        }
        return blocks
    }

    /**
     * 瘦身单段抓取响应（自动识别 JSON / HTML / 纯文本）。
     */
    fun slimCapturedSource(raw: String, maxChars: Int = DEFAULT_MAX_SOURCE_CHARS): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val effectiveMax = maxChars.coerceAtLeast(200)

        if (looksLikeJson(trimmed)) {
            val slimJson = trySlimJson(trimmed)
            if (slimJson != null) {
                return truncateHeadAndTail(slimJson, effectiveMax)
            }
        }

        val cleaned = if (looksLikeHtml(trimmed)) {
            slimHtml(trimmed)
        } else {
            collapseWhitespace(trimmed)
        }
        return truncateHeadAndTail(cleaned, effectiveMax)
    }

    /**
     * 仅执行 HTML 去噪（去 `<script>` / `<style>` / `<svg>` / `<noscript>` / 注释 / base64 图片 / 多余空白），
     * 保留 `<meta>`、标签名、`class`、`id`、`href`、`src` 等对书源规则关键的 DOM 信息。
     */
    fun slimHtml(html: String): String {
        var result = html
        result = HTML_COMMENT_REGEX.replace(result, "")
        result = SCRIPT_REGEX.replace(result, "")
        result = STYLE_REGEX.replace(result, "")
        result = SVG_REGEX.replace(result, "")
        result = NOSCRIPT_REGEX.replace(result, "")
        result = BASE64_DATA_URI_REGEX.replace(result, "data:base64,...[omitted]")
        return collapseWhitespace(result)
    }

    /**
     * 按总预算瘦身多个阶段的抓取源码，保证所有阶段都有代表性内容且总长度可控。
     */
    fun slimCapturedSources(
        sources: Map<String, String>,
        totalMaxChars: Int = DEFAULT_MAX_TOTAL_SOURCES_CHARS,
    ): Map<String, String> {
        val nonEmpty = sources.entries
            .filter { it.value.isNotBlank() }
        if (nonEmpty.isEmpty()) return emptyMap()

        val perSourceBudget = (totalMaxChars / nonEmpty.size)
            .coerceIn(2_500, 10_000)

        val result = LinkedHashMap<String, String>(nonEmpty.size)
        for ((key, value) in nonEmpty) {
            result[key] = slimCapturedSource(value, perSourceBudget)
        }
        return result
    }

    /**
     * 瘦身调试日志列表：保留开头与结尾（关键报错多集中在末尾）。
     */
    fun slimDebugLogs(
        logs: List<String>,
        maxChars: Int = DEFAULT_MAX_LOGS_CHARS,
    ): String {
        val nonBlank = logs.map { it.trim() }.filter { it.isNotEmpty() }
        if (nonBlank.isEmpty()) return ""
        val joined = nonBlank.joinToString("\n")
        return truncateHeadAndTail(joined, maxChars.coerceAtLeast(400), headRatio = 0.35)
    }

    internal fun collapseWhitespace(text: String): String {
        return text
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .let { MULTI_HORIZONTAL_SPACE_REGEX.replace(it, " ") }
            .let { SPACE_AROUND_NEWLINE_REGEX.replace(it, "\n") }
            .let { MULTI_NEWLINE_REGEX.replace(it, "\n") }
            .trim()
    }

    internal fun truncateHeadAndTail(
        text: String,
        maxChars: Int,
        headRatio: Double = 0.75,
    ): String {
        if (text.length <= maxChars) return text
        val omittedHintReserve = 48
        val available = (maxChars - omittedHintReserve).coerceAtLeast(80)
        val headLen = (available * headRatio).toInt().coerceAtLeast(40)
        val tailLen = (available - headLen).coerceAtLeast(20)
        val omitted = text.length - headLen - tailLen
        if (omitted <= 0) return text.take(maxChars)
        return buildString(maxChars + 16) {
            append(text.substring(0, headLen))
            append("\n... [已省略 ")
            append(omitted)
            append(" 字符] ...\n")
            append(text.substring(text.length - tailLen))
        }
    }

    private fun looksLikeJson(text: String): Boolean {
        return (text.startsWith("{") && text.endsWith("}")) ||
            (text.startsWith("[") && text.endsWith("]"))
    }

    private fun looksLikeHtml(text: String): Boolean {
        val sample = text.take(2048)
        return sample.contains('<') && sample.contains('>')
    }

    private fun trySlimJson(raw: String): String? {
        val element = runCatching { parseToJsonElementLenient(raw) }.getOrNull() ?: return null
        val slimmed = slimJsonElement(element, depth = 0)
        return runCatching { KS_JSON.encodeToString(JsonElement.serializer(), slimmed) }.getOrNull()
    }

    private fun slimJsonElement(element: JsonElement, depth: Int): JsonElement {
        if (depth > 8) return JsonPrimitive("[nested]")
        return when (element) {
            is JsonNull -> JsonNull
            is JsonPrimitive -> {
                if (element.isString && element.content.length > 500) {
                    val omitted = element.content.length - 400
                    JsonPrimitive(element.content.take(400) + "...[省略${omitted}字]")
                } else {
                    element
                }
            }
            is JsonArray -> {
                if (element.size <= 6) {
                    JsonArray(element.map { slimJsonElement(it, depth + 1) })
                } else {
                    val kept = ArrayList<JsonElement>(7)
                    for (i in 0 until 4) {
                        kept.add(slimJsonElement(element[i], depth + 1))
                    }
                    kept.add(JsonPrimitive("... [数组共 ${element.size} 项，已省略中间 ${element.size - 5} 项] ..."))
                    kept.add(slimJsonElement(element.last(), depth + 1))
                    JsonArray(kept)
                }
            }
            is JsonObject -> {
                JsonObject(element.mapValues { (_, v) -> slimJsonElement(v, depth + 1) })
            }
        }
    }
}
