package io.legado.app.ui.bookshelf

import io.legado.app.data.entities.Book
import io.legado.app.help.book.isAudio
import io.legado.app.help.book.isImage
import io.legado.app.help.book.isRss
import io.legado.app.help.book.isVideo
import io.legado.app.ui.compose.platform.syncGetString

/** 书架使用的虚拟分组，不占用自定义分组的数据库位掩码。 */
internal enum class BookshelfContentGroup(val groupId: Long, private val nameKey: String) {
    Novel(-101, "book_type_novel"),
    Comic(-102, "book_type_comic"),
    Video(-103, "manga_extension_kind_video"),
    Audio(-104, "audio"),
    Other(-105, "other");

    val title: String get() = syncGetString(nameKey)

    companion object {
        fun fromGroupId(id: Long): BookshelfContentGroup? = entries.find { it.groupId == id }

        // 与打开作品时的路由优先级一致，旧记录包含多个类型位时也只归到一栏。
        fun of(book: Book): BookshelfContentGroup = when {
            book.isAudio -> Audio
            book.isVideo -> Video
            book.isImage -> Comic
            book.isRss -> Other
            else -> Novel
        }
    }
}
