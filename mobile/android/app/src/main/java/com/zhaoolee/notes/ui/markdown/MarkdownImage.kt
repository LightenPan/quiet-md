package com.zhaoolee.notes.ui.markdown

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// 图片解析、加载与渲染，见 docs/design/android-markdown.md §3.5。
// LibraryImageResolver 为纯 JVM 实现，可单测；composable 只做展示。

interface MarkdownImageResolver {
    fun resolve(src: String): File?
}

class LibraryImageResolver(
    private val noteDir: File?,
    private val libraryRoot: File?
) : MarkdownImageResolver {

    private val resolveCache = ConcurrentHashMap<String, File?>()
    @Volatile
    private var nameIndex: Map<String, File>? = null

    override fun resolve(src: String): File? {
        resolveCache[src]?.let { return it }
        if (src.startsWith("http://", ignoreCase = true) || src.startsWith("https://", ignoreCase = true)) {
            return null
        }
        val decoded = percentDecode(src).removePrefix("./").replace('\\', '/')
        val found = findOnDisk(decoded)
        if (found != null) {
            resolveCache[src] = found
        }
        return found
    }

    private fun findOnDisk(rel: String): File? {
        if (rel.isBlank()) return null
        noteDir?.let { dir ->
            File(dir, rel).takeIf { it.isFile }?.let { return it }
        }
        libraryRoot?.let { root ->
            File(root, rel).takeIf { it.isFile }?.let { return it }
            val assets = File(root, ".assets")
            File(assets, File(rel).name).takeIf { it.isFile }?.let { return it }
            nameIndex()[File(rel).name]?.takeIf { it.isFile }?.let { return it }
        }
        return null
    }

    private fun nameIndex(): Map<String, File> {
        nameIndex?.let { return it }
        val root = libraryRoot ?: return emptyMap()
        val map = mutableMapOf<String, File>()
        collectFiles(root, map)
        nameIndex = map
        return map
    }

    private fun collectFiles(dir: File, out: MutableMap<String, File>) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                val name = child.name
                if (name == ".trash" || name == ".quiet" || name == ".git" || name == "thumbs") continue
                collectFiles(child, out)
            } else {
                out.putIfAbsent(child.name, child)
            }
        }
    }

    private fun percentDecode(s: String): String {
        if (!s.contains('%')) return s
        val bytes = ArrayList<Byte>()
        val out = StringBuilder()
        var i = 0
        fun flushBytes() {
            if (bytes.isNotEmpty()) {
                out.append(String(bytes.toByteArray(), Charsets.UTF_8))
                bytes.clear()
            }
        }
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val hex = s.substring(i + 1, i + 3)
                val value = hex.toIntOrNull(16)
                if (value != null) {
                    bytes.add(value.toByte())
                    i += 3
                    continue
                }
            }
            flushBytes()
            out.append(c)
            i++
        }
        flushBytes()
        return out.toString()
    }
}

private sealed interface ImageLoadState {
    data object Loading : ImageLoadState
    data object Missing : ImageLoadState
    data object Remote : ImageLoadState
    data class Loaded(val bitmap: ImageBitmap, val widthPx: Int, val heightPx: Int) : ImageLoadState
}

private data class CachedBitmap(val bitmap: ImageBitmap, val widthPx: Int, val heightPx: Int)

private val bitmapCache = object : LinkedHashMap<String, CachedBitmap>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedBitmap>?): Boolean = size > 24
}

// wiki 嵌入 `![[name.png|300]]` 的尺寸后缀：label 为纯数字时作为宽度 px。
internal fun wikiEmbedWidth(label: String?): Int? = label?.trim()?.toIntOrNull()

@Composable
fun MarkdownImage(
    src: String,
    alt: String,
    width: Int?,
    height: Int?,
    resolver: MarkdownImageResolver?,
    modifier: Modifier = Modifier
) {
    val isRemote = src.startsWith("http://", ignoreCase = true) || src.startsWith("https://", ignoreCase = true)
    val file = remember(src, resolver) { resolver?.resolve(src) }
    val state by produceState<ImageLoadState>(
        initialValue = when {
            isRemote -> ImageLoadState.Remote
            resolver == null || file == null -> ImageLoadState.Missing
            else -> ImageLoadState.Loading
        },
        key1 = src, key2 = file
    ) {
        if (isRemote || file == null) return@produceState
        val cached = synchronized(bitmapCache) { bitmapCache[file.absolutePath] }
        if (cached != null) {
            value = ImageLoadState.Loaded(cached.bitmap, cached.widthPx, cached.heightPx)
            return@produceState
        }
        val decoded = withContext(Dispatchers.IO) { decodeScaled(file) }
        if (decoded != null) {
            synchronized(bitmapCache) { bitmapCache[file.absolutePath] = decoded }
            value = ImageLoadState.Loaded(decoded.bitmap, decoded.widthPx, decoded.heightPx)
        } else {
            value = ImageLoadState.Missing
        }
    }

    when (val current = state) {
        is ImageLoadState.Loaded -> {
            Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                AdaptiveImage(current.bitmap, current.widthPx, current.heightPx, width, height, alt)
                if (alt.isNotBlank()) {
                    Text(
                        alt,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
        ImageLoadState.Loading -> Box(
            modifier
                .fillMaxWidth()
                .height(120.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        )
        ImageLoadState.Missing, ImageLoadState.Remote -> MissingImageRow(
            src = src,
            alt = alt,
            remote = current == ImageLoadState.Remote,
            modifier = modifier
        )
    }
}

// 自适应尺寸：无显式尺寸时按位图像素宽度显示，小图不放大、超过可用宽度的大图
// 等比缩到屏宽；wiki `|300` 等显式宽度以 dp 解释，超出屏宽时等比收窄。
@Composable
private fun AdaptiveImage(
    bitmap: ImageBitmap,
    widthPx: Int,
    heightPx: Int,
    width: Int?,
    height: Int?,
    alt: String
) {
    BoxWithConstraints {
        val maxWidthDp = maxWidth
        val aspect = widthPx.toFloat() / heightPx.toFloat().coerceAtLeast(1f)
        val naturalWidth = widthPx.dp
        val naturalHeight = heightPx.dp
        val targetWidth: Dp
        val targetHeight: Dp
        when {
            width != null && height != null -> {
                val scale = minOf(1f, maxWidthDp.value / width.toFloat().coerceAtLeast(1f))
                targetWidth = (width * scale).dp
                targetHeight = (height * scale).dp
            }
            width != null -> {
                targetWidth = min(width.dp, maxWidthDp)
                targetHeight = targetWidth / aspect
            }
            height != null -> {
                targetHeight = height.dp
                targetWidth = min((height * aspect).dp, maxWidthDp)
            }
            naturalWidth <= maxWidthDp -> {
                targetWidth = naturalWidth
                targetHeight = naturalHeight
            }
            else -> {
                targetWidth = maxWidthDp
                targetHeight = maxWidthDp / aspect
            }
        }
        Image(
            bitmap = bitmap,
            contentDescription = alt.ifBlank { null },
            modifier = Modifier
                .width(targetWidth)
                .height(targetHeight)
                .clip(RoundedCornerShape(6.dp)),
            contentScale = ContentScale.Fit
        )
    }
}

@Composable
private fun MissingImageRow(src: String, alt: String, remote: Boolean, modifier: Modifier) {
    val label = alt.ifBlank { File(src.replace('\\', '/')).name.ifBlank { "图片" } }
    val suffix = if (remote) "（网络图片未加载）" else "（缺失）"
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "🖼 $label$suffix",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun decodeScaled(file: File): CachedBitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 1600) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, options)?.asImageBitmap()
        bitmap?.let { CachedBitmap(it, bounds.outWidth, bounds.outHeight) }
    } catch (e: Exception) {
        null
    }
}
