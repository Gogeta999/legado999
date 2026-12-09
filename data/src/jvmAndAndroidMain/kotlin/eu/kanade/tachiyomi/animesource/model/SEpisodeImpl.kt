// Copyright The Aniyomi Contributors. Apache-2.0.
@file:Suppress("PropertyName")

package eu.kanade.tachiyomi.animesource.model

import kotlinx.serialization.json.JsonObject

class SEpisodeImpl : SEpisode {

    // 默认空串代替 lateinit, 避免 Release 包 R8 裁除 throwUninitializedPropertyAccessException 后返回 null
    override var url: String = ""

    override var name: String = ""

    override var episode_number: Float = -1f

    override var date_upload: Long = 0

    override var fillermark: Boolean = false

    override var scanlator: String? = null

    override var summary: String? = null

    override var preview_url: String? = null

    override var memo: JsonObject = JsonObject(emptyMap())
}
