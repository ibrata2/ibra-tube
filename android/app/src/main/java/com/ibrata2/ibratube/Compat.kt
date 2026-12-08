package com.ibrata2.ibratube

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Car head units often run old Android (5, 6, 7, 8…): every call that is newer than Android 5 goes through here. */
object Compat {
    val SDK = Build.VERSION.SDK_INT

    fun startService(ctx: Context, i: Intent) {
        try { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) } catch (_: Throwable) { }
    }

    @Suppress("DEPRECATION")
    fun stopForeground(s: Service) {
        if (Build.VERSION.SDK_INT >= 24) s.stopForeground(Service.STOP_FOREGROUND_REMOVE) else s.stopForeground(true)
    }

    @Suppress("DEPRECATION")
    fun builder(ctx: Context, channel: String): Notification.Builder =
        if (Build.VERSION.SDK_INT >= 26) Notification.Builder(ctx, channel) else Notification.Builder(ctx).setPriority(Notification.PRIORITY_LOW)

    @Suppress("DEPRECATION")
    fun action(ctx: Context, icon: Int, label: String, pi: PendingIntent): Notification.Action =
        if (Build.VERSION.SDK_INT >= 23) Notification.Action.Builder(Icon.createWithResource(ctx, icon), label, pi).build()
        else Notification.Action.Builder(icon, label, pi).build()

    /** FLAG_IMMUTABLE only exists from Android 6. */
    val IMMUTABLE: Int get() = if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0

    fun notifications(ctx: Context) = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun granted(ctx: Context, perm: String) = Build.VERSION.SDK_INT < 23 || ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    /** Before Android 10 there is no MediaStore "folder" — the file is copied straight into the public folder. */
    fun publish(ctx: Context, file: File, name: String, mime: String, publicDir: String, table: Uri): Uri {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, publicDir + "/" + DownloadService.FOLDER)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val r = ctx.contentResolver
            val uri = r.insert(table, values) ?: error("MediaStore")
            r.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out, 256 * 1024) } }
            values.clear(); values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            r.update(uri, values, null, null)
            return uri
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(publicDir), DownloadService.FOLDER).apply { mkdirs() }
        var target = File(dir, name)
        var n = 1
        while (target.exists()) target = File(dir, name.substringBeforeLast('.') + " ($n)." + name.substringAfterLast('.', "bin")).also { n++ }
        file.inputStream().use { i -> target.outputStream().use { i.copyTo(it, 256 * 1024) } }
        // the system's media index gives a content:// link that other apps (gallery, players) can open
        var scanned: Uri? = null
        val latch = java.util.concurrent.CountDownLatch(1)
        MediaScannerConnection.scanFile(ctx, arrayOf(target.absolutePath), arrayOf(mime)) { _, uri -> scanned = uri; latch.countDown() }
        try { latch.await(6, java.util.concurrent.TimeUnit.SECONDS) } catch (_: InterruptedException) { }
        return scanned ?: Uri.fromFile(target)
    }
}
