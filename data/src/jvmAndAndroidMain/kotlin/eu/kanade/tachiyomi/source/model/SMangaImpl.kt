// Copyright The Mihon Authors. Apache-2.0.
@file:Suppress("PropertyName")

package eu.kanade.tachiyomi.source.model

import kotlinx.serialization.json.JsonObject

class SMangaImpl : SManga {

    // 默认空串代替 lateinit, 避免 Release 包 R8 裁除 throwUninitializedPropertyAccessException 后返回 null
    override var url: String = ""

    override var title: String = ""

    override var thumbnail_url: String? = null

    override var artist: String? = null

    override var author: String? = null

    override var status: Int = 0

    override var description: String? = null

    override var genre: String? = null

    override var update_strategy: UpdateStrategy = UpdateStrategy.ALWAYS_UPDATE

    override var memo: JsonObject = JsonObject(emptyMap())

    override var initialized: Boolean = false
}
