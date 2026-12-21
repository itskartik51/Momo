package com.personal.momo.UI_Screens.Chat

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.LruCache
import android.view.View
import android.widget.ImageView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

internal object AnimatedEmojiCache {
    const val MAX_CONCURRENT_ANIMATIONS = 4

    private const val NOTO_BASE_URL = "https://fonts.gstatic.com/s/e/notoemoji/latest"
    private const val CACHE_FOLDER_NAME = "animated_emojis"
    private const val MISSING_PREFS_NAME = "momo_animated_emoji_missing"
    private const val MISSING_TTL_MS = 7L * 24L * 60L * 60L * 1000L
    private const val MAX_DISK_CACHE_BYTES = 18L * 1024L * 1024L
    private const val TRIM_TARGET_DISK_BYTES = 14L * 1024L * 1024L
    private const val MAX_SINGLE_FILE_BYTES = 2 * 1024 * 1024
    private const val MAX_RAM_ENTRIES = 10

    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadSemaphore = Semaphore(2)
    private val inFlightDownloads = ConcurrentHashMap<String, Deferred<ByteArray?>>()
    private val ramBytesCache = LruCache<String, ByteArray>(MAX_RAM_ENTRIES)

    private val missingCache = ConcurrentHashMap<String, Long>()
    @Volatile
    private var isMissingLoaded = false

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    fun trimMemory() {
        ramBytesCache.evictAll()
    }

    fun canPlayAnimatedEmoji(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        val animScale = try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
        } catch (_: Throwable) {
            1f
        }
        if (animScale <= 0f) return false

        val isPowerSave = try {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isPowerSaveMode == true
        } catch (_: Throwable) {
            false
        }
        return !isPowerSave
    }

    fun toNotoCodepointKey(rawEmoji: String): String? {
        val trimmed = rawEmoji.trim()
        if (trimmed.isEmpty()) return null

        val parts = ArrayList<String>(6)
        var i = 0
        val len = trimmed.length
        while (i < len) {
            val cp = trimmed.codePointAt(i)
            i += Character.charCount(cp)
            if (Character.isWhitespace(cp)) continue
            if (cp == 0xFE0F || cp == 0xFE0E) continue
            parts.add(Integer.toHexString(cp).lowercase(Locale.ROOT))
            if (parts.size > 12) return null
        }

        if (parts.isEmpty()) return null
        return parts.joinToString("_")
    }

    suspend fun getOrFetchEmojiBytes(context: Context, rawEmoji: String): ByteArray? {
        val key = toNotoCodepointKey(rawEmoji) ?: return null
        ramBytesCache.get(key)?.let { return it }

        val appContext = context.applicationContext
        if (isKnownMissing(appContext, key)) return null

        val diskBytes = withContext(Dispatchers.IO) {
            readFromDiskCache(appContext, key)
        }
        if (diskBytes != null) {
            ramBytesCache.put(key, diskBytes)
            return diskBytes
        }

        val deferred = inFlightDownloads.computeIfAbsent(key) {
            downloadScope.async {
                try {
                    downloadSemaphore.withPermit {
                        fetchAndSaveFromNetwork(appContext, key)
                    }
                } finally {
                    inFlightDownloads.remove(key)
                }
            }
        }

        val fetched = try {
            deferred.await()
        } catch (_: Throwable) {
            null
        }
        if (fetched != null) {
            ramBytesCache.put(key, fetched)
        }
        return fetched
    }

    suspend fun decodeAnimatedDrawable(bytes: ByteArray, targetSizePx: Int): Drawable? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return withContext(Dispatchers.IO) {
            try {
                val safeSize = targetSizePx.coerceIn(96, 256)
                val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
                val decoded = ImageDecoder.decodeDrawable(source) { decoder, _, _ ->
                    decoder.setTargetSize(safeSize, safeSize)
                }
                if (decoded is AnimatedImageDrawable) {
                    decoded.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                    decoded
                } else {
                    null
                }
            } catch (_: Throwable) {
                null
            }
        }
    }

    fun startIfAnimated(drawable: Drawable?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && drawable is AnimatedImageDrawable) {
            if (!drawable.isRunning) {
                drawable.start()
            }
        }
    }

    fun stopIfAnimated(drawable: Drawable?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && drawable is AnimatedImageDrawable) {
            if (drawable.isRunning) {
                drawable.stop()
            }
        }
    }

    private fun getCacheDir(context: Context): File {
        return File(context.cacheDir, CACHE_FOLDER_NAME).apply {
            if (!exists()) mkdirs()
        }
    }

    private fun readFromDiskCache(context: Context, key: String): ByteArray? {
        return try {
            val file = File(getCacheDir(context), "$key.webp")
            if (!file.exists() || file.length() <= 12L) return null
            val bytes = file.readBytes()
            if (!isValidWebpBytes(bytes)) {
                runCatching { file.delete() }
                return null
            }
            runCatching { file.setLastModified(System.currentTimeMillis()) }
            bytes
        } catch (_: Throwable) {
            null
        }
    }

    private fun fetchAndSaveFromNetwork(context: Context, key: String): ByteArray? {
        readFromDiskCache(context, key)?.let { return it }
        if (isKnownMissing(context, key)) return null

        val url = "$NOTO_BASE_URL/$key/512.webp"
        return try {
            val request = Request.Builder()
                .url(url)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                when {
                    response.code == 404 || response.code == 410 -> {
                        markMissing(context, key)
                        null
                    }
                    response.isSuccessful -> {
                        val bytes = response.body?.bytes() ?: return null
                        if (bytes.size !in 32..MAX_SINGLE_FILE_BYTES || !isValidWebpBytes(bytes)) {
                            return null
                        }
                        writeToDiskCacheAtomic(context, key, bytes)
                        bytes
                    }
                    else -> null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeToDiskCacheAtomic(context: Context, key: String, bytes: ByteArray) {
        try {
            val dir = getCacheDir(context)
            val target = File(dir, "$key.webp")
            val temp = File(dir, "$key.webp.tmp")
            temp.writeBytes(bytes)
            if (target.exists()) {
                target.delete()
            }
            if (!temp.renameTo(target)) {
                target.writeBytes(bytes)
                runCatching { temp.delete() }
            }
            trimDiskCacheIfNeeded(dir)
        } catch (_: Throwable) {}
    }

    private fun trimDiskCacheIfNeeded(dir: File) {
        try {
            val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".webp") } ?: return
            var totalBytes = files.sumOf { it.length() }
            if (totalBytes <= MAX_DISK_CACHE_BYTES) return

            val oldestFirst = files.sortedBy { it.lastModified() }
            for (file in oldestFirst) {
                if (totalBytes <= TRIM_TARGET_DISK_BYTES) break
                val len = file.length()
                if (file.delete()) {
                    totalBytes -= len
                }
            }
        } catch (_: Throwable) {}
    }

    private fun ensureMissingCacheLoaded(context: Context) {
        if (isMissingLoaded) return
        synchronized(this) {
            if (isMissingLoaded) return
            try {
                val sp = context.getSharedPreferences(MISSING_PREFS_NAME, Context.MODE_PRIVATE)
                val now = System.currentTimeMillis()
                val expiredKeys = mutableListOf<String>()
                for ((k, v) in sp.all) {
                    val ts = (v as? Long) ?: continue
                    if (now - ts < MISSING_TTL_MS) {
                        missingCache[k] = ts
                    } else {
                        expiredKeys.add(k)
                    }
                }
                if (expiredKeys.isNotEmpty()) {
                    val editor = sp.edit()
                    expiredKeys.forEach { editor.remove(it) }
                    editor.apply()
                }
            } catch (_: Throwable) {}
            isMissingLoaded = true
        }
    }

    private fun isKnownMissing(context: Context, key: String): Boolean {
        ensureMissingCacheLoaded(context)
        val ts = missingCache[key] ?: return false
        val isStillValid = (System.currentTimeMillis() - ts) < MISSING_TTL_MS
        if (!isStillValid) {
            missingCache.remove(key)
            try {
                context.getSharedPreferences(MISSING_PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .remove(key)
                    .apply()
            } catch (_: Throwable) {}
        }
        return isStillValid
    }

    private fun markMissing(context: Context, key: String) {
        ensureMissingCacheLoaded(context)
        val now = System.currentTimeMillis()
        missingCache[key] = now
        try {
            context.getSharedPreferences(MISSING_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(key, now)
                .apply()
        } catch (_: Throwable) {}
    }

    private fun isValidWebpBytes(bytes: ByteArray): Boolean {
        return bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
    }
}

@Composable
internal fun SingleAnimatedEmojiView(
    emoji: String,
    isPlayAllowed: Boolean,
    isScrollSettled: Boolean,
    fallbackFontSize: TextUnit,
    fallbackLineHeight: TextUnit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current

    val boxSizeDp = with(density) { fallbackLineHeight.toDp() }
    val targetDecodePx = with(density) { boxSizeDp.roundToPx() }.coerceIn(96, 256)
    val canAnimate = remember(context) { AnimatedEmojiCache.canPlayAnimatedEmoji(context) }

    var animatedDrawable by remember(emoji) { mutableStateOf<Drawable?>(null) }
    var loadAttempted by remember(emoji) { mutableStateOf(false) }

    LaunchedEffect(emoji, isPlayAllowed, isScrollSettled, canAnimate) {
        if (!canAnimate || animatedDrawable != null || loadAttempted) return@LaunchedEffect
        if (!isPlayAllowed || !isScrollSettled) return@LaunchedEffect

        val bytes = AnimatedEmojiCache.getOrFetchEmojiBytes(context, emoji)
        loadAttempted = true
        if (bytes != null) {
            val decoded = AnimatedEmojiCache.decodeAnimatedDrawable(bytes, targetDecodePx)
            if (decoded != null) {
                animatedDrawable = decoded
            }
        }
    }

    LaunchedEffect(animatedDrawable, isPlayAllowed) {
        val drawable = animatedDrawable ?: return@LaunchedEffect
        if (isPlayAllowed) {
            AnimatedEmojiCache.startIfAnimated(drawable)
        } else {
            AnimatedEmojiCache.stopIfAnimated(drawable)
        }
    }

    DisposableEffect(animatedDrawable) {
        val drawable = animatedDrawable
        onDispose {
            AnimatedEmojiCache.stopIfAnimated(drawable)
        }
    }

    Box(
        modifier = modifier.defaultMinSize(minWidth = boxSizeDp, minHeight = boxSizeDp),
        contentAlignment = Alignment.Center
    ) {
        val activeDrawable = animatedDrawable
        if (canAnimate && activeDrawable != null) {
            AndroidView(
                modifier = Modifier.size(boxSizeDp),
                factory = { ctx ->
                    ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        isClickable = false
                        isFocusable = false
                        isLongClickable = false
                        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                            override fun onViewAttachedToWindow(v: View) {}
                            override fun onViewDetachedFromWindow(v: View) {
                                AnimatedEmojiCache.stopIfAnimated((v as? ImageView)?.drawable)
                            }
                        })
                    }
                },
                update = { imageView ->
                    if (imageView.drawable !== activeDrawable) {
                        AnimatedEmojiCache.stopIfAnimated(imageView.drawable)
                        imageView.setImageDrawable(activeDrawable)
                    }
                    if (isPlayAllowed) {
                        AnimatedEmojiCache.startIfAnimated(activeDrawable)
                    } else {
                        AnimatedEmojiCache.stopIfAnimated(activeDrawable)
                    }
                },
                onRelease = { imageView ->
                    AnimatedEmojiCache.stopIfAnimated(imageView.drawable)
                    imageView.setImageDrawable(null)
                }
            )
        } else {
            Text(
                text = emoji,
                fontSize = fallbackFontSize,
                lineHeight = fallbackLineHeight,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                )
            )
        }
    }
}
