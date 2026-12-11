package io.legado.app.help.image

import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.request.Options
import io.legado.app.data.entities.BookChapter
import io.legado.app.help.book.BookImageStorageProviders
import io.legado.app.help.coroutine.IoDispatcher
import io.legado.app.model.manga.MangaModel
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

/**
 * Coil3 Fetcher: 把 [MangaModel] 经 [MangaImageBytesLoader] 取字节, 包成 [SourceFetchResult]。
 *
 * 放 nonOhosUiMain: android / desktop / iOS 三端共用 (鸿蒙无 coil3 变体, 走自绘链路直接调
 * [MangaImageBytesLoader])。注册在 `buildBookImageLoader` / `jvmBookImageLoader` /
 * `buildIosBookImageLoader` 的 ComponentRegistry 中。
 */
class MangaModelFetcher(
    private val model: MangaModel,
    // okio 的 FileSystem.SYSTEM 只在各平台源集有声明, common 里取 Coil 的 Options.fileSystem
    private val fileSystem: FileSystem,
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        // 磁盘缓存快路径: 仅读前 16 字节校验图片魔数，命中则直接交文件路径给 Coil3 流式解码，
        // 避免大长图整文件读入 ByteArray 再拷贝进 okio.Buffer() 的双重内存分配
        val cachedPath = withContext(IoDispatcher) {
            resolveValidCachedPath()
        }
        if (cachedPath != null) {
            return SourceFetchResult(
                source = ImageSource(file = cachedPath, fileSystem = fileSystem),
                mimeType = null,
                dataSource = DataSource.DISK,
            )
        }
        val bytes = MangaImageBytesLoader.load(
            model.url,
            model.book,
            model.bookSource,
            IoDispatcher,
        ) ?: return null
        return SourceFetchResult(
            source = ImageSource(Buffer().write(bytes), fileSystem),
            mimeType = null,
            dataSource = DataSource.NETWORK,
        )
    }

    private fun resolveValidCachedPath(): Path? {
        val chapter = BookChapter(url = model.url, bookUrl = model.book.bookUrl)
        val rawPath = BookImageStorageProviders.get()
            .getImagePath(model.book, chapter, model.url)
            ?: return null
        val path = rawPath.toPath()
        val header = runCatching {
            fileSystem.read(path) {
                val buf = ByteArray(16)
                var total = 0
                while (total < buf.size) {
                    val read = read(buf, total, buf.size - total)
                    if (read <= 0) break
                    total += read
                }
                if (total < 4) null else buf.copyOf(total)
            }
        }.getOrNull() ?: return null
        return path.takeIf { isKnownImageHeader(header) }
    }

    class Factory : Fetcher.Factory<MangaModel> {
        override fun create(
            data: MangaModel,
            options: Options,
            imageLoader: ImageLoader,
        ): Fetcher = MangaModelFetcher(data, options.fileSystem)
    }

    private companion object {
        private fun isKnownImageHeader(h: ByteArray): Boolean {
            // JPEG: FF D8 FF
            if (h.size >= 3 && h[0] == 0xFF.toByte() && h[1] == 0xD8.toByte() && h[2] == 0xFF.toByte()) {
                return true
            }
            // PNG: 89 50 4E 47
            if (h.size >= 4 && h[0] == 0x89.toByte() && h[1] == 0x50.toByte() && h[2] == 0x4E.toByte() && h[3] == 0x47.toByte()) {
                return true
            }
            // GIF: GIF8
            if (h.size >= 4 && h[0] == 0x47.toByte() && h[1] == 0x49.toByte() && h[2] == 0x46.toByte() && h[3] == 0x38.toByte()) {
                return true
            }
            // WebP: RIFF....WEBP
            if (h.size >= 12 &&
                h[0] == 0x52.toByte() && h[1] == 0x49.toByte() && h[2] == 0x46.toByte() && h[3] == 0x46.toByte() &&
                h[8] == 0x57.toByte() && h[9] == 0x45.toByte() && h[10] == 0x42.toByte() && h[11] == 0x50.toByte()
            ) {
                return true
            }
            // BMP: BM
            if (h.size >= 2 && h[0] == 0x42.toByte() && h[1] == 0x4D.toByte()) {
                return true
            }
            // HEIF / AVIF (ISOBMFF): ....ftyp
            if (h.size >= 8 && h[4] == 0x66.toByte() && h[5] == 0x74.toByte() && h[6] == 0x79.toByte() && h[7] == 0x70.toByte()) {
                return true
            }
            return false
        }
    }
}

/**
 * [MangaModel] 的内存缓存 Keyer: 按 url 稳定命中 (对齐原版 Glide `ObjectKey(model.url)`)。
 * 缺 Keyer 时 Coil3 内存缓存 key 无效, 预加载 (WRITE_ONLY) 结果无法被翻页请求命中。
 */
class MangaModelKeyer : Keyer<MangaModel> {
    override fun key(data: MangaModel, options: Options): String = data.url
}
