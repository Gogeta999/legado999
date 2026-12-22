package io.legado.app.help.ai

import io.legado.app.data.entities.BookListPage
import io.legado.app.data.entities.SearchBook
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiListVerificationTest {
    private fun observation(ids: IntRange, body: String, more: Boolean = true, next: String? = null) =
        AiListPageObservation(
            BookListPage(ArrayList(ids.map { SearchBook(bookUrl = "https://source.test/work/$it") }), more, next),
            AiFetchedPage("https://source.test/list", body),
        )

    @Test
    fun `重复列表被识别为分页失败并保留后续响应`() = runBlocking {
        val result = verifyAiListPages(true, false, fetch = { page, _ ->
            observation(1..50, "response-$page")
        }, verifyEntry = { error("分页已失败") })
        assertEquals(AiVerificationStatus.FAILED, result.status)
        assertEquals("response-2", result.capturedSources[AiCapturedSourceKeys.listPage(2)])
        assertTrue(result.logs.any { it.contains("新增 0 条") })
        assertTrue(result.logs.last().contains("全部重复"))
    }

    @Test
    fun `非空 JSON 后续页解析为空属于规则失败`() = runBlocking {
        val json = """{"items":[{"UrlKey":"work/51","Title":"示例"}]}"""
        val result = verifyAiListPages(true, false, fetch = { page, _ ->
            if (page == 1) observation(1..50, "<html>first page</html>")
            else observation(1..0, json, false)
        }, verifyEntry = { error("分页已失败") })
        assertEquals(AiVerificationStatus.FAILED, result.status)
        assertEquals(json, result.capturedSources[AiCapturedSourceKeys.listPage(2)])
        assertTrue(result.logs.last().contains("响应格式"))
    }

    @Test
    fun `验证三页不同的作品并沿用实际下一页地址`() = runBlocking {
        val tested = mutableListOf<String>()
        val result = verifyAiListPages(false, false, fetch = { page, next ->
            if (page > 1) assertEquals("https://source.test/next/$page", next)
            val start = page * 10
            observation(start..start + 9, "response-$page", page < 3,
                "https://source.test/next/${page + 1}".takeIf { page < 3 })
        }, verifyEntry = { book ->
            tested.add(book.bookUrl)
            AiSourceVerification(AiVerificationStatus.PASSED, capturedSources = mapOf(AiCapturedSourceKeys.TOC to book.bookUrl))
        })
        assertEquals(AiVerificationStatus.PASSED, result.status)
        assertEquals(listOf(10, 20, 30).map { "https://source.test/work/$it" }, tested)
        assertEquals(tested.last(), result.capturedSources["tocSrcSample3"])
        assertTrue(result.logs.last().contains("30 条不同作品"))
    }

    @Test
    fun `显式提前结束时探测仍有新作品`() = runBlocking {
        val result = verifyAiListPages(true, true, fetch = { page, _ ->
            observation(page..page, "response-$page", false)
        }, verifyEntry = { error("分页已失败") })
        assertEquals(AiVerificationStatus.FAILED, result.status)
        assertTrue(result.logs.last().contains("分页结束条件错误"))
    }

    @Test
    fun `空链接导致整页合并到列表地址时能够发现`() = runBlocking {
        val result = verifyAiListPages(false, false, fetch = { _, _ ->
            AiListPageObservation(
                BookListPage(arrayListOf(SearchBook(bookUrl = "https://source.test/list")), true),
                AiFetchedPage("https://source.test/list", "<li>one</li><li>two</li>"),
                rawListCount = 2,
            )
        }, verifyEntry = { error("列表链接无效") })
        assertEquals(AiVerificationStatus.FAILED, result.status)
        assertTrue(result.logs.last().contains("跳转回列表"))
    }

    @Test
    fun `游标分页的最后一页没有下一页地址时正常完成`() = runBlocking {
        val result = verifyAiListPages(false, false, fetch = { page, _ ->
            assertTrue(page <= 2)
            observation(page..page, "response-$page", true,
                "https://source.test/next/2".takeIf { page == 1 })
        }, verifyEntry = { AiSourceVerification(AiVerificationStatus.PASSED) })
        assertEquals(AiVerificationStatus.PASSED, result.status)
    }

    @Test
    fun `实际列表内失效作品尝试同页其他样本`() = runBlocking {
        val result = verifyAiListPages(false, false, fetch = { _, _ ->
            observation(1..2, "<a href='/work/1'>first</a><a href='/work/2'>second</a>")
        }, verifyEntry = { book ->
            if (book.bookUrl.endsWith("/1")) AiSourceVerification(AiVerificationStatus.FAILED, listOf("HTTP 404"))
            else AiSourceVerification(AiVerificationStatus.PASSED)
        })
        assertEquals(AiVerificationStatus.PASSED, result.status)
        assertTrue(result.logs.any { it.contains("尝试同页") })
    }
}
