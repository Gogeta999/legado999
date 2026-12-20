package io.legado.app.model.webBook

import io.legado.app.model.analyzeRule.AnalyzeRuleCore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookListHasMoreRuleTest {

    @Test
    fun `hasMoreRule 兼容 JSONPath 与 CSS 规则`() {
        val jsonBody = """{"data":{"hasNext":true,"empty":false}}"""
        val jsonRule = AnalyzeRuleCore().setContent(jsonBody)
        val (jsonVal, jsonErr) = BookList.evalHasMoreRule(jsonRule, "$.data.hasNext", jsonBody)
        assertNull(jsonErr)
        assertTrue(WebBookRuleUtils.parseBoolean(jsonVal))

        val (jsonFalse, jsonFalseErr) = BookList.evalHasMoreRule(jsonRule, "$.data.empty", jsonBody)
        assertNull(jsonFalseErr)
        assertFalse(WebBookRuleUtils.parseBoolean(jsonFalse))

        val htmlBody = """<div class="pager"><a class="next" href="/p2">下一页</a></div>"""
        val htmlRule = AnalyzeRuleCore().setContent(htmlBody)
        val (cssVal, cssErr) = BookList.evalHasMoreRule(htmlRule, "@css:a.next@href", htmlBody)
        assertNull(cssErr)
        assertEquals("/p2", cssVal)
        assertTrue(WebBookRuleUtils.parseBoolean(cssVal))
    }

    @Test
    fun `hasMoreRule 剥离 at-js 与 script 标签前缀并在无 JS 引擎时返回可读错误`() {
        val body = "<html><body>next</body></html>"
        val rule = AnalyzeRuleCore().setContent(body)

        // 无注册 JS 引擎时不应崩溃，且应返回非空错误文案供调试日志记录（而非静默吞掉）
        val (res1, err1) = BookList.evalHasMoreRule(rule, "@js:\ntrue;", body)
        assertNull(res1)
        assertNotNull(err1)

        val (res2, err2) = BookList.evalHasMoreRule(rule, "<js>\ntrue;\n</js>", body)
        assertNull(res2)
        assertNotNull(err2)

        val (res3, err3) = BookList.evalHasMoreRule(rule, "var x = 1; x > 0;", body)
        assertNull(res3)
        assertNotNull(err3)
    }
}
