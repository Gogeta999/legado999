package io.legado.app.ui.book.search

import io.legado.app.data.entities.BookSource
import io.legado.app.help.config.PreferenceProviders
import io.legado.app.model.webBook.SearchErrorKind
import io.legado.app.utils.decodeStringMapOrNull
import io.legado.app.utils.encodeStringMap
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** 单源搜索失败记录 (用于一轮搜索结束后的统一结算与断网保护判定)。 */
data class RecordedSourceFailure(
    val sourceUrl: String,
    val source: BookSource?,
    val error: Throwable,
    val kind: SearchErrorKind,
)

/** 一轮搜索的结算产出。 */
data class RoundHealthSettlement(
    /** 连续失败达到阈值且通过断网保护、需要自动禁用的书源列表。 */
    val toDisable: List<RecordedSourceFailure>,
    /** 连续触发「需要登录」达到阈值、需要向用户提示登录的书源列表。 */
    val promptLogin: List<RecordedSourceFailure>,
    /** 本轮是否命中了断网保护 (因此跳过了失败计数与自动禁用)。 */
    val offlineProtected: Boolean,
)

/**
 * 进程级书源搜索健康度追踪器 (跨平台 commonMain)。
 *
 * 维护每个书源的「连续搜索失败次数」与「连续需要登录次数」:
 * - 任何一次搜索成功 (含返回 0 条结果的正常响应) 都会立即清零两项计数;
 * - 需要登录的书源绝不计入普通失败、绝不自动禁用; 连续触发 [LOGIN_PROMPT_THRESHOLD] 次后提示登录;
 * - 普通失败受断网保护约束: 仅在确认并非整机断网/无网时才累计, 连续失败 [FAILURE_DISABLE_THRESHOLD]
 *   次后自动禁用并加入 [SEARCH_FAILED_GROUP] 分组。
 */
object SearchSourceHealthTracker {

    /** 自动禁用后追加的书源分组名，方便在书源管理中筛选与恢复。 */
    const val SEARCH_FAILED_GROUP = "搜索失败"

    /** 连续搜索失败达到此次数后自动禁用。 */
    const val FAILURE_DISABLE_THRESHOLD = 2

    /** 连续检测到「需要登录」达到此次数后弹出登录提示。 */
    const val LOGIN_PROMPT_THRESHOLD = 2

    private const val PREF_FAIL_COUNTS_KEY = "search_source_fail_counts_v1"
    private const val PREF_LOGIN_COUNTS_KEY = "search_source_login_counts_v1"

    private val lock = SynchronizedObject()
    private var loadedFromPrefs = false
    private val consecutiveFailures = HashMap<String, Int>()
    private val consecutiveLoginRequired = HashMap<String, Int>()

    private fun ensureLoadedLocked() {
        if (loadedFromPrefs) return
        loadedFromPrefs = true
        runCatching {
            val prefs = PreferenceProviders.get()
            decodeStringMapOrNull(prefs.getStringOrNull(PREF_FAIL_COUNTS_KEY))?.forEach { (url, v) ->
                val count = v.toIntOrNull()
                if (count != null && count > 0) consecutiveFailures[url] = count
            }
            decodeStringMapOrNull(prefs.getStringOrNull(PREF_LOGIN_COUNTS_KEY))?.forEach { (url, v) ->
                val count = v.toIntOrNull()
                if (count != null && count > 0) consecutiveLoginRequired[url] = count
            }
        }
    }

    private fun persistLocked() {
        runCatching {
            val prefs = PreferenceProviders.get()
            if (consecutiveFailures.isEmpty()) {
                prefs.putString(PREF_FAIL_COUNTS_KEY, null)
            } else {
                prefs.putString(
                    PREF_FAIL_COUNTS_KEY,
                    encodeStringMap(consecutiveFailures.mapValues { it.value.toString() }),
                )
            }
            if (consecutiveLoginRequired.isEmpty()) {
                prefs.putString(PREF_LOGIN_COUNTS_KEY, null)
            } else {
                prefs.putString(
                    PREF_LOGIN_COUNTS_KEY,
                    encodeStringMap(consecutiveLoginRequired.mapValues { it.value.toString() }),
                )
            }
        }
    }

    /** 记录某书源本次搜索成功，清零连续失败和登录计数。 */
    fun recordSuccess(sourceUrl: String) {
        synchronized(lock) {
            ensureLoadedLocked()
            val removedFail = consecutiveFailures.remove(sourceUrl) != null
            val removedLogin = consecutiveLoginRequired.remove(sourceUrl) != null
            if (removedFail || removedLogin) {
                persistLocked()
            }
        }
    }

    /** 手动重置某书源计数 (例如用户完成登录后)。 */
    fun resetSource(sourceUrl: String) {
        recordSuccess(sourceUrl)
    }

    /**
     * 结算一轮搜索中记录的失败项。
     *
     * @param totalSources 本轮参与搜索的书源总数
     * @param succeededCount 本轮至少成功返回一次响应的书源数 (含 0 条结果)
     * @param failures 本轮按源去重后的失败列表
     * @param roundCompleted true = 本轮自然跑完 (onSearchFinish); false = 被中途停止/新搜索打断
     * @param networkAvailable 平台网络可用性检查结果
     * @param autoDisableEnabled 用户是否在「其他设置」中开启了失败自动禁用
     */
    fun settleRound(
        totalSources: Int,
        succeededCount: Int,
        failures: List<RecordedSourceFailure>,
        roundCompleted: Boolean,
        networkAvailable: Boolean,
        autoDisableEnabled: Boolean,
    ): RoundHealthSettlement {
        if (failures.isEmpty()) {
            return RoundHealthSettlement(
                toDisable = emptyList(),
                promptLogin = emptyList(),
                offlineProtected = false,
            )
        }

        val loginFailures = failures.filter { it.kind == SearchErrorKind.LOGIN_REQUIRED }
        val nonLoginFailures = failures.filter {
            it.kind == SearchErrorKind.PURE_NETWORK || it.kind == SearchErrorKind.SOURCE_FAILURE
        }

        // 断网保护判定:
        // 1. 系统明确无网 -> 保护
        // 2. 无任何非纯网络成功/服务端响应证据时:
        //    - 本轮中途被打断 -> 保护 (防止提前取消误伤)
        //    - 多源搜索 (≥2 个源) 全部为纯网络错误且 0 成功 -> 保护 (WiFi 无外网/VPN 断开等)
        val hasOnlineEvidence = succeededCount > 0 ||
            loginFailures.isNotEmpty() ||
            nonLoginFailures.any { it.kind == SearchErrorKind.SOURCE_FAILURE }

        val offlineProtected = nonLoginFailures.isNotEmpty() && (
            !networkAvailable ||
                (!hasOnlineEvidence && (!roundCompleted || totalSources >= 2 || nonLoginFailures.size >= 2))
            )

        val promptLogin = ArrayList<RecordedSourceFailure>()
        val toDisable = ArrayList<RecordedSourceFailure>()

        synchronized(lock) {
            ensureLoadedLocked()
            var changed = false
            for (failure in loginFailures) {
                if (consecutiveFailures.remove(failure.sourceUrl) != null) changed = true
                val count = (consecutiveLoginRequired[failure.sourceUrl] ?: 0) + 1
                consecutiveLoginRequired[failure.sourceUrl] = count
                changed = true
                if (count >= LOGIN_PROMPT_THRESHOLD) {
                    promptLogin.add(failure)
                }
            }

            if (!offlineProtected && autoDisableEnabled) {
                for (failure in nonLoginFailures) {
                    if (consecutiveLoginRequired.remove(failure.sourceUrl) != null) changed = true
                    val count = (consecutiveFailures[failure.sourceUrl] ?: 0) + 1
                    changed = true
                    if (count >= FAILURE_DISABLE_THRESHOLD) {
                        // 达到禁用阈值后清零计数: 用户日后手动重新启用时重新从 0 计起
                        consecutiveFailures.remove(failure.sourceUrl)
                        toDisable.add(failure)
                    } else {
                        consecutiveFailures[failure.sourceUrl] = count
                    }
                }
            }
            if (changed) {
                persistLocked()
            }
        }

        return RoundHealthSettlement(
            toDisable = toDisable,
            promptLogin = promptLogin,
            offlineProtected = offlineProtected,
        )
    }
}
