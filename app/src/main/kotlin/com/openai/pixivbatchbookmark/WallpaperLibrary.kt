package com.openai.pixivbatchbookmark

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.system.Os
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.abs

internal data class WallpaperEntry(
    val key: String,
    val title: String,
    val color: Int,
    val appliedAt: Long = 0,
    val artworkId: String = "",
    val artist: String = "",
    val artistId: String = ""
) {
    /** Resolves the Pixiv artwork ID from explicit metadata or legacy `p-{id}-{page}` key. */
    val resolvedArtworkId: String
        get() {
            if (artworkId.isNotBlank()) return artworkId
            return PIXIV_KEY_ID.find(key)?.groupValues?.getOrNull(1).orEmpty()
        }

    val isBuiltIn: Boolean
        get() = key == WallpaperLibrary.AUTUMN.key || key == WallpaperLibrary.PINK.key

    companion object {
        private val PIXIV_KEY_ID = Regex("^p-([1-9][0-9]{0,11})-")
    }
}

internal class WallpaperLibrary(context: Context) {
    private val context = context.applicationContext
    private val folder = File(context.noBackupFilesDir, "wallpaper-library").apply { mkdirs() }
    private val storage = AtomicFile(File(folder, "library.json"))
    private data class State(val selected: String, val history: List<WallpaperEntry>)

    fun current(): WallpaperEntry = synchronized(lock) {
        val state = read()
        available(state).firstOrNull { it.key == state.selected } ?: PINK
    }

    fun history(): List<WallpaperEntry> = synchronized(lock) {
        read().history.filter(::exists)
    }

    fun decode(entry: WallpaperEntry): Bitmap? {
        return when (entry.key) {
            AUTUMN.key -> BitmapFactory.decodeResource(context.resources, R.drawable.wallpaper)
            PINK.key -> BitmapFactory.decodeResource(context.resources, R.drawable.wallpaper_pink)
            else -> BitmapFactory.decodeFile(image(entry.key).path)
        }
    }

    fun small(entry: WallpaperEntry): Bitmap? {
        val options = BitmapFactory.Options().apply { inSampleSize = 4 }
        return when (entry.key) {
            AUTUMN.key -> BitmapFactory.decodeResource(context.resources, R.drawable.wallpaper, options)
            PINK.key -> BitmapFactory.decodeResource(context.resources, R.drawable.wallpaper_pink, options)
            else -> BitmapFactory.decodeFile(image(entry.key).path, options)
        }
    }

    fun select(key: String): WallpaperEntry {
        val selected = synchronized(lock) {
            val state = read()
            val entry = available(state).firstOrNull { it.key == key } ?: throw IOException("这张壁纸已不在设备上。")
            record(state, entry)
        }
        notifyChanged()
        return selected
    }

    fun shuffle(savedOnly: Boolean): WallpaperEntry? {
        val selected = synchronized(lock) {
            val state = read()
            val saved = state.history.filter(::exists)
            if (savedOnly && saved.size < 2) return null
            val candidates = if (saved.size >= 2) saved else available(state)
            val next = candidates.filterNot { it.key == state.selected }.randomOrNull() ?: return null
            record(state, next)
        }
        notifyChanged()
        return selected
    }

    fun save(
        staged: File,
        key: String,
        title: String,
        color: Int,
        artworkId: String = "",
        artist: String = "",
        artistId: String = ""
    ): WallpaperEntry {
        require(KEY.matches(key))
        val selected = synchronized(lock) {
            val state = read()
            // New image names keep the existing selection intact on a partially completed save.
            val entry = if (fileFor(key).exists()) {
                val candidate = key + "-" + java.util.UUID.randomUUID().toString().take(8)
                WallpaperEntry(
                    key = candidate,
                    title = title.take(250),
                    color = color,
                    artworkId = artworkId.take(20),
                    artist = artist.take(120),
                    artistId = artistId.take(20)
                )
            } else {
                WallpaperEntry(
                    key = key,
                    title = title.take(250),
                    color = color,
                    artworkId = artworkId.take(20),
                    artist = artist.take(120),
                    artistId = artistId.take(20)
                )
            }
            val target = fileFor(entry.key)
            moveIntoLibrary(staged, target)
            try {
                record(state, entry)
            } catch (failure: IOException) {
                target.delete()
                throw failure
            }
        }
        notifyChanged()
        return selected
    }

    /** Removes a single wallpaper entry from local history and deletes its cached file if non-builtin. */
    fun remove(key: String): Boolean {
        val removed = synchronized(lock) {
            val state = read()
            val remaining = state.history.filterNot { it.key == key }
            if (remaining.size == state.history.size) return@synchronized false
            val nextSelected = if (state.selected == key) {
                remaining.firstOrNull(::exists)?.key ?: PINK.key
            } else {
                state.selected
            }
            write(State(nextSelected, remaining))
            if (key != PINK.key && key != AUTUMN.key) {
                fileFor(key).delete()
            }
            true
        }
        if (removed) notifyChanged()
        return removed
    }

    fun migrate(index: Int) {
        synchronized(lock) {
            if (storage.baseFile.exists()) return
            val legacy = File(context.noBackupFilesDir, "selected-pixiv-wallpaper.img")
            if (index == 2 && legacy.isFile) {
                val candidate = BitmapFactory.decodeFile(legacy.path)
                if (candidate != null) {
                    val color = WallpaperPalette.extract(candidate)
                    candidate.recycle()
                    val target = fileFor("legacy")
                    legacy.copyTo(target, overwrite = true)
                    record(State(PINK.key, emptyList()), WallpaperEntry("legacy", "原有 Pixiv 壁纸", color))
                    legacy.delete()
                    return
                }
            }
            val entry = if (index == 0) AUTUMN else PINK
            record(State(entry.key, emptyList()), entry)
        }
    }

    fun clear() {
        synchronized(lock) {
            write(State(PINK.key, emptyList()))
            folder.listFiles()?.filter { it.name.endsWith(".wallpaper") && KEY.matches(it.name.removeSuffix(".wallpaper")) }
                ?.forEach { it.delete() }
            File(context.noBackupFilesDir, "selected-pixiv-wallpaper.img").delete()
        }
        notifyChanged()
    }

    private fun exists(entry: WallpaperEntry): Boolean =
        entry.key == AUTUMN.key || entry.key == PINK.key || fileFor(entry.key).isFile

    private fun image(key: String): File = synchronized(lock) { fileFor(key) }

    private fun fileFor(key: String): File = File(folder, "$key.wallpaper")

    private fun moveIntoLibrary(staged: File, target: File) {
        try {
            Os.rename(staged.path, target.path)
        } catch (_: android.system.ErrnoException) {
            val localTmp = File(folder, ".tmp-${java.util.UUID.randomUUID().toString().take(8)}")
            try {
                staged.copyTo(localTmp, overwrite = true)
                Os.rename(localTmp.path, target.path)
                staged.delete()
            } catch (e: Exception) {
                localTmp.delete()
                throw IOException("无法写入壁纸文件", e)
            }
        }
    }

    private fun available(state: State): List<WallpaperEntry> =
        (state.history.filter(::exists) + listOf(AUTUMN, PINK)).distinctBy { it.key }

    private fun record(state: State, entry: WallpaperEntry): WallpaperEntry {
        val item = entry.copy(appliedAt = System.currentTimeMillis())
        val family = keyFamily(item.key)
        val updated = (listOf(item) + state.history.filter { keyFamily(it.key) != family }).take(MAX_HISTORY)
        write(State(item.key, updated))
        val retained = updated.map { it.key }.toSet()
        state.history.filter { it.key !in retained && it.key != PINK.key && it.key != AUTUMN.key }
            .forEach { fileFor(it.key).delete() }
        return item
    }

    private fun keyFamily(key: String): String = key.substringBeforeLast('-').let { prefix ->
        if (key.count { it == '-' } == 3) prefix else key
    }

    private fun read(): State {
        return try {
            val body = JSONObject(storage.readFully().toString(Charsets.UTF_8))
            val array = body.optJSONArray("history") ?: JSONArray()
            val entries = (0 until minOf(MAX_HISTORY, array.length())).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                val key = obj.optString("key")
                if (!KEY.matches(key)) return@mapNotNull null
                WallpaperEntry(
                    key = key,
                    title = obj.optString("title").take(250),
                    color = obj.optInt("color", PINK.color),
                    appliedAt = obj.optLong("at"),
                    artworkId = obj.optString("artworkId").take(20),
                    artist = obj.optString("artist").take(120),
                    artistId = obj.optString("artistId").take(20)
                )
            }
            State(body.optString("selected"), entries)
        } catch (_: Exception) {
            State(PINK.key, emptyList())
        }
    }

    private fun write(state: State) {
        val array = JSONArray()
        for (entry in state.history) {
            val obj = JSONObject()
                .put("key", entry.key)
                .put("title", entry.title)
                .put("color", entry.color)
                .put("at", entry.appliedAt)
            if (entry.artworkId.isNotBlank()) obj.put("artworkId", entry.artworkId)
            if (entry.artist.isNotBlank()) obj.put("artist", entry.artist)
            if (entry.artistId.isNotBlank()) obj.put("artistId", entry.artistId)
            array.put(obj)
        }
        val bytes = JSONObject().put("selected", state.selected).put("history", array).toString().toByteArray()
        val stream = storage.startWrite()
        try {
            stream.write(bytes)
            storage.finishWrite(stream)
        } catch (failure: IOException) {
            storage.failWrite(stream)
            throw failure
        }
    }

    companion object {
        private val lock = Any()
        private val KEY = Regex("(?:pink|autumn|legacy|p-[1-9][0-9]{0,11}-[0-9]{1,5}(?:-[a-f0-9]{8})?)")
        private const val MAX_HISTORY = 16
        val AUTUMN = WallpaperEntry("autumn", "秋叶", 0xffb97750.toInt())
        val PINK = WallpaperEntry("pink", "粉色兔耳", 0xffc7979d.toInt())
        private val listeners = CopyOnWriteArraySet<Runnable>()
        fun observe(listener: Runnable) { listeners.add(listener) }
        fun unobserve(listener: Runnable) { listeners.remove(listener) }
        private fun notifyChanged() { listeners.forEach(Runnable::run) }
    }
}

internal object WallpaperPalette {
    fun extract(image: Bitmap): Int {
        val size = 36
        val thumbnail = Bitmap.createScaledBitmap(image, size, size, true)
        val pixels = IntArray(size * size)
        thumbnail.getPixels(pixels, 0, size, 0, 0, size, size)
        if (thumbnail !== image) thumbnail.recycle()
        val histogram = FloatArray(24)
        val hsv = FloatArray(3)
        for (pixel in pixels) {
            if (Color.alpha(pixel) < 160) continue
            Color.colorToHSV(pixel, hsv)
            if (hsv[1] < .12f || hsv[2] < .19f || hsv[2] > .98f && hsv[1] < .22f) continue
            histogram[(hsv[0] / 15f).toInt().coerceIn(0, 23)] += hsv[1] * (1f - abs(hsv[2] - .65f))
        }
        val dominant = histogram.indices.maxByOrNull { histogram[it] } ?: return WallpaperLibrary.PINK.color
        if (histogram[dominant] == 0f) return WallpaperLibrary.PINK.color
        return Color.HSVToColor(floatArrayOf(dominant * 15f + 7.5f, .29f, .82f))
    }
}
