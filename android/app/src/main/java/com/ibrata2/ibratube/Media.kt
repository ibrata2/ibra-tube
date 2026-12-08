package com.ibrata2.ibratube

import android.os.Build
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import java.io.File

/** What the app does with a downloaded file: gallery, MP3, small pictures. */
object Media {
    fun isVideo(mime: String?) = mime?.startsWith("video/") == true
    fun isAudio(mime: String?) = mime?.startsWith("audio/") == true

    /** A copy of the video in the gallery (Movies/IBRA TUBE). */
    fun toGallery(ctx: Context, uri: Uri, name: String, mime: String): Uri {
        val tmp = File(ctx.cacheDir, "gallery-" + System.nanoTime())
        try {
            ctx.contentResolver.openInputStream(uri)!!.use { i -> tmp.outputStream().use { i.copyTo(it, 256 * 1024) } }
            return Compat.publish(ctx, tmp, name, mime, Environment.DIRECTORY_MOVIES, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        } finally { tmp.delete() }
    }

    fun thumbnail(ctx: Context, uri: Uri): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= 29) ctx.contentResolver.loadThumbnail(uri, Size(240, 240), null)
        else {
            val r = android.media.MediaMetadataRetriever()
            try { r.setDataSource(ctx, uri); r.getFrameAtTime(1_000_000)?.let { Bitmap.createScaledBitmap(it, 240, 240 * it.height / it.width.coerceAtLeast(1), true) } }
            finally { try { r.release() } catch (_: Throwable) { } }
        }
    } catch (_: Throwable) { null }

    /** Video or sound → MP3 with the FFmpeg that comes with the download engine. Returns the MP3 (in the cache). */
    fun toMp3(ctx: Context, uri: Uri, name: String): File {
        Engine.await()
        val work = File(ctx.cacheDir, "mp3").apply { mkdirs() }
        val input = File(work, "in-" + System.nanoTime())
        ctx.contentResolver.openInputStream(uri)!!.use { i -> input.outputStream().use { i.copyTo(it, 256 * 1024) } }
        val out = File(work, name.substringBeforeLast('.') + ".mp3")
        out.delete()
        try {
            val ffmpeg = File(ctx.applicationInfo.nativeLibraryDir, "libffmpeg.so")
            val packages = File(ctx.noBackupFilesDir, "youtubedl-android/packages")
            val pb = ProcessBuilder(ffmpeg.absolutePath, "-y", "-i", input.absolutePath, "-vn", "-c:a", "libmp3lame",
                *(if (Prefs.mp3Quality == "0") arrayOf("-q:a", "0") else arrayOf("-b:a", Prefs.mp3Quality.lowercase())), out.absolutePath)
            pb.environment()["LD_LIBRARY_PATH"] = File(packages, "python/usr/lib").absolutePath + ":" + File(packages, "ffmpeg/usr/lib").absolutePath
            pb.redirectErrorStream(true)
            val p = pb.start()
            val log = p.inputStream.bufferedReader().readText()
            if (p.waitFor() != 0 || !out.exists() || out.length() == 0L) error(log.lines().lastOrNull { it.isNotBlank() } ?: "ffmpeg")
        } finally {
            input.delete()
        }
        return out
    }
}
