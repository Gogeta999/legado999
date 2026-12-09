// Copyright The Mihon Authors. Apache-2.0.
@file:Suppress("PropertyName")

package eu.kanade.tachiyomi.source.model

import kotlinx.serialization.json.JsonObject

class SChapterImpl : SChapter {

    // 不用 lateinit: Release 包 ProGuard 移除了 throwUninitializedPropertyAccessException,
    // 未赋值 lateinit 属性在扩展读取时会静默返回 null 触发 NPE, 默认空串保证非空契约。
    override var url: String = ""

    override var name: String = ""

    override var chapter_number: Float = -1f

    override var scanlator: String? = null

    override var date_upload: Long = 0

    override var memo: JsonObject = JsonObject(emptyMap())
}
