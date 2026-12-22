package io.legado.app.help.ai

import io.legado.app.data.entities.BookSource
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

    private val SCRIPT_SRC_REGEX = Regex(
        """<script\b[^>]*\bsrc\s*=\s*(?:"([^"]+)"|'([^']+)')[^>]*>""",
        RegexOption.IGNORE_CASE,
    )
    private val IGNORED_SCRIPT_URL_REGEX = Regex(
        """(?:google-analytics|googletagmanager|googlesyndication|doubleclick|hm\.baidu|cnzz\.com|clarity\.ms|adsbygoogle|jquery(?:[.-][\d.]+)?(?:[-.]min)?\.js|bootstrap(?:\.bundle)?(?:[.-][\d.]+)?(?:\.min)?\.js|amazeui(?:\.min)?\.js|zepto(?:\.min)?\.js|swiper(?:\.min)?\.js|clipboard(?:\.min)?\.js|lazyload(?:\.min)?\.js|layer(?:\.min)?\.js)""",
        RegexOption.IGNORE_CASE,
    )
    private val JS_BLOCK_COMMENT_REGEX = Regex("""/\*[\s\S]*?\*/""")
    private val JS_SIGNAL_LINE_REGEX = Regex(
        """\$\.ajax|\$\.post|\$\.get|\bfetch\s*\(|XMLHttpRequest|axios|\.ashx\b|/api/|pageindex|pagesize|nextpage|bookmarker|history|search|chapter|loadPage|dm5|playUrl|m3u8|mp4|newImgs""",
        RegexOption.IGNORE_CASE,
    )
    private val LINK_TAG_REGEX = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val SCRIPT_DATA_REGEX = Regex(
        """application/(?:ld\+)?json|__NEXT_DATA__|__NUXT__|player_[a-z0-9]+|vod_play_url|playUrl|\.(?:m3u8|mp4|mp3|m4a)\b|/api/[^"'\s]+|\bfetch\s*\(""",
        RegexOption.IGNORE_CASE,
    )
    private val INLINE_STYLE_ATTR_REGEX = Regex("""\s+style\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)
    private val RULE_TOKEN_REGEX = Regex("""[A-Za-z][A-Za-z0-9_-]{3,40}""")
    private val GENERIC_HTML_TOKENS = setOf(
        "html", "head", "body", "meta", "title", "link", "script", "style",
        "div", "span", "section", "article", "header", "footer", "main", "aside",
        "table", "tbody", "thead", "tr", "td", "th", "ul", "ol", "li", "dl", "dt", "dd",
        "form", "input", "button", "select", "option", "label", "textarea",
        "href", "src", "text", "html", "ownText", "textNodes", "all", "attr", "data",
        "class", "tag", "id", "css", "xpath", "json", "regex", "true", "false", "null",
        "http", "https", "www", "com", "net", "org", "method", "post", "get", "charset",
        "utf", "gbk", "headers", "user", "agent", "referer", "cookie", "webview",
        "page", "key", "result", "java", "baseUrl", "source", "book", "chapter",
        "content", "name", "author", "intro", "cover", "image", "img", "url",
        "not", "has", "first", "last", "child", "type", "nth", "contains",
    )

    const val DEFAULT_MAX_SOURCE_CHARS = 36_000
    const val DEFAULT_MAX_HOMEPAGE_CHARS = 24_000
    const val DEFAULT_MAX_TOTAL_SOURCES_CHARS = 52_000
    const val DEFAULT_MAX_LOGS_CHARS = 10_000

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

        val externalScripts = extractExternalScriptUrls(trimmed)
        val slimmed = slimHtml(trimmed)
        val scriptManifest = formatExternalScriptManifest(externalScripts)
        val combined = if (scriptManifest.isNotEmpty()) "$slimmed\n$scriptManifest" else slimmed
        if (combined.length <= effectiveMax) return combined

        val forms = extractTagBlocks(slimmed, tagName = "form", maxBlocks = 4, maxTotalChars = 2_400)
        val navs = extractTagBlocks(slimmed, tagName = "nav", maxBlocks = 2, maxTotalChars = 1_400)

        val bodyMax = (effectiveMax - scriptManifest.length - 8).coerceAtLeast(300)
        // 先按常规头尾截断估算可见区域，再补充被截掉的关键表单/导航块
        val prelimBody = truncateHtmlPreservingMiddle(slimmed, bodyMax)
        val missingSnippets = buildList {
            for (form in forms) {
                if (form !in prelimBody) add(form)
            }
            for (nav in navs) {
                if (nav !in prelimBody) add(nav)
            }
        }
        val baseOut = if (missingSnippets.isEmpty()) {
            prelimBody
        } else {
            val highlighted = buildString {
                append("<!-- 关键表单与导航片段 -->\n")
                for (snippet in missingSnippets) {
                    append(snippet)
                    append('\n')
                }
            }.trim()
            val highlightedCap = (bodyMax * 0.4).toInt()
            val trimmedHighlight = if (highlighted.length > highlightedCap) {
                highlighted.take(highlightedCap)
            } else {
                highlighted
            }
            val remainingBudget = (bodyMax - trimmedHighlight.length - 32).coerceAtLeast(240)
            val bodyPart = truncateHtmlPreservingMiddle(slimmed, remainingBudget)
            "$trimmedHighlight\n<!-- 首页主体片段 -->\n$bodyPart"
        }
        return if (scriptManifest.isNotEmpty()) "$baseOut\n$scriptManifest" else baseOut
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
     *
     * 对超长 HTML 不再仅做头尾截断，而是优先按 [ruleHints] 与常见列表/正文容器锚点抓取中段真实 DOM，
     * 同时保活头部、中段核心与尾部（分页），避免搜索卡片/目录/正文被整段省略。
     */
    fun slimCapturedSource(
        raw: String,
        maxChars: Int = DEFAULT_MAX_SOURCE_CHARS,
        ruleHints: List<String> = emptyList(),
    ): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val effectiveMax = maxChars.coerceAtLeast(200)

        if (looksLikeJson(trimmed)) {
            val slimJson = trySlimJson(trimmed)
            if (slimJson != null) {
                return truncateHeadAndTail(slimJson, effectiveMax)
            }
        }

        if (!looksLikeHtml(trimmed)) {
            return truncateHeadAndTail(collapseWhitespace(trimmed), effectiveMax)
        }

        val externalScripts = extractExternalScriptUrls(trimmed)
        val scriptManifest = formatExternalScriptManifest(externalScripts)
        val cleaned = slimHtml(trimmed)
        val combined = if (scriptManifest.isNotEmpty()) "$cleaned\n$scriptManifest" else cleaned
        if (combined.length <= effectiveMax) return combined
        // 播放器配置和前端 API 可能出现在 DOM 列表之外，给这些脚本保留独立的小段预算。
        val bodyBudget = (effectiveMax - scriptManifest.length - 8).coerceAtLeast(240)
        val scriptBudget = minOf(bodyBudget / 5, 6_000)
        val scripts = extractTagBlocks(cleaned, "script", 3, scriptBudget)
        val selection = truncateHtmlPreservingMiddle(cleaned, bodyBudget, ruleHints)
        val missing = scripts.filterNot(selection::contains)
        val mainOut = if (missing.isEmpty()) {
            selection
        } else {
            val evidence = "\n<!-- 播放器及接口脚本片段 -->\n" + missing.joinToString("\n")
            truncateHtmlPreservingMiddle(cleaned, (bodyBudget - evidence.length).coerceAtLeast(200), ruleHints) + evidence
        }
        return if (scriptManifest.isNotEmpty()) "$mainOut\n$scriptManifest" else mainOut
    }

    /**
     * 提取页面引用的业务外部脚本 URL（过滤统计/广告与常见通用库），用于保留前端分页/AJAX 线索。
     */
    fun extractExternalScriptUrls(html: String, maxUrls: Int = 16): List<String> {
        if (html.isEmpty() || maxUrls <= 0) return emptyList()
        val urls = LinkedHashSet<String>()
        for (match in SCRIPT_SRC_REGEX.findAll(html)) {
            val src = (match.groupValues[1].ifEmpty { match.groupValues[2] }).trim()
            if (src.isEmpty() || src.startsWith("data:", ignoreCase = true) || src.startsWith("javascript:", ignoreCase = true)) {
                continue
            }
            if (IGNORED_SCRIPT_URL_REGEX.containsMatchIn(src)) continue
            urls.add(src)
            if (urls.size >= maxUrls) break
        }
        return urls.toList()
    }

    private fun formatExternalScriptManifest(urls: List<String>, maxChars: Int = 1_200): String {
        if (urls.isEmpty()) return ""
        val sb = StringBuilder("<!-- 外部脚本清单（可通过 inspect 读取其公开 JS 以排查 AJAX/分页接口） -->")
        for (u in urls) {
            val line = "\n<script src=\"$u\"></script>"
            if (sb.length + line.length > maxChars) break
            sb.append(line)
        }
        return sb.toString()
    }

    /**
     * 瘦身公开外部 `.js` 文件，优先保留含 AJAX / 分页 / 接口路径的片段。
     */
    fun slimScriptSource(raw: String, maxChars: Int = 14_000): String {
        val noComments = JS_BLOCK_COMMENT_REGEX.replace(raw, " ")
        val cleaned = collapseWhitespace(noComments.trim())
        if (cleaned.isEmpty()) return ""
        if (cleaned.length <= maxChars) return cleaned
        val firstSignal = JS_SIGNAL_LINE_REGEX.find(cleaned)
        if (firstSignal == null) return truncateHeadAndTail(cleaned, maxChars, headRatio = 0.7)
        val anchor = firstSignal.range.first
        val headLen = (maxChars * 0.25).toInt()
        val tailLen = (maxChars * 0.15).toInt()
        val midLen = (maxChars - headLen - tailLen - 64).coerceAtLeast((maxChars / 3).coerceAtLeast(32))
        val midStart = (anchor - midLen / 4).coerceIn(headLen, (cleaned.length - tailLen - midLen).coerceAtLeast(headLen))
        val midEnd = (midStart + midLen).coerceAtMost(cleaned.length - tailLen)
        return buildString(maxChars + 32) {
            append(cleaned.substring(0, headLen))
            if (midStart > headLen) append("\n/* ... 已省略 ${midStart - headLen} 字符 ... */\n")
            append(cleaned.substring(midStart, midEnd))
            if (cleaned.length - tailLen > midEnd) append("\n/* ... 已省略 ${cleaned.length - tailLen - midEnd} 字符 ... */\n")
            append(cleaned.substring(cleaned.length - tailLen))
        }
    }

    /**
     * HTML 去噪，同时保留解析规则所需的 DOM 属性、结构化数据和播放器/请求脚本片段。
     */
    fun slimHtml(html: String): String {
        var result = html
        result = HTML_COMMENT_REGEX.replace(result, "")
        var remainingScriptChars = 8_000
        result = SCRIPT_REGEX.replace(result) { match ->
            val script = match.value
            val evidence = SCRIPT_DATA_REGEX.find(script)
            if (evidence == null || remainingScriptChars < 200) {
                ""
            } else {
                val cap = minOf(3_600, remainingScriptChars)
                val snippet = if (script.length <= cap) script else {
                    val start = (evidence.range.first - cap / 4).coerceIn(0, script.length - cap)
                    val opening = script.substringBefore('>').take(minOf(160, cap / 4)) + ">"
                    if (start == 0) script.take(cap - 30) + "\n/* 已省略 */</script>"
                    else opening + "/* 已省略 */\n" + script.substring(start, (start + cap - opening.length - 40).coerceAtMost(script.length)) + "\n/* 已省略 */</script>"
                }
                remainingScriptChars -= snippet.length
                snippet
            }
        }
        result = STYLE_REGEX.replace(result, "")
        result = SVG_REGEX.replace(result, "")
        result = NOSCRIPT_REGEX.replace(result, "")
        result = LINK_TAG_REGEX.replace(result) { match ->
            if (match.value.contains("canonical", ignoreCase = true) || match.value.contains("alternate", ignoreCase = true)) match.value else ""
        }
        result = BASE64_DATA_URI_REGEX.replace(result, "data:base64,...[omitted]")
        result = INLINE_STYLE_ATTR_REGEX.replace(result) { match ->
            val styleBody = match.groupValues[1].ifEmpty { match.groupValues[2] }
            if (styleBody.contains("url(", ignoreCase = true)) match.value else ""
        }
        return collapseWhitespace(result)
    }

    /**
     * 从已有书源规则中提取特征 token（如类名、ID、路径片段），用于引导 HTML 截断优先保留对应中段 DOM。
     */
    fun extractRuleHints(source: BookSource, capturedKey: String? = null): List<String> {
        val search = listOf(source.searchRule.bookList, source.searchRule.name, source.searchRule.bookUrl, source.exploreRule.bookList)
        val book = listOf(source.bookInfoRule.init, source.bookInfoRule.name, source.bookInfoRule.tocUrl)
        val toc = listOf(source.tocRule.chapterList, source.tocRule.chapterName, source.tocRule.chapterUrl)
        val content = listOf(source.contentRule.content, source.contentRule.nextContentUrl)
        val review = listOf(source.reviewRule.reviewList)
        val primary = when (capturedKey?.substringBefore("Sample")) {
            AiCapturedSourceKeys.SEARCH, AiCapturedSourceKeys.listPage(2), AiCapturedSourceKeys.listPage(3) -> search
            AiCapturedSourceKeys.BOOK -> book
            AiCapturedSourceKeys.TOC -> toc
            AiCapturedSourceKeys.CONTENT -> content
            AiCapturedSourceKeys.REVIEW -> review
            else -> emptyList()
        }
        val rawFields = (primary + search + book + toc + content + review).filterNotNull()
        val tokens = LinkedHashSet<String>()
        for (field in rawFields) {
            for (match in RULE_TOKEN_REGEX.findAll(field)) {
                val token = match.value
                val lower = token.lowercase()
                if (lower in GENERIC_HTML_TOKENS) continue
                // 优先收集含连字符/下划线或长度较长的辨识度 token（典型 CSS class/id/路由名）
                if (token.contains('-') || token.contains('_') || token.length >= 6) {
                    tokens.add(token)
                    if (tokens.size >= 16) return tokens.toList()
                }
            }
        }
        return tokens.toList()
    }

    /**
     * 按总预算瘦身多个阶段的抓取源码，保证所有阶段都有代表性内容且总长度可控。
     */
    fun slimCapturedSources(
        sources: Map<String, String>,
        totalMaxChars: Int = DEFAULT_MAX_TOTAL_SOURCES_CHARS,
        ruleHints: List<String> = emptyList(),
        ruleHintsBySource: Map<String, List<String>> = emptyMap(),
    ): Map<String, String> {
        val nonEmpty = sources.entries
            .filter { it.value.isNotBlank() }
        if (nonEmpty.isEmpty() || totalMaxChars <= 0) return emptyMap()

        // 每阶段保留基本样本，剩余预算优先给最后抓到的阶段（通常就是发生错误的页面）。
        val baseBudget = minOf(6_000, totalMaxChars / nonEmpty.size)
        val budgets = nonEmpty.associate { it.key to minOf(it.value.length, baseBudget) }.toMutableMap()
        var remaining = totalMaxChars - budgets.values.sum()
        for ((key, value) in nonEmpty.asReversed()) {
            val extra = minOf(remaining, minOf(value.length, DEFAULT_MAX_SOURCE_CHARS) - budgets.getValue(key))
            budgets[key] = budgets.getValue(key) + extra
            remaining -= extra
        }

        val result = LinkedHashMap<String, String>(nonEmpty.size)
        for ((key, value) in nonEmpty) {
            val budget = budgets.getValue(key)
            if (budget > 0) {
                result[key] = slimCapturedSource(value, budget, ruleHintsBySource[key] ?: ruleHints).take(budget)
            }
        }
        return result
    }

    internal fun truncateHtmlPreservingMiddle(
        html: String,
        maxChars: Int,
        ruleHints: List<String> = emptyList(),
    ): String {
        if (html.length <= maxChars) return html
        if (maxChars < 500) return truncateHeadAndTail(html, maxChars, headRatio = 0.65)

        val markerReserve = 120
        val available = (maxChars - markerReserve).coerceAtLeast(300)
        val headLen = (available * 0.22).toInt().coerceAtLeast(100)
        val tailLen = (available * 0.20).toInt().coerceAtLeast(80)
        val middleBudget = (available - headLen - tailLen).coerceAtLeast(120)

        val middleStartBound = headLen
        val middleEndBound = html.length - tailLen
        if (middleEndBound <= middleStartBound + 64) {
            return truncateHeadAndTail(html, maxChars)
        }

        // 在中段寻找最具信息量的起始位置：优先匹配书源规则里的 class/id token，再回退语义主容器或 <body> 中部
        val anchorPos = findBestMiddleAnchor(html, middleStartBound, middleEndBound, ruleHints)
        val rawStart = (anchorPos - (middleBudget / 4))
            .coerceIn(middleStartBound, (middleEndBound - middleBudget).coerceAtLeast(middleStartBound))
        val alignedStart = alignTagBoundaryBackward(html, rawStart, middleStartBound)
        val sliceEnd = (alignedStart + middleBudget).coerceAtMost(middleEndBound)

        val omittedBefore = alignedStart - middleStartBound
        val omittedAfter = middleEndBound - sliceEnd

        return buildString(maxChars + 32) {
            append(html.substring(0, headLen))
            if (omittedBefore > 0) {
                append("\n... [已省略 ")
                append(omittedBefore)
                append(" 字符] ...\n")
            }
            append(html.substring(alignedStart, sliceEnd))
            if (omittedAfter > 0) {
                append("\n... [已省略 ")
                append(omittedAfter)
                append(" 字符] ...\n")
            }
            append(html.substring(middleEndBound))
        }
    }

    private fun findBestMiddleAnchor(
        html: String,
        startBound: Int,
        endBound: Int,
        ruleHints: List<String>,
    ): Int {
        // 1. 优先命中书源规则中出现的具体类名/ID/特征词
        val bodyStart = html.indexOf("<body", ignoreCase = true)
        val searchStart = if (bodyStart in 0 until endBound) maxOf(startBound, bodyStart) else startBound
        for (hint in ruleHints) {
            val attribute = Regex("""\b(?:class|id)\s*=\s*["'][^"']*\b${Regex.escape(hint)}\b[^"']*["']""", RegexOption.IGNORE_CASE)
            val match = attribute.find(html, searchStart)
            if (match != null && match.range.first < endBound) return match.range.first
        }
        // 2. 次选：常见列表/卡片/正文语义容器标记
        val semanticAnchors = listOf(
            "search-result",
            "book-list",
            "chapter-list",
            "video-list",
            "videos-list",
            "search-videos",
            "rows-videos",
            "episode-list",
            "result-list",
            "id=\"content\"",
            "id='content'",
            "id=\"main\"",
            "id='main'",
            "watch?v=",
            "<main",
            "<article",
        )
        for (marker in semanticAnchors) {
            val idx = html.indexOf(marker, startIndex = searchStart, ignoreCase = true)
            if (idx in searchStart until endBound) return idx
        }
        // 3. 兜底：从 <body> 之后的正文前中段（约 35% 处）采样，跳过顶部导航/弹窗
        val bodyIdx = html.indexOf("<body", ignoreCase = true)
        val effectiveStart = if (bodyIdx in 0 until endBound) {
            maxOf(startBound, bodyIdx)
        } else {
            startBound
        }
        val span = (endBound - effectiveStart).coerceAtLeast(0)
        return effectiveStart + (span * 0.35).toInt()
    }

    private fun alignTagBoundaryBackward(html: String, pos: Int, minBound: Int): Int {
        val searchLimit = (pos - 160).coerceAtLeast(minBound)
        var i = pos
        while (i > searchLimit) {
            if (html[i] == '<') return i
            i--
        }
        return pos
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
