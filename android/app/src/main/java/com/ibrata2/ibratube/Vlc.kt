package com.ibrata2.ibratube

import android.content.Context
import android.os.ParcelFileDescriptor
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media

/** The VLC engine shared by the video and the music players: it opens every format, with the screen's
 * hardware decoder when it can and VLC's own decoders when it can't. */
object Vlc {
    private var lib: LibVLC? = null

    fun lib(ctx: Context): LibVLC = lib ?: LibVLC(ctx.applicationContext, arrayListOf(
        "--no-stats", "--no-sub-autodetect-file", "--audio-time-stretch",
        "--avcodec-skiploopfilter", "1", "--avcodec-skip-frame", "0", "--avcodec-skip-idct", "0",
        "--network-caching=3000", "--http-reconnect",
    )).also { lib = it }

    /** A file, a phone-library item (content://) or an internet stream. [fd] keeps a content:// file open while it plays. */
    class Opened(val media: Media, val fd: ParcelFileDescriptor?) {
        fun close() { try { fd?.close() } catch (_: Throwable) { } }
    }

    fun open(ctx: Context, item: Local.Item, audioOnly: Boolean): Opened {
        val l = lib(ctx)
        var fd: ParcelFileDescriptor? = null
        val m = when {
            item.file != null -> Media(l, item.file.absolutePath)
            item.uri != null && item.uri.scheme == "content" -> {
                fd = ctx.contentResolver.openFileDescriptor(item.uri, "r")
                Media(l, fd!!.fileDescriptor)
            }
            else -> Media(l, item.playUri)
        }
        m.setHWDecoderEnabled(true, false)
        if (audioOnly) { m.addOption(":no-video"); m.addOption(":no-sub-autodetect-file") }
        return Opened(m, fd)
    }
}
