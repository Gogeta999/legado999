package io.legado.app.help.ai

import io.legado.app.data.entities.BookSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiTaskManagerTest {

    private val testConfig = AiApiConfig(
        baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        apiKey = "AIzaSyTaskManagerTestKey1234567890",
        model = "gemini-3.8-flash",
    )

    @After
    fun tearDown() {
        AiTaskManager.dismissTask()
    }

    @Test
    fun `后台修复任务收起为气泡后继续运行并产出可审阅结果`() = runBlocking {
        val client = OpenAiCompatClient { _, _, _, _ ->
            delay(40)
            AiHttpResponse(
                code = 200,
                body = """{"choices":[{"message":{"content":"{\"summary\":\"已修复搜索规则\",\"patch\":{\"searchUrl\":\"/s?k={{key}}\"}}"}}]}""",
            )
        }
        val service = AiBookSourceService(client = client, configLoader = { testConfig })
        val req = AiBookSourceFixRequest(
            bookSource = BookSource(bookSourceUrl = "https://bg.example.test", bookSourceName = "后台测试源"),
            mode = AiBookSourceFixMode.EDIT_ASSIST,
            userInstruction = "修改 searchUrl",
        )

        val taskId = AiTaskManager.startFixTask(
            request = req,
            origin = AiBackgroundTaskOrigin.EDIT,
            config = testConfig,
            service = service,
        )
        AiTaskManager.minimize()
        assertTrue(AiTaskManager.activeTask.value?.minimized == true)

        val finished = withTimeout(5_000L) {
            AiTaskManager.activeTask.first { it != null && it.id == taskId && !it.isRunning }!!
        }
        assertEquals(AiBackgroundTaskStatus.COMPLETED, finished.status)
        assertTrue(finished.minimized)
        assertNotNull(finished.fixResult)
        assertEquals("/s?k={{key}}", finished.fixResult?.patchedSource?.searchUrl)

        AiTaskManager.expandInOverlay()
        val expanded = AiTaskManager.activeTask.value!!
        assertFalse(expanded.minimized)
        assertTrue(expanded.overlayExpanded)

        AiTaskManager.dismissTask(taskId)
        assertNull(AiTaskManager.activeTask.value)
    }

    @Test
    fun `后台任务失败时保留结构化诊断信息并脱敏 API Key`() = runBlocking {
        val client = OpenAiCompatClient { _, _, _, _ ->
            throw RuntimeException("UnknownHostException: api.example.test key=${testConfig.apiKey}")
        }
        val service = AiBookSourceService(client = client, configLoader = { testConfig })
        val req = AiBookSourceFixRequest(
            bookSource = BookSource(bookSourceUrl = "https://fail.example.test", bookSourceName = "失败测试源"),
            mode = AiBookSourceFixMode.DEBUG_FIX,
        )

        val taskId = AiTaskManager.startFixTask(
            request = req,
            origin = AiBackgroundTaskOrigin.DEBUG,
            config = testConfig,
            service = service,
        )

        val failed = withTimeout(5_000L) {
            AiTaskManager.activeTask.first { it != null && it.id == taskId && !it.isRunning }!!
        }
        assertEquals(AiBackgroundTaskStatus.FAILED, failed.status)
        val diag = failed.errorDiagnostics
        assertNotNull(diag)
        assertEquals(AiErrorCategory.DNS_FAILED, diag!!.category)
        assertFalse(diag.summary.contains(testConfig.apiKey))
        assertFalse(diag.detail.contains(testConfig.apiKey))
        assertFalse(failed.errorMessage.orEmpty().contains(testConfig.apiKey))
    }
}
