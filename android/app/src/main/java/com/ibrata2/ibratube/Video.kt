package com.ibrata2.ibratube

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/** The video player (VLC): one list, shown in the box of the Videos page or full screen.
 * The next video starts by itself, every video continues from where it was stopped, and the steering wheel's
 * next / previous move through the list. */
object Video {
    var list: List<Local.Item> = emptyList(); private set
    var index = 0; private set
    var fill = false; private set
    private var mp: MediaPlayer? = null
    private var opened: Vlc.Opened? = null
    private var app: Context? = null
    private var layout: VLCVideoLayout? = null
    private var prepared = false
    private var startAt = 0L
    private var errors = 0
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()
    /** Called with a message when a file can't be played. */
    var onError: ((String) -> Unit)? = null

    val current: Local.Item? get() = list.getOrNull(index)
    val playing: Boolean get() = try { mp?.isPlaying == true } catch (_: Throwable) { false }
    val position: Long get() = try { if (prepared) mp?.time?.coerceAtLeast(0) ?: 0 else 0 } catch (_: Throwable) { 0 }
    val duration: Long get() = try { if (prepared) mp?.length?.coerceAtLeast(0) ?: 0 else 0 } catch (_: Throwable) { 0 }

    fun watch(l: () -> Unit) { listeners.add(l) }
    fun unwatch(l: () -> Unit) { listeners.remove(l) }
    private var wasPlaying = false
    private fun changed() {
        val now = playing
        if (now != wasPlaying) {
            wasPlaying = now
            if (now) { Wheel.video = wheel; NxCar.mediaStarted() } else NxCar.mediaPaused()
        }
        main.post { listeners.toList().forEach { it() } }
        app?.let { AudioService.refresh(it) }
        Resume.save()
    }

    /** The steering wheel while a video is loaded. */
    val wheel: (Int) -> Unit = { a ->
        main.post {
            when (a) {
                Wheel.NEXT -> if (Wheel.mode == "seek") skip(10_000) else next()
                Wheel.PREV -> if (Wheel.mode == "seek") skip(-10_000) else prev()
                Wheel.TOGGLE -> toggle()
            }
        }
    }

    private fun player(c: Context): MediaPlayer = mp ?: MediaPlayer(Vlc.lib(c)).also { p ->
        mp = p
        p.setEventListener { e ->
            when (e.type) {
                MediaPlayer.Event.Playing -> {
                    if (!prepared) {
                        prepared = true; errors = 0
                        if (startAt > 0) { p.setTime(startAt); startAt = 0 }
                        if (pauseOnStart) { pauseOnStart = false; p.pause() }
                    }
                    changed()
                }
                MediaPlayer.Event.LengthChanged -> { prepared = true; changed() }
                MediaPlayer.Event.Paused, MediaPlayer.Event.Stopped -> changed()
                MediaPlayer.Event.EndReached -> main.post {
                    if (System.currentTimeMillis() - switchedAt < 2500) return@post
                    current?.let { Prefs.setPosition(it.key, 0) }
                    if (index + 1 < list.size) go(index + 1) else { prepared = false; changed() }
                }
                MediaPlayer.Event.EncounteredError -> main.post {
                    if (System.currentTimeMillis() - switchedAt < 2500) return@post   // moving the picture to another box
                    prepared = false; errors++
                    onError?.invoke(L.t("ما يشتغل هذا الملف", "This file can't be played") + ": " + (current?.name ?: ""))
                    if (errors < list.size.coerceAtMost(5) && index + 1 < list.size) main.postDelayed({ go(index + 1) }, 400) else changed()
                }
            }
        }
        layout?.let { p.attachViews(it, null, false, false) }
        scale(p)
    }

    private var switchedAt = 0L
    private var pauseOnStart = false

    /** Shows the picture in this box (the page's box, or the full screen). VLC can't move a playing picture to another
     * box, so the video is opened again there at the same second. */
    fun attach(c: Context, l: VLCVideoLayout) {
        app = c.applicationContext
        if (layout === l && mp != null) return
        val p = player(c)
        val item = current
        val had = item != null && (prepared || p.isPlaying)
        val pos = position; val wasPlaying = p.isPlaying
        if (had) { switchedAt = System.currentTimeMillis(); try { p.stop() } catch (_: Throwable) { } }
        try { if (layout != null) p.detachViews() } catch (_: Throwable) { }
        layout = l
        try { p.attachViews(l, null, false, false) } catch (_: Throwable) { }
        scale(p)
        if (had) {
            prepared = false
            try {
                val o = Vlc.open(c, item!!, audioOnly = false)
                if (pos > 1000) o.media.addOption(":start-time=" + String.format(java.util.Locale.US, "%.1f", pos / 1000.0))
                p.media = o.media; o.media.release()
                opened?.close(); opened = o
                pauseOnStart = !wasPlaying
                p.play()
            } catch (_: Throwable) { }
        }
    }

    /** The page's own box: the picture goes back there when the full screen closes. */
    var home: VLCVideoLayout? = null

    /** The box went away (the full screen closed). */
    fun detach(l: VLCVideoLayout) {
        if (layout !== l) return
        try { mp?.detachViews() } catch (_: Throwable) { }
        layout = null
        val h = home; val c = app
        if (h != null && h !== l && c != null) attach(c, h)
    }

    private fun scale(p: MediaPlayer) {
        try { p.videoScale = if (fill) MediaPlayer.ScaleType.SURFACE_FILL else MediaPlayer.ScaleType.SURFACE_BEST_FIT } catch (_: Throwable) { }
    }

    fun toggleFill() { fill = !fill; mp?.let { scale(it) }; changed() }

    fun start(c: Context, items: List<Local.Item>, i: Int) {
        app = c.applicationContext
        list = items; errors = 0
        go(i)
    }

    fun go(i: Int) {
        val c = app ?: return
        if (i < 0 || i >= list.size) return
        save()
        index = i
        val item = list[i]
        if (layout == null && !VideoActivity.showing && home?.isShown == true) home?.let { attach(c, it) }
        val p = player(c)
        prepared = false
        Music.pause()
        try {
            val o = Vlc.open(c, item, audioOnly = layout == null)   // no box on screen: the sound only, the picture comes with the box
            val at = Prefs.position(item.key)
            if (at > 5000 && (item.duration == 0L || at < item.duration - 10000))
                o.media.addOption(":start-time=" + String.format(java.util.Locale.US, "%.1f", at / 1000.0))
            p.media = o.media; o.media.release()
            opened?.close(); opened = o
            p.play()
        } catch (_: Throwable) {
            onError?.invoke(L.t("ما يشتغل هذا الملف", "This file can't be played"))
        }
        Wheel.video = wheel
        changed()
        try { AudioService.start(c) } catch (_: Throwable) { }   // keeps playing when the app is in the background
    }

    /** The page went away or the app went to the background: keep the sound, drop the picture
     * (it comes back, at the same second, when the box is shown again). */
    fun background() {
        val p = mp ?: return
        if (current == null || layout == null) return
        switchedAt = System.currentTimeMillis()
        try { p.setVideoTrackEnabled(false) } catch (_: Throwable) { }
        try { p.detachViews() } catch (_: Throwable) { }
        layout = null
    }

    fun next() { if (index + 1 < list.size) go(index + 1) else if (list.isNotEmpty()) go(0) }
    fun prev() { if (position > 5000) seek(0) else if (index > 0) go(index - 1) else if (list.isNotEmpty()) go(list.size - 1) }
    fun toggle() { val p = mp ?: return; if (p.isPlaying) pause() else play() }
    fun play() {
        val p = mp ?: return
        if (current == null) return
        Music.pause()
        if (!prepared && !p.isPlaying) { go(index); return }
        p.play(); Wheel.video = wheel; changed()
    }
    fun pause() { try { if (mp?.isPlaying == true) { save(); mp?.pause() } } catch (_: Throwable) { }; changed() }
    fun seek(ms: Long) { try { if (prepared) mp?.setTime(ms.coerceAtLeast(0)) } catch (_: Throwable) { }; changed() }
    fun skip(ms: Long) = seek((position + ms).coerceIn(0, duration.coerceAtLeast(0)))

    fun save() {
        val item = current ?: return
        if (prepared && duration > 0) Prefs.setPosition(item.key, position)
    }

    fun stop() {
        save()
        try { mp?.stop() } catch (_: Throwable) { }
        prepared = false; opened?.close(); opened = null
        list = emptyList(); index = 0
        if (Wheel.video === wheel) Wheel.video = null
        changed()
    }
}
