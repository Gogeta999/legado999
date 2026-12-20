package io.legado.app.help.ai

import io.legado.app.utils.parseToJsonElementLenient
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.rule.SearchRule
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiHtmlSlimmerTest {

    @Test
    fun `移除脚本样式 SVG 注释与 base64 并保留关键 DOM 与 meta 标签`() {
        val html = """
            <!doctype html>
            <html>
              <head>
                <meta property="og:novel:author" content="天蚕土豆" />
                <style>.ad { display: none; }</style>
                <script type="text/javascript">window.__BIG__ = "${"x".repeat(500)}";</script>
              </head>
              <body>
                <!-- noisy comment -->
                <svg viewBox="0 0 100 100"><path d="M0 0 L10 10"/></svg>
                <noscript>enable js</noscript>
                <div id="result-list" class="book-list">
                  <a href="/book/123" class="title">斗破苍穹</a>
                  <img src="data:image/png;base64,${"A".repeat(200)}" />
                </div>
              </body>
            </html>
        """.trimIndent()

        val slimmed = AiHtmlSlimmer.slimHtml(html)

        assertFalse(slimmed.contains("<script"))
        assertFalse(slimmed.contains("window.__BIG__"))
        assertFalse(slimmed.contains("<style"))
        assertFalse(slimmed.contains("<svg"))
        assertFalse(slimmed.contains("<noscript"))
        assertFalse(slimmed.contains("noisy comment"))
        assertFalse(slimmed.contains("A".repeat(100)))

        assertTrue(slimmed.contains("""og:novel:author"""))
        assertTrue(slimmed.contains("""id="result-list""""))
        assertTrue(slimmed.contains("""class="book-list""""))
        assertTrue(slimmed.contains("""href="/book/123""""))
        assertTrue(slimmed.contains("斗破苍穹"))
    }

    @Test
    fun `超长 HTML 截断同时保留头部内容与底部分页结构`() {
        val middle = (1..400).joinToString("\n") { "<p>第${it}段正文内容示例填充文本</p>" }
        val html = """<div class="header">书名标题</div>$middle<div class="pager"><a href="/page/2">下一页</a></div>"""

        val slimmed = AiHtmlSlimmer.slimCapturedSource(html, maxChars = 800)

        assertTrue(slimmed.length <= 860)
        assertTrue(slimmed.contains("书名标题"))
        assertTrue(slimmed.contains("已省略"))
        assertTrue(slimmed.contains("下一页"))
    }

    @Test
    fun `大型 JSON 章节数组瘦身后仍保持有效 JSON 与顶层字段`() {
        val chapters = (1..200).joinToString(",") {
            """{"id":$it,"title":"第${it}章","url":"/ch/$it"}"""
        }
        val json = """{"code":0,"data":{"chapters":[$chapters],"nextPage":"/toc?p=2"}}"""

        val slimmed = AiHtmlSlimmer.slimCapturedSource(json, maxChars = 4_000)
        val parsed = parseToJsonElementLenient(slimmed).jsonObject
        val data = parsed["data"]!!.jsonObject
        val arr = data["chapters"]!!.jsonArray

        assertEquals("0", parsed["code"]!!.jsonPrimitive.content)
        assertEquals("/toc?p=2", data["nextPage"]!!.jsonPrimitive.content)
        // 4 条开头 + 1 条省略说明 + 1 条末尾 = 6 项
        assertEquals(6, arr.size)
        assertEquals("第1章", arr[0].jsonObject["title"]!!.jsonPrimitive.content)
        assertEquals("第200章", arr.last().jsonObject["title"]!!.jsonPrimitive.content)
    }

    @Test
    fun `多阶段抓取源码按预算分配且忽略空值`() {
        val sources = mapOf(
            AiCapturedSourceKeys.SEARCH to "<div class='s'>${"a".repeat(15_000)}</div>",
            AiCapturedSourceKeys.BOOK to "   ",
            AiCapturedSourceKeys.CONTENT to "<div id='c'>${"b".repeat(15_000)}</div>",
        )
        val result = AiHtmlSlimmer.slimCapturedSources(sources, totalMaxChars = 8_000)

        assertEquals(setOf(AiCapturedSourceKeys.SEARCH, AiCapturedSourceKeys.CONTENT), result.keys)
        assertTrue(result.values.sumOf { it.length } <= 8_500)
    }

    @Test
    fun `长视频搜索页保留中间卡片和播放器接口证据`() {
        val source = BookSource().apply {
            searchRule = SearchRule(bookList = "@css:.home-rows-videos-div .search-videos")
        }
        val html = "<html><head><title>影视站</title></head><body>" +
            "<nav>" + "navigation filler ".repeat(3_500) + "</nav>" +
            "<script>const player = {url: 'https://cdn.example.com/show.m3u8'};</script>" +
            "<div class='home-rows-videos-div'><a class='search-videos' href='/watch/7'>真实影片</a></div>" +
            "<aside>" + "other filler ".repeat(3_500) + "</aside>" +
            "<a href='/search?page=2'>下一页</a></body></html>"
        val result = AiHtmlSlimmer.slimCapturedSource(
            html, maxChars = 8_000,
            ruleHints = AiHtmlSlimmer.extractRuleHints(source, AiCapturedSourceKeys.SEARCH),
        )
        assertTrue(result.length <= 8_000)
        assertTrue(result.contains("href='/watch/7'"))
        assertTrue(result.contains("真实影片"))
        assertTrue(result.contains("show.m3u8"))
        assertTrue(result.contains("下一页"))
    }

    @Test
    fun `预算优先分配给最后抓到的大页面`() {
        val longPage = "<html><body>" + "<p>sample</p>".repeat(9_000) + "</body></html>"
        val result = AiHtmlSlimmer.slimCapturedSources(
            linkedMapOf(AiCapturedSourceKeys.SEARCH to "<html>ok</html>", AiCapturedSourceKeys.CONTENT to longPage),
            totalMaxChars = 48_000,
        )
        assertTrue(result.getValue(AiCapturedSourceKeys.CONTENT).length > 30_000)
        assertTrue(result.values.sumOf { it.length } <= 48_000)
    }

    @Test
    fun `调试日志截断保留尾部报错信息`() {
        val logs = (1..200).map { "12:00:00 正常日志行 $it " + "x".repeat(40) } +
            listOf("12:00:09 ERROR: 列表为空，规则 ruleSearch.bookList 未匹配到节点")
        val slim = AiHtmlSlimmer.slimDebugLogs(logs, maxChars = 1_000)

        assertTrue(slim.length <= 1_060)
        assertTrue(slim.contains("正常日志行 1"))
        assertTrue(slim.contains("ruleSearch.bookList 未匹配到节点"))
    }

    @Test
    fun `提取页面业务外链脚本清单并过滤通用库和埋点`() {
        val html = """
            <html>
              <head>
                <script src="https://cdn.example.com/js/jquery-3.6.0.min.js"></script>
                <script src="https://www.googletagmanager.com/gtag/js?id=G-123"></script>
                <script src="https://css122us.cdndm5.com/v202501/manhuaren/js/loadNewBookmarker.js"></script>
                <script src="/static/js/app-pager.js?v=2"></script>
              </head>
              <body><ul class="book-list"><li>测试漫画</li></ul></body>
            </html>
        """.trimIndent()

        val scripts = AiHtmlSlimmer.extractExternalScriptUrls(html)
        assertEquals(
            listOf(
                "https://css122us.cdndm5.com/v202501/manhuaren/js/loadNewBookmarker.js",
                "/static/js/app-pager.js?v=2",
            ),
            scripts,
        )

        val slimmed = AiHtmlSlimmer.slimCapturedSource(html, maxChars = 4_000)
        assertTrue(slimmed.contains("loadNewBookmarker.js"))
        assertTrue(slimmed.contains("/static/js/app-pager.js?v=2"))
        assertFalse(slimmed.contains("jquery-3.6.0"))
        assertFalse(slimmed.contains("googletagmanager"))

        val rawJs = "/* license banner */\nfunction loadMore(page) { return fetch('/dm5.ashx?action=getmorebookmarkers&page=' + page); }\n" +
            "var pad = '${"x".repeat(500)}';"
        val slimJs = AiHtmlSlimmer.slimScriptSource(rawJs, maxChars = 160)
        assertFalse(slimJs.contains("license banner"))
        assertTrue(slimJs.contains("getmorebookmarkers"))
        assertTrue(slimJs.length <= 220)
    }
}
