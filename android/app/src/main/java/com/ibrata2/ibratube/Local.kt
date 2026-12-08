package com.ibrata2.ibratube

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import java.io.File

/** Video and sound files on the head unit: its own memory, a USB flash drive, an SD card or a hard disk. */
object Local {
    const val VIDEO = "video"
    const val AUDIO = "audio"

    private val videoExt = setOf("mp4", "mkv", "avi", "mov", "3gp", "webm", "m4v", "ts", "flv", "wmv", "mpg", "mpeg", "vob", "m2ts", "mts", "divx", "asf", "rmvb", "rm", "f4v", "ogv", "3g2", "dat", "m2v", "mxf")
    private val audioExt = setOf("mp3", "m4a", "aac", "wav", "flac", "ogg", "opus", "wma", "amr", "mka", "ac3", "aiff", "ape", "dts", "mp2", "m4b", "oga", "wv", "tta", "mid", "midi", "caf", "spx")

    fun isKind(name: String, kind: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return if (kind == VIDEO) ext in videoExt else ext in audioExt
    }

    /** A place to look in: a drive (dir) or "everything" (dir = null, from the system's media index). */
    class Drive(val name: String, val icon: String, val dir: File?)

    /** A folder or a file; for "everything", a folder is a bucket of the media index. */
    class Item(
        val name: String,
        val isDir: Boolean,
        val file: File? = null,
        val uri: Uri? = null,
        val size: Long = 0,
        val duration: Long = 0,
        val count: Int = 0,
        val bucket: String? = null,
        val folder: String = "",
    ) {
        val playUri: Uri get() = uri ?: Uri.fromFile(file!!)
        val key: String get() = uri?.toString() ?: file?.absolutePath ?: ("bucket:" + (bucket ?: name))
    }

    /** The head unit's memory, then every flash drive, SD card or disk that is plugged in. */
    fun drives(ctx: Context): List<Drive> {
        val out = mutableListOf<Drive>()
        val seen = mutableSetOf<String>()
        fun add(name: String, icon: String, dir: File?) {
            if (dir == null || !dir.exists()) return
            val key = try { dir.canonicalPath } catch (_: Exception) { dir.absolutePath }
            if (!seen.add(key)) return
            out += Drive(name, icon, dir)
        }
        if (Build.VERSION.SDK_INT >= 24) try {
            val sm = ctx.getSystemService(Context.STORAGE_SERVICE) as StorageManager
            for (v in sm.storageVolumes) {
                if (v.state != Environment.MEDIA_MOUNTED && v.state != Environment.MEDIA_MOUNTED_READ_ONLY) continue
                val dir: File? = if (Build.VERSION.SDK_INT >= 30) v.directory else try {
                    v.javaClass.getMethod("getPathFile").invoke(v) as File
                } catch (_: Throwable) { null }
                val desc = v.getDescription(ctx) ?: ""
                when {
                    v.isPrimary -> add(L.t("ذاكرة الجهاز", "Device memory"), "📱", dir)
                    desc.contains("usb", true) || desc.contains("udisk", true) -> add(desc.ifEmpty { L.t("فلاش USB", "USB drive") }, "💾", dir)
                    else -> add(desc.ifEmpty { L.t("كارت الذاكرة", "Memory card") }, "💽", dir)
                }
            }
        } catch (_: Throwable) { }
        // old Android: the device memory first, then the app folders on each card / flash tell where they are mounted
        @Suppress("DEPRECATION")
        add(L.t("ذاكرة الجهاز", "Device memory"), "📱", Environment.getExternalStorageDirectory())
        try {
            ctx.getExternalFilesDirs(null).drop(1).filterNotNull().forEach { f ->
                val root = f.absolutePath.substringBefore("/Android/")
                val usb = root.contains("usb", true) || root.contains("udisk", true)
                add(if (usb) L.t("فلاش USB", "USB drive") else L.t("كارت الذاكرة", "Memory card"), if (usb) "💾" else "💽", File(root))
            }
        } catch (_: Throwable) { }
        // head units often mount a flash drive in places the system list doesn't name
        val extra = mutableListOf<File>()
        File("/storage").listFiles()?.forEach { if (it.isDirectory && it.name != "emulated" && it.name != "self") extra += it }
        File("/mnt").listFiles()?.forEach { if (it.isDirectory && (it.name.startsWith("usb", true) || it.name.startsWith("udisk", true) || it.name.startsWith("sdcard", true) || it.name.startsWith("extsd", true))) extra += it }
        File("/mnt/media_rw").listFiles()?.forEach { if (it.isDirectory) extra += it }
        for (f in extra) {
            if (f.canRead() && (f.list()?.isNotEmpty() == true)) {
                val usb = f.absolutePath.contains("usb", true) || f.absolutePath.contains("udisk", true)
                add(if (usb) L.t("فلاش USB", "USB drive") + " (${f.name})" else L.t("ذاكرة خارجية", "External storage") + " (${f.name})", if (usb) "💾" else "💽", f)
            }
        }
        if (out.none { it.icon == "📱" }) add(L.t("ذاكرة الجهاز", "Device memory"), "📱", Environment.getExternalStorageDirectory())
        return out
    }

    /** Folders first, then the video (or sound) files, by name. null when the folder can't be read (no permission). */
    fun list(dir: File, kind: String): List<Item>? {
        val files = dir.listFiles() ?: return null
        val dirs = files.filter { it.isDirectory && !it.name.startsWith(".") && it.name != "Android" }
            .sortedBy { it.name.lowercase() }
            .map { Item(it.name, true, file = it) }
        val media = files.filter { it.isFile && isKind(it.name, kind) }
            .sortedBy { it.name.lowercase() }
            .map { Item(it.name, false, file = it, size = it.length(), folder = dir.name) }
        return dirs + media
    }

    /** Every video (or sound) the system knows about, on every drive — grouped by folder. */
    fun buckets(ctx: Context, kind: String): List<Item> {
        val all = everything(ctx, kind, null)
        return all.groupBy { it.bucket ?: "" }.map { (b, items) -> Item(items.first().folder.ifEmpty { "—" }, true, count = items.size, bucket = b) }
            .sortedBy { it.name.lowercase() }
    }

    /** When the system hasn't indexed the files yet (a flash just plugged in): walk the drives and list every folder
     * that has videos (or sounds) in it. */
    fun scanFolders(drives: List<Drive>, kind: String): List<Item> {
        val out = mutableListOf<Item>()
        val start = System.currentTimeMillis()
        fun walk(dir: File, depth: Int) {
            if (depth > 7 || System.currentTimeMillis() - start > 15000) return
            val files = dir.listFiles() ?: return
            val n = files.count { it.isFile && isKind(it.name, kind) }
            if (n > 0) out += Item(dir.name, true, file = dir, count = n, folder = dir.absolutePath)
            files.filter { it.isDirectory && !it.name.startsWith(".") && it.name != "Android" }.forEach { walk(it, depth + 1) }
        }
        drives.forEach { d -> d.dir?.let { walk(it, 0) } }
        return out.sortedBy { it.name.lowercase() }
    }

    /** The files of one folder of the media index (or all of them when bucket is null). */
    fun everything(ctx: Context, kind: String, bucket: String?): List<Item> {
        val out = mutableListOf<Item>()
        val volumes: Collection<String> = if (Build.VERSION.SDK_INT >= 29) try { MediaStore.getExternalVolumeNames(ctx) } catch (_: Throwable) { setOf("external") } else setOf("external")
        for (vol in volumes) {
            val base = if (kind == VIDEO) MediaStore.Video.Media.getContentUri(vol) else MediaStore.Audio.Media.getContentUri(vol)
            // plain column names: on old Android the audio table has no folder columns, the file path tells the folder
            val modern = Build.VERSION.SDK_INT >= 29 || kind == VIDEO
            val cols = if (modern) arrayOf("_id", "_display_name", "_size", "duration", "bucket_id", "bucket_display_name")
                       else arrayOf("_id", "_display_name", "_size", "duration", "_data")
            val where = if (bucket != null && modern) "bucket_id=?" else null
            val args = if (bucket != null && modern) arrayOf(bucket) else null
            try {
                ctx.contentResolver.query(base, cols, where, args, "_display_name")?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val b: String?; val f: String
                        if (modern) { b = c.getString(4); f = c.getString(5) ?: "" }
                        else { val parent = File(c.getString(4) ?: "").parentFile; b = parent?.absolutePath; f = parent?.name ?: "" }
                        if (bucket != null && b != bucket) continue
                        out += Item(
                            name = c.getString(1) ?: "?", isDir = false, uri = ContentUris.withAppendedId(base, id),
                            size = c.getLong(2), duration = c.getLong(3), bucket = b, folder = f,
                        )
                    }
                }
            } catch (_: Throwable) { }
        }
        return out
    }

    // ---------- small pictures of the videos ----------

    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val none = mutableSetOf<String>()

    /** Old Android: a frame from the second second of the video, made small. */
    private fun frame(ctx: Context, item: Item): Bitmap? {
        val r = android.media.MediaMetadataRetriever()
        return try {
            if (item.file != null) r.setDataSource(item.file.absolutePath) else r.setDataSource(ctx, item.uri)
            r.getFrameAtTime(2_000_000)?.let { Bitmap.createScaledBitmap(it, 320, (320 * it.height / it.width.coerceAtLeast(1)).coerceAtLeast(1), true) }
        } catch (_: Throwable) { null } finally { try { r.release() } catch (_: Throwable) { } }
    }

    fun cachedThumb(item: Item): Bitmap? = cache.get(item.key)
    fun hasNoThumb(item: Item) = item.key in none

    fun thumb(ctx: Context, item: Item): Bitmap? {
        cache.get(item.key)?.let { return it }
        if (item.key in none) return null
        val b: Bitmap? = try {
            when {
                item.uri != null && Build.VERSION.SDK_INT >= 29 -> ctx.contentResolver.loadThumbnail(item.uri, Size(320, 180), null)
                item.file != null && Build.VERSION.SDK_INT >= 29 -> ThumbnailUtils.createVideoThumbnail(item.file, Size(320, 180), null)
                else -> frame(ctx, item)
            }
        } catch (_: Throwable) { null }
        if (b != null) cache.put(item.key, b) else synchronized(none) { none += item.key }
        return b
    }
}

fun fmtTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
