package io.legado.app.help.ai

import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookSource
import io.legado.app.model.Debug
import io.legado.app.model.webBook.ExploreOptionSelection
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

enum class AiVerificationStatus { PASSED, FAILED, UNAVAILABLE }

data class AiSourceVerification(
    val status: AiVerificationStatus,
    val logs: List<String> = emptyList(),
    val capturedSources: Map<String, String> = emptyMap(),
)

/** 在草稿上执行与普通书源调试相同的链路，收集真实响应，直到终态或用户取消。 */
suspend fun verifyAiSource(
    source: BookSource,
    key: String,
    selections: Map<String, ExploreOptionSelection>? = null,
    tags: List<String?>? = null,
): AiSourceVerification = verifyAiSource(source, AiSourceDebugTarget(key, selections, tags))

suspend fun verifyAiSource(source: BookSource, target: AiSourceDebugTarget): AiSourceVerification {
    return if (target.isList) {
        verifyAiListSource(source, target) { book ->
            verifyAiDebugTarget(source, book.bookUrl, initialBook = book.toBook())
        }
    } else {
        verifyAiDebugTarget(source, target.key, target.selections, target.tags)
    }
}

private suspend fun verifyAiDebugTarget(
    source: BookSource,
    key: String,
    selections: Map<String, ExploreOptionSelection>? = null,
    tags: List<String?>? = null,
    initialBook: Book? = null,
): AiSourceVerification = coroutineScope {
    if (key.isBlank()) return@coroutineScope AiSourceVerification(AiVerificationStatus.UNAVAILABLE)
    val result = CompletableDeferred<AiSourceVerification>()
    val lock = SynchronizedObject()
    val logs = mutableListOf<String>()
    val pages = linkedMapOf<String, String>()
    val requestId = Debug.newDebugRequestId()
    val callback = object : Debug.Callback {
        override fun printLog(state: Int, msg: String) {
            synchronized(lock) {
                val pageKey = when (state) {
                    10 -> AiCapturedSourceKeys.SEARCH
                    20 -> AiCapturedSourceKeys.BOOK
                    30 -> AiCapturedSourceKeys.TOC
                    40 -> AiCapturedSourceKeys.CONTENT
                    50 -> AiCapturedSourceKeys.REVIEW
                    else -> null
                }
                if (pageKey != null) pages[pageKey] = msg else logs.add(msg)
                if (state == -1 || state == 1000) {
                    val optionalRuleFailed = logs.any { "段评解析出错" in it || "段评回复解析出错" in it }
                    val status = if (state == 1000 && !optionalRuleFailed) AiVerificationStatus.PASSED else AiVerificationStatus.FAILED
                    result.complete(AiSourceVerification(status, logs.toList(), pages.toMap()))
                }
            }
        }
    }
    try {
        val started = Debug.startDebug(this, source, key, selections, requestId, callback, tags, initialBook)
        if (started == 0L) return@coroutineScope AiSourceVerification(AiVerificationStatus.UNAVAILABLE)
        withTimeoutOrNull(120_000) { result.await() } ?: synchronized(lock) {
            AiSourceVerification(AiVerificationStatus.UNAVAILABLE, logs.toList() + "调试等待超时", pages.toMap())
        }
    } finally {
        Debug.cancelDebug(destroy = true, requestId = requestId)
    }
}
