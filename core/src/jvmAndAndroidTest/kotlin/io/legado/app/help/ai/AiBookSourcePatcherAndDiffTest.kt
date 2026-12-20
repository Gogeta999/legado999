package io.legado.app.help.ai

import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.rule.ContentRule
import io.legado.app.data.entities.rule.SearchRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiBookSourcePatcherAndDiffTest {

    private fun sampleSource(): BookSource = BookSource(
        bookSourceUrl = "https://book.example.com",
        bookSourceName = "示例书源",
        bookSourceGroup = "小说",
        bookSourceType = 0,
        customOrder = 42,
        enabled = true,
        enableDangerousApi = false,
        lastUpdateTime = 1_700_000_000L,
        respondTime = 500L,
        weight = 10,
        searchUrl = "/search?q={{key}}",
    ).apply {
        searchRule = SearchRule(
            bookList = "class.old-list@tag.li",
            name = "tag.a@text",
            bookUrl = "tag.a@href",
        )
        contentRule = ContentRule(
            content = "id.chapter-content@html",
            replaceRegex = "##旧广告",
        )
    }

    @Test
    fun `支持解析 Markdown 代码块、思考标签和前后解释文本中的 JSON`() {
        val raw = """
            <think>先检查 searchUrl 里的 {{key}} 和 class.old-list</think>
            诊断完成，修改如下：
            ```json
            {
              "summary": "站点列表类名由 old-list 改为 result-item",
              "patch": {
                "ruleSearch": {
                  "bookList": "class.result-item@tag.li",
                  "author": "class.author@text",
                }
              }
            }
            ```
            请应用后重新调试。
        """.trimIndent()

        val parsed = AiBookSourcePatcher.parseAiResponse(raw)
        assertEquals("站点列表类名由 old-list 改为 result-item", parsed.summary)
        assertTrue("ruleSearch" in parsed.patch)
    }

    @Test
    fun `正文中出现无关大括号示例时仍能提取包含 patch 的真实 JSON 对象`() {
        val raw = """
            原书源的请求参数 {"method":"POST"} 没问题，真正需要改的是正文规则：
            {"summary":"更新正文选择器并支持 {{key}} 占位","patch":{"ruleContent":{"content":"id.real-body@html\n@js:result.replace('{a}','')"}}}
        """.trimIndent()

        val parsed = AiBookSourcePatcher.parseAiResponse(raw)
        assertTrue(parsed.summary.contains("更新正文选择器"))
        val outcome = AiBookSourcePatcher.applyPatch(sampleSource(), parsed.patch)
        assertEquals("id.real-body@html\n@js:result.replace('{a}','')", outcome.patchedSource.contentRule.content)
    }

    @Test
    fun `局部合并嵌套规则保留原未改子字段且绝不污染原对象`() {
        val original = sampleSource()
        val raw = """
            {
              "summary": "修复搜索列表与作者，清空旧净化规则，补充请求头",
              "patch": {
                "header": {"User-Agent": "Mozilla/5.0"},
                "ruleSearch": {
                  "bookList": "class.new-list@tag.li",
                  "author": "span.author@text"
                },
                "ruleContent": {
                  "replaceRegex": null,
                  "lrcRule": "class.lrc@text"
                }
              }
            }
        """.trimIndent()

        val parsed = AiBookSourcePatcher.parseAiResponse(raw)
        val outcome = AiBookSourcePatcher.applyPatch(original, parsed.patch)
        val patched = outcome.patchedSource

        // 原对象完全不变
        assertEquals("class.old-list@tag.li", original.searchRule.bookList)
        assertNull(original.searchRule.author)
        assertEquals("##旧广告", original.contentRule.replaceRegex)
        assertNull(original.header)

        // 合并后未提及的子字段保留
        assertEquals("class.new-list@tag.li", patched.searchRule.bookList)
        assertEquals("tag.a@text", patched.searchRule.name)
        assertEquals("tag.a@href", patched.searchRule.bookUrl)
        assertEquals("span.author@text", patched.searchRule.author)

        // header 对象转 JSON 字符串，replaceRegex 被清空，lrcRule 映射到 subContent
        assertEquals("""{"User-Agent":"Mozilla/5.0"}""", patched.header)
        assertEquals("id.chapter-content@html", patched.contentRule.content)
        assertNull(patched.contentRule.replaceRegex)
        assertEquals("class.lrc@text", patched.contentRule.subContent)
        assertTrue(outcome.warnings.isEmpty())

        // 验证字段级 Diff（顺序、类型、前后值）
        val diffs = AiBookSourceDiff.diff(original, patched)
        assertEquals(
            listOf(
                "header",
                "ruleSearch.bookList",
                "ruleSearch.author",
                "ruleContent.replaceRegex",
                "ruleContent.subContent",
            ),
            diffs.map { it.fieldPath },
        )
        assertEquals(AiDiffChangeType.ADDED, diffs[0].changeType)
        assertEquals(AiDiffChangeType.MODIFIED, diffs[1].changeType)
        assertEquals(AiDiffChangeType.ADDED, diffs[2].changeType)
        assertEquals(AiDiffChangeType.REMOVED, diffs[3].changeType)
        assertEquals(AiDiffChangeType.ADDED, diffs[4].changeType)
    }

    @Test
    fun `受保护字段、清空 URL 或名称、未知字段均安全忽略并产出告警`() {
        val original = sampleSource()
        val raw = """
            {
              "summary": "尝试越权与未知字段",
              "patch": {
                "bookSourceUrl": "",
                "bookSourceName": null,
                "customOrder": 999,
                "enabled": false,
                "enableDangerousApi": true,
                "lastUpdateTime": 1,
                "respondTime": 1,
                "weight": 999,
                "unknownTopField": "abc",
                "ruleSearch": "{\"bookList\":\"div.ok\",\"unknownNested\":\"x\"}"
              }
            }
        """.trimIndent()

        val parsed = AiBookSourcePatcher.parseAiResponse(raw)
        val outcome = AiBookSourcePatcher.applyPatch(original, parsed.patch)
        val patched = outcome.patchedSource

        // 受保护字段全部原样保留
        assertEquals("https://book.example.com", patched.bookSourceUrl)
        assertEquals("示例书源", patched.bookSourceName)
        assertEquals(42, patched.customOrder)
        assertTrue(patched.enabled)
        assertEquals(false, patched.enableDangerousApi)
        assertEquals(1_700_000_000L, patched.lastUpdateTime)
        assertEquals(500L, patched.respondTime)
        assertEquals(10, patched.weight)

        // 字符串形态的 ruleSearch 也能正常合并
        assertEquals("div.ok", patched.searchRule.bookList)
        assertEquals("tag.a@text", patched.searchRule.name)
        assertTrue(outcome.warnings.size >= 8)

        val diffs = AiBookSourceDiff.diff(original, patched)
        assertEquals(listOf("ruleSearch.bookList"), diffs.map { it.fieldPath })
    }

    @Test
    fun `空字符串与 null 等价不产生幽灵 Diff`() {
        val a = BookSource(
            bookSourceUrl = "https://a.test",
            bookSourceName = "A",
            bookSourceGroup = null,
            searchUrl = "",
        )
        val b = a.copy(bookSourceGroup = "", searchUrl = null)
        assertTrue(AiBookSourceDiff.diff(a, b).isEmpty())
    }

    @Test
    fun `serializeSourceForPrompt 展开嵌套规则对象而非双重转义`() {
        val json = AiBookSourcePatcher.serializeSourceForPrompt(sampleSource())
        assertTrue(json.contains("\"ruleSearch\": {"))
        assertFalse(json.contains("\\\"bookList\\\""))
        assertFalse(json.contains("customOrder"))
    }
}
