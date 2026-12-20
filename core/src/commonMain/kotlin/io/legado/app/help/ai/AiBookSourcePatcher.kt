package io.legado.app.help.ai

import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.rule.BookInfoRule
import io.legado.app.data.entities.rule.ContentRule
import io.legado.app.data.entities.rule.ExploreRule
import io.legado.app.data.entities.rule.ReviewRule
import io.legado.app.data.entities.rule.SearchRule
import io.legado.app.data.entities.rule.TocRule
import io.legado.app.utils.KS_JSON
import io.legado.app.utils.parseToJsonElementLenient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

data class AiParsedBookSourcePatch(
    val summary: String,
    val patch: JsonObject,
)

data class AiPatchApplyOutcome(
    val patchedSource: BookSource,
    val warnings: List<String>,
)

/**
 * 解析模型返回的 JSON 补丁，并安全地合并到原 [BookSource] 的副本上。
 *
 * 容错能力：
 * - 剥离 `<think>...</think>` 思考块；
 * - 提取 Markdown 代码块 (` ```json ... ``` ` / ` ``` ... ``` `) 或从正文提取首个配平 JSON 对象；
 * - 支持 `KS_JSON` 宽松解析（尾逗号、注释、单引号等）；
 * - 嵌套规则 (`ruleSearch` 等) 同时支持 JSON 对象形态与 JSON 字符串形态；
 * - `header` / `loginUi` 若模型返回对象或数组，自动转为紧凑 JSON 字符串；
 * - 保护关键元数据 (`customOrder` / `enabled` / `lastUpdateTime` / `respondTime` / `weight` / `enableDangerousApi`)
 *   以及禁止清空 `bookSourceUrl` / `bookSourceName`；
 * - 未知字段或类型错误字段安全跳过并记录到 `warnings`，绝不崩溃。
 */
object AiBookSourcePatcher {

    private val THINK_BLOCK_REGEX = Regex("""<think>[\s\S]*?</think>""", RegexOption.IGNORE_CASE)
    private val CODE_FENCE_REGEX = Regex("""```(?:json|jsonc)?\s*([\s\S]*?)```""", RegexOption.IGNORE_CASE)

    private val PRETTY_JSON = Json {
        prettyPrint = true
        encodeDefaults = false
    }

    private val PROTECTED_TOP_KEYS = setOf(
        "customOrder",
        "enabled",
        "lastUpdateTime",
        "respondTime",
        "weight",
        "enableDangerousApi",
    )

    internal val KNOWN_TOP_KEYS = setOf(
        "bookSourceUrl",
        "bookSourceName",
        "bookSourceGroup",
        "bookSourceType",
        "bookUrlPattern",
        "enabledExplore",
        "enabledReview",
        "jsLib",
        "enabledCookieJar",
        "concurrentRate",
        "header",
        "loginUrl",
        "loginUi",
        "loginCheckJs",
        "coverDecodeJs",
        "bookSourceComment",
        "bookSourceIcon",
        "variableComment",
        "exploreUrl",
        "exploreScreen",
        "exploreStyle",
        "searchUrl",
        "ruleSearch",
        "ruleExplore",
        "ruleBookInfo",
        "ruleToc",
        "ruleContent",
        "ruleReview",
    )

    /**
     * 将 [BookSource] 序列化为适合作为 LLM 上下文的整洁 JSON（嵌套规则以对象形态展开，避免双重转义，
     * 并省略空白字段和内部排序/统计元数据）。
     */
    fun serializeSourceForPrompt(source: BookSource): String {
        val obj = buildJsonObject {
            put("bookSourceName", source.bookSourceName)
            put("bookSourceUrl", source.bookSourceUrl)
            put("bookSourceType", source.bookSourceType)
            putIfNotBlank("bookSourceGroup", source.bookSourceGroup)
            putIfNotBlank("bookUrlPattern", source.bookUrlPattern)
            putIfNotBlank("header", source.header)
            putIfNotBlank("concurrentRate", source.concurrentRate)
            putIfNotBlank("jsLib", source.jsLib)
            source.enabledCookieJar?.let { put("enabledCookieJar", it) }
            put("enabledExplore", source.enabledExplore)
            put("enabledReview", source.enabledReview)
            putIfNotBlank("loginUrl", source.loginUrl)
            putIfNotBlank("loginUi", source.loginUi)
            putIfNotBlank("loginCheckJs", source.loginCheckJs)
            putIfNotBlank("coverDecodeJs", source.coverDecodeJs)
            putIfNotBlank("bookSourceComment", source.bookSourceComment)
            putIfNotBlank("bookSourceIcon", source.bookSourceIcon)
            putIfNotBlank("variableComment", source.variableComment)
            putIfNotBlank("searchUrl", source.searchUrl)
            putIfNotBlank("exploreUrl", source.exploreUrl)
            putIfNotBlank("exploreScreen", source.exploreScreen)
            if (source.exploreStyle != 0) put("exploreStyle", source.exploreStyle)

            searchRuleToJson(source.searchRule)?.let { put("ruleSearch", it) }
            exploreRuleToJson(source.exploreRule)?.let { put("ruleExplore", it) }
            bookInfoRuleToJson(source.bookInfoRule)?.let { put("ruleBookInfo", it) }
            tocRuleToJson(source.tocRule)?.let { put("ruleToc", it) }
            contentRuleToJson(source.contentRule)?.let { put("ruleContent", it) }
            reviewRuleToJson(source.reviewRule)?.let { put("ruleReview", it) }
        }
        return PRETTY_JSON.encodeToString(JsonObject.serializer(), obj)
    }

    /**
     * 从模型原始回复中提取 `summary` 与 `patch`。
     *
     * @throws AiServiceException 无法提取有效 JSON 对象或结构不合法时抛出
     */
    fun parseAiResponse(rawContent: String): AiParsedBookSourcePatch {
        val cleaned = THINK_BLOCK_REGEX.replace(rawContent, "").trim()
        if (cleaned.isEmpty()) {
            throw AiServiceException("AI 返回了空内容，未能生成修复方案")
        }

        val root = extractJsonObject(cleaned)
            ?: throw AiServiceException("AI 返回内容不包含可解析的 JSON 修复方案，请重试或更换模型")

        val summary = root["summary"]?.let { elem ->
            if (elem is JsonPrimitive) elem.contentOrNull?.trim() else null
        }.orEmpty()

        val patchElement = root["patch"]
        val patchObj: JsonObject = when {
            patchElement == null -> {
                // 兼容某些模型直接把修改字段放在顶层（未包裹 patch 键）
                val candidateKeys = root.keys.filter { it in KNOWN_TOP_KEYS }
                if (candidateKeys.isNotEmpty()) {
                    JsonObject(root.filterKeys { it in KNOWN_TOP_KEYS })
                } else if (summary.isNotEmpty()) {
                    JsonObject(emptyMap())
                } else {
                    throw AiServiceException("AI 返回的 JSON 缺少 patch 字段")
                }
            }
            patchElement is JsonNull -> JsonObject(emptyMap())
            patchElement is JsonObject -> patchElement
            patchElement is JsonPrimitive && patchElement.isString -> {
                val inner = patchElement.content.trim()
                if (inner.isEmpty()) {
                    JsonObject(emptyMap())
                } else {
                    extractJsonObject(inner)
                        ?: throw AiServiceException("AI 返回的 patch 字段格式无效")
                }
            }
            else -> throw AiServiceException("AI 返回的 patch 字段必须是 JSON 对象")
        }

        val finalSummary = summary.ifBlank {
            if (patchObj.isEmpty()) "AI 分析后认为当前书源无需修改，或根据现有信息暂无法确定修复方案。"
            else "AI 已生成书源规则修复建议，请核对下方改动后应用。"
        }
        return AiParsedBookSourcePatch(summary = finalSummary, patch = patchObj)
    }

    /**
     * 从任意文本（裸 JSON / Markdown 代码块 / 附带自然语言说明）中提取有效 JSON 对象。
     */
    internal fun extractJsonObject(text: String): JsonObject? {
        // 1. 优先尝试整段直接解析
        parseAsJsonObjectOrNull(text)?.let { return it }

        // 2. 尝试所有 Markdown 代码块（优先最后/含 patch 的块，避免前面示例干扰）
        val fencedBlocks = CODE_FENCE_REGEX.findAll(text)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .toList()
        for (block in fencedBlocks) {
            parseAsJsonObjectOrNull(block)?.let { obj ->
                if ("patch" in obj || "summary" in obj || obj.keys.any { it in KNOWN_TOP_KEYS }) {
                    return obj
                }
            }
        }
        for (block in fencedBlocks) {
            parseAsJsonObjectOrNull(block)?.let { return it }
        }

        // 3. 扫描配平的大括号区间（正确跳过字符串引号和转义，防止规则里的 {{key}} 干扰）
        // 优先命中包含 patch / summary / BookSource 已知键的对象，避免正文示例对象干扰
        val candidates = mutableListOf<JsonObject>()
        var idx = text.indexOf('{')
        while (idx >= 0) {
            val end = findBalancedObjectEnd(text, idx)
            if (end > idx) {
                val candidate = text.substring(idx, end + 1)
                parseAsJsonObjectOrNull(candidate)?.let { obj ->
                    if ("patch" in obj || "summary" in obj || obj.keys.any { it in KNOWN_TOP_KEYS }) {
                        return obj
                    }
                    candidates.add(obj)
                }
                idx = text.indexOf('{', end + 1)
            } else {
                idx = text.indexOf('{', idx + 1)
            }
        }
        return candidates.firstOrNull()
    }

    /**
     * 将 [patch] 安全合并到 [original] 的深拷贝上，原对象绝不被修改。
     */
    fun applyPatch(original: BookSource, patch: JsonObject): AiPatchApplyOutcome {
        val patched = original.copy()
        val warnings = mutableListOf<String>()

        for ((key, value) in patch) {
            if (key in PROTECTED_TOP_KEYS) {
                warnings.add("已忽略受保护字段: $key")
                continue
            }
            when (key) {
                "bookSourceUrl" -> {
                    val v = elementToStringOrNull(value)?.trim()
                    if (v.isNullOrEmpty()) {
                        warnings.add("已忽略将 bookSourceUrl 清空的改动")
                    } else {
                        patched.bookSourceUrl = v
                    }
                }
                "bookSourceName" -> {
                    val v = elementToStringOrNull(value)?.trim()
                    if (v.isNullOrEmpty()) {
                        warnings.add("已忽略将 bookSourceName 清空的改动")
                    } else {
                        patched.bookSourceName = v
                    }
                }
                "bookSourceGroup" -> patched.bookSourceGroup = elementToNullableRuleString(value)
                "bookSourceType" -> {
                    val intVal = (value as? JsonPrimitive)?.contentOrNull?.let { AiBookSourceGenerator.parseSourceType(it) }
                    if (intVal != null && intVal in 0..5) {
                        patched.bookSourceType = intVal
                    } else {
                        warnings.add("已忽略无效的 bookSourceType 值")
                    }
                }
                "bookUrlPattern" -> patched.bookUrlPattern = elementToNullableRuleString(value)
                "enabledExplore" -> elementToBooleanOrNull(value)?.let { patched.enabledExplore = it }
                    ?: warnings.add("已忽略无效的 enabledExplore 值")
                "enabledReview" -> elementToBooleanOrNull(value)?.let { patched.enabledReview = it }
                    ?: warnings.add("已忽略无效的 enabledReview 值")
                "enabledCookieJar" -> {
                    if (value is JsonNull) {
                        patched.enabledCookieJar = null
                    } else {
                        elementToBooleanOrNull(value)?.let { patched.enabledCookieJar = it }
                            ?: warnings.add("已忽略无效的 enabledCookieJar 值")
                    }
                }
                "jsLib" -> patched.jsLib = elementToNullableRuleString(value)
                "concurrentRate" -> patched.concurrentRate = elementToNullableRuleString(value)
                "header" -> patched.header = elementToRawJsonOrString(value)
                "loginUrl" -> patched.loginUrl = elementToNullableRuleString(value)
                "loginUi" -> patched.loginUi = elementToRawJsonOrString(value)
                "loginCheckJs" -> patched.loginCheckJs = elementToNullableRuleString(value)
                "coverDecodeJs" -> patched.coverDecodeJs = elementToNullableRuleString(value)
                "bookSourceComment" -> patched.bookSourceComment = elementToNullableRuleString(value)
                "bookSourceIcon" -> patched.bookSourceIcon = elementToNullableRuleString(value)
                "variableComment" -> patched.variableComment = elementToNullableRuleString(value)
                "exploreUrl" -> patched.exploreUrl = elementToNullableRuleString(value)
                "exploreScreen" -> patched.exploreScreen = elementToNullableRuleString(value)
                "exploreStyle" -> elementToIntOrNull(value)?.let { patched.exploreStyle = it }
                    ?: warnings.add("已忽略无效的 exploreStyle 值")
                "searchUrl" -> patched.searchUrl = elementToNullableRuleString(value)

                "ruleSearch" -> mergeRuleObject("ruleSearch", value, warnings)?.let { obj ->
                    val merged = mergeSearchRule(original.searchRule, obj, warnings)
                    if (merged != original.searchRule) patched.searchRule = merged
                }
                "ruleExplore" -> mergeRuleObject("ruleExplore", value, warnings)?.let { obj ->
                    val merged = mergeExploreRule(original.exploreRule, obj, warnings)
                    if (merged != original.exploreRule) patched.exploreRule = merged
                }
                "ruleBookInfo" -> mergeRuleObject("ruleBookInfo", value, warnings)?.let { obj ->
                    val merged = mergeBookInfoRule(original.bookInfoRule, obj, warnings)
                    if (merged != original.bookInfoRule) patched.bookInfoRule = merged
                }
                "ruleToc" -> mergeRuleObject("ruleToc", value, warnings)?.let { obj ->
                    val merged = mergeTocRule(original.tocRule, obj, warnings)
                    if (merged != original.tocRule) patched.tocRule = merged
                }
                "ruleContent" -> mergeRuleObject("ruleContent", value, warnings)?.let { obj ->
                    val merged = mergeContentRule(original.contentRule, obj, warnings)
                    if (merged != original.contentRule) patched.contentRule = merged
                }
                "ruleReview" -> mergeRuleObject("ruleReview", value, warnings)?.let { obj ->
                    val merged = mergeReviewRule(original.reviewRule, obj, warnings)
                    if (merged != original.reviewRule) patched.reviewRule = merged
                }

                else -> warnings.add("已忽略未知字段: $key")
            }
        }

        return AiPatchApplyOutcome(patchedSource = patched, warnings = warnings)
    }

    private fun mergeRuleObject(
        sectionName: String,
        value: JsonElement,
        warnings: MutableList<String>,
    ): JsonObject? {
        return when (value) {
            is JsonNull -> null
            is JsonObject -> value
            is JsonPrimitive -> {
                if (value.isString && value.content.isNotBlank()) {
                    parseAsJsonObjectOrNull(value.content) ?: run {
                        warnings.add("已忽略无法解析的 $sectionName 字段")
                        null
                    }
                } else {
                    null
                }
            }
            else -> {
                warnings.add("已忽略格式错误的 $sectionName 字段")
                null
            }
        }
    }

    private fun mergeSearchRule(
        base: SearchRule,
        patch: JsonObject,
        warnings: MutableList<String>,
    ): SearchRule {
        val merged = base.copy()
        for ((k, v) in patch) {
            val s = elementToNullableRuleString(v)
            when (k) {
                "checkKeyWord" -> merged.checkKeyWord = s
                "searchTags" -> merged.searchTags = s
                "hasMoreRule" -> merged.hasMoreRule = s
                "nextPageUrl" -> merged.nextPageUrl = s
                "bookList" -> merged.bookList = s
                "name" -> merged.name = s
                "author" -> merged.author = s
                "intro" -> merged.intro = s
                "kind" -> merged.kind = s
                "lastChapter" -> merged.lastChapter = s
                "updateTime" -> merged.updateTime = s
                "bookUrl" -> merged.bookUrl = s
                "coverUrl" -> merged.coverUrl = s
                "wordCount" -> merged.wordCount = s
                else -> warnings.add("已忽略未知字段: ruleSearch.$k")
            }
        }
        return merged
    }

    private fun mergeExploreRule(
        base: ExploreRule,
        patch: JsonObject,
        warnings: MutableList<String>,
    ): ExploreRule {
        val merged = base.copy()
        for ((k, v) in patch) {
            val s = elementToNullableRuleString(v)
            when (k) {
                "hasMoreRule" -> merged.hasMoreRule = s
                "nextPageUrl" -> merged.nextPageUrl = s
                "bookList" -> merged.bookList = s
                "name" -> merged.name = s
                "author" -> merged.author = s
                "intro" -> merged.intro = s
                "kind" -> merged.kind = s
                "lastChapter" -> merged.lastChapter = s
                "updateTime" -> merged.updateTime = s
                "bookUrl" -> merged.bookUrl = s
                "coverUrl" -> merged.coverUrl = s
                "wordCount" -> merged.wordCount = s
                else -> warnings.add("已忽略未知字段: ruleExplore.$k")
            }
        }
        return merged
    }

    private fun mergeBookInfoRule(
        base: BookInfoRule,
        patch: JsonObject,
        warnings: MutableList<String>,
    ): BookInfoRule {
        val merged = base.copy()
        for ((k, v) in patch) {
            val s = elementToNullableRuleString(v)
            when (k) {
                "init" -> merged.init = s
                "name" -> merged.name = s
                "author" -> merged.author = s
                "intro" -> merged.intro = s
                "kind" -> merged.kind = s
                "lastChapter" -> merged.lastChapter = s
                "updateTime" -> merged.updateTime = s
                "coverUrl" -> merged.coverUrl = s
                "tocUrl" -> merged.tocUrl = s
                "wordCount" -> merged.wordCount = s
                "canReName" -> merged.canReName = s
                "downloadUrls" -> merged.downloadUrls = s
                else -> warnings.add("已忽略未知字段: ruleBookInfo.$k")
            }
        }
        return merged
    }

    private fun mergeTocRule(
        base: TocRule,
        patch: JsonObject,
        warnings: MutableList<String>,
    ): TocRule {
        val merged = base.copy()
        for ((k, v) in patch) {
            val s = elementToNullableRuleString(v)
            when (k) {
                "preUpdateJs" -> merged.preUpdateJs = s
                "chapterList" -> merged.chapterList = s
                "chapterName" -> merged.chapterName = s
                "chapterUrl" -> merged.chapterUrl = s
                "isVolume" -> merged.isVolume = s
                "isVip" -> merged.isVip = s
                "isPay" -> merged.isPay = s
                "updateTime" -> merged.updateTime = s
                "nextTocUrl" -> merged.nextTocUrl = s
                else -> warnings.add("已忽略未知字段: ruleToc.$k")
            }
        }
        return merged
    }

    private fun mergeContentRule(
        base: ContentRule,
        patch: JsonObject,
        warnings: MutableList<String>,
    ): ContentRule {
        val merged = base.copy()
        for ((k, v) in patch) {
            val s = elementToNullableRuleString(v)
            when (k) {
                "content" -> merged.content = s
                "title" -> merged.title = s
                "nextContentUrl" -> merged.nextContentUrl = s
                "webJs" -> merged.webJs = s
                "sourceRegex" -> merged.sourceRegex = s
                "replaceRegex" -> merged.replaceRegex = s
                "imageStyle" -> merged.imageStyle = s
                "imageDecode" -> merged.imageDecode = s
                "payAction" -> merged.payAction = s
                "subContent", "lrcRule" -> merged.subContent = s
                "musicCover" -> merged.musicCover = s
                "shouldOverrideUrlLoading" -> merged.shouldOverrideUrlLoading = s
                else -> warnings.add("已忽略未知字段: ruleContent.$k")
            }
        }
        return merged
    }

    private fun mergeReviewRule(
        base: ReviewRule,
        patch: JsonObject,
        warnings: MutableList<String>,
    ): ReviewRule {
        val merged = base.copy()
        for ((k, v) in patch) {
            val s = elementToNullableRuleString(v)
            when (k) {
                "reviewUrl" -> merged.reviewUrl = s
                "reviewList" -> merged.reviewList = s
                "reviewCountRule" -> merged.reviewCountRule = s
                "reviewIdRule" -> merged.reviewIdRule = s
                "avatarRule" -> merged.avatarRule = s
                "nameRule" -> merged.nameRule = s
                "contentRule" -> merged.contentRule = s
                "postTimeRule" -> merged.postTimeRule = s
                "extraRule" -> merged.extraRule = s
                "imagesRule" -> merged.imagesRule = s
                "voteUpCountRule" -> merged.voteUpCountRule = s
                "voteUpSelectedRule" -> merged.voteUpSelectedRule = s
                "voteDownSelectedRule" -> merged.voteDownSelectedRule = s
                "replyCountRule" -> merged.replyCountRule = s
                "totalCountRule" -> merged.totalCountRule = s
                "replyListUrl" -> merged.replyListUrl = s
                "hasMoreRule" -> merged.hasMoreRule = s
                "voteUpRule" -> merged.voteUpRule = s
                "voteDownRule" -> merged.voteDownRule = s
                "replyRule" -> merged.replyRule = s
                "deleteRule" -> merged.deleteRule = s
                else -> warnings.add("已忽略未知字段: ruleReview.$k")
            }
        }
        return merged
    }

    private fun parseAsJsonObjectOrNull(text: String): JsonObject? {
        return runCatching { parseToJsonElementLenient(text) as? JsonObject }.getOrNull()
    }

    private fun findBalancedObjectEnd(text: String, startIndex: Int): Int {
        var depth = 0
        var inString = false
        var quoteChar = '"'
        var escaped = false
        for (i in startIndex until text.length) {
            val c = text[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == quoteChar) {
                    inString = false
                }
            } else {
                when (c) {
                    '"' -> {
                        inString = true
                        quoteChar = c
                    }
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
        }
        return -1
    }

    private fun elementToStringOrNull(element: JsonElement): String? = when (element) {
        is JsonNull -> null
        is JsonPrimitive -> element.contentOrNull
        else -> KS_JSON.encodeToString(JsonElement.serializer(), element)
    }

    private fun elementToNullableRuleString(element: JsonElement): String? {
        return elementToStringOrNull(element)?.takeIf { it.isNotEmpty() }
    }

    private fun elementToRawJsonOrString(element: JsonElement): String? = when (element) {
        is JsonNull -> null
        is JsonPrimitive -> element.contentOrNull?.takeIf { it.isNotEmpty() }
        else -> KS_JSON.encodeToString(JsonElement.serializer(), element)
    }

    private fun elementToBooleanOrNull(element: JsonElement): Boolean? {
        val primitive = element as? JsonPrimitive ?: return null
        primitive.booleanOrNull?.let { return it }
        return when (primitive.contentOrNull?.trim()?.lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            else -> null
        }
    }

    private fun elementToIntOrNull(element: JsonElement): Int? {
        val primitive = element as? JsonPrimitive ?: return null
        primitive.intOrNull?.let { return it }
        return primitive.contentOrNull?.trim()?.toIntOrNull()
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putIfNotBlank(key: String, value: String?) {
        if (!value.isNullOrBlank()) {
            put(key, value)
        }
    }

    private fun nonEmptyObjectOrNull(block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): JsonObject? {
        val obj = buildJsonObject(block)
        return obj.takeIf { it.isNotEmpty() }
    }

    private fun searchRuleToJson(r: SearchRule): JsonObject? = nonEmptyObjectOrNull {
        putIfNotBlank("checkKeyWord", r.checkKeyWord)
        putIfNotBlank("searchTags", r.searchTags)
        putIfNotBlank("bookList", r.bookList)
        putIfNotBlank("name", r.name)
        putIfNotBlank("author", r.author)
        putIfNotBlank("kind", r.kind)
        putIfNotBlank("wordCount", r.wordCount)
        putIfNotBlank("lastChapter", r.lastChapter)
        putIfNotBlank("updateTime", r.updateTime)
        putIfNotBlank("intro", r.intro)
        putIfNotBlank("coverUrl", r.coverUrl)
        putIfNotBlank("bookUrl", r.bookUrl)
        putIfNotBlank("hasMoreRule", r.hasMoreRule)
        putIfNotBlank("nextPageUrl", r.nextPageUrl)
    }

    private fun exploreRuleToJson(r: ExploreRule): JsonObject? = nonEmptyObjectOrNull {
        putIfNotBlank("bookList", r.bookList)
        putIfNotBlank("name", r.name)
        putIfNotBlank("author", r.author)
        putIfNotBlank("kind", r.kind)
        putIfNotBlank("wordCount", r.wordCount)
        putIfNotBlank("lastChapter", r.lastChapter)
        putIfNotBlank("updateTime", r.updateTime)
        putIfNotBlank("intro", r.intro)
        putIfNotBlank("coverUrl", r.coverUrl)
        putIfNotBlank("bookUrl", r.bookUrl)
        putIfNotBlank("hasMoreRule", r.hasMoreRule)
        putIfNotBlank("nextPageUrl", r.nextPageUrl)
    }

    private fun bookInfoRuleToJson(r: BookInfoRule): JsonObject? = nonEmptyObjectOrNull {
        putIfNotBlank("init", r.init)
        putIfNotBlank("name", r.name)
        putIfNotBlank("author", r.author)
        putIfNotBlank("kind", r.kind)
        putIfNotBlank("wordCount", r.wordCount)
        putIfNotBlank("lastChapter", r.lastChapter)
        putIfNotBlank("updateTime", r.updateTime)
        putIfNotBlank("intro", r.intro)
        putIfNotBlank("coverUrl", r.coverUrl)
        putIfNotBlank("tocUrl", r.tocUrl)
        putIfNotBlank("canReName", r.canReName)
        putIfNotBlank("downloadUrls", r.downloadUrls)
    }

    private fun tocRuleToJson(r: TocRule): JsonObject? = nonEmptyObjectOrNull {
        putIfNotBlank("preUpdateJs", r.preUpdateJs)
        putIfNotBlank("chapterList", r.chapterList)
        putIfNotBlank("chapterName", r.chapterName)
        putIfNotBlank("chapterUrl", r.chapterUrl)
        putIfNotBlank("isVolume", r.isVolume)
        putIfNotBlank("updateTime", r.updateTime)
        putIfNotBlank("isVip", r.isVip)
        putIfNotBlank("isPay", r.isPay)
        putIfNotBlank("nextTocUrl", r.nextTocUrl)
    }

    private fun contentRuleToJson(r: ContentRule): JsonObject? = nonEmptyObjectOrNull {
        putIfNotBlank("content", r.content)
        putIfNotBlank("title", r.title)
        putIfNotBlank("nextContentUrl", r.nextContentUrl)
        putIfNotBlank("webJs", r.webJs)
        putIfNotBlank("sourceRegex", r.sourceRegex)
        putIfNotBlank("replaceRegex", r.replaceRegex)
        putIfNotBlank("imageStyle", r.imageStyle)
        putIfNotBlank("imageDecode", r.imageDecode)
        putIfNotBlank("payAction", r.payAction)
        putIfNotBlank("subContent", r.subContent)
        putIfNotBlank("musicCover", r.musicCover)
        putIfNotBlank("shouldOverrideUrlLoading", r.shouldOverrideUrlLoading)
    }

    private fun reviewRuleToJson(r: ReviewRule): JsonObject? = nonEmptyObjectOrNull {
        putIfNotBlank("reviewUrl", r.reviewUrl)
        putIfNotBlank("reviewList", r.reviewList)
        putIfNotBlank("reviewCountRule", r.reviewCountRule)
        putIfNotBlank("totalCountRule", r.totalCountRule)
        putIfNotBlank("hasMoreRule", r.hasMoreRule)
        putIfNotBlank("reviewIdRule", r.reviewIdRule)
        putIfNotBlank("avatarRule", r.avatarRule)
        putIfNotBlank("nameRule", r.nameRule)
        putIfNotBlank("contentRule", r.contentRule)
        putIfNotBlank("postTimeRule", r.postTimeRule)
        putIfNotBlank("extraRule", r.extraRule)
        putIfNotBlank("imagesRule", r.imagesRule)
        putIfNotBlank("voteUpCountRule", r.voteUpCountRule)
        putIfNotBlank("voteUpSelectedRule", r.voteUpSelectedRule)
        putIfNotBlank("voteDownSelectedRule", r.voteDownSelectedRule)
        putIfNotBlank("replyCountRule", r.replyCountRule)
        putIfNotBlank("replyListUrl", r.replyListUrl)
        putIfNotBlank("voteUpRule", r.voteUpRule)
        putIfNotBlank("voteDownRule", r.voteDownRule)
        putIfNotBlank("replyRule", r.replyRule)
        putIfNotBlank("deleteRule", r.deleteRule)
    }
}
