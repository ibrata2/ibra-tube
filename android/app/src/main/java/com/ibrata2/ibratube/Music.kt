package com.ibrata2.ibratube

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/** The music player: plays a list of sound files from the memory or the flash, keeps going in the background,
 * and answers the steering-wheel buttons (next, previous, play/pause). */
object Music {
    const val REPEAT_OFF = 0
    const val REPEAT_ALL = 1
    const val REPEAT_ONE = 2

    var tracks: List<Local.Item> = emptyList(); private set
    var index = 0; private set
    var repeat = REPEAT_ALL
    var shuffle = false
    private var mp: org.videolan.libvlc.MediaPlayer? = null
    private var opened: Vlc.Opened? = null
    private var prepared = false
    private var app: Context? = null
    private var session: MediaSession? = null
    private var focus: Any? = null  // AudioFocusRequest on Android 8+
    private var errors = 0
    private var resumeOnGain = false
    private var startAt = 0L
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()

    val current: Local.Item? get() = tracks.getOrNull(index)
    val playing: Boolean get() = try { mp?.isPlaying == true } catch (_: Throwable) { false }
    val position: Long get() = try { if (prepared) mp?.time?.coerceAtLeast(0) ?: 0 else 0 } catch (_: Throwable) { 0 }
    val duration: Long get() = try { if (prepared) mp?.length?.coerceAtLeast(0) ?: 0 else 0 } catch (_: Throwable) { 0 }

    fun watch(l: () -> Unit) { listeners.add(l) }
    fun unwatch(l: () -> Unit) { listeners.remove(l) }
    private var wasPlaying = false
    private fun changed() {
        val now = playing
        if (now != wasPlaying) { wasPlaying = now; if (now) NxCar.mediaStarted() else NxCar.mediaPaused() }
        main.post { listeners.toList().forEach { it() } }
        updateSession()
        app?.let { AudioService.refresh(it) }
        Resume.save()
    }
    /** Called by the service's notification and the wheel when a video isn't the one playing. */
    val useVideo: Boolean get() = Wheel.video != null && Video.current != null

    fun start(ctx: Context, list: List<Local.Item>, i: Int, at: Long = 0) {
        app = ctx.applicationContext
        startAt = at
        Video.pause()
        tracks = list; index = i.coerceIn(0, (list.size - 1).coerceAtLeast(0)); errors = 0
        Wheel.video = null
        load(true)
        AudioService.start(app!!)
    }

    private fun player(c: Context): org.videolan.libvlc.MediaPlayer = mp ?: org.videolan.libvlc.MediaPlayer(Vlc.lib(c)).also { p ->
        mp = p
        p.setEventListener { e ->
            when (e.type) {
                org.videolan.libvlc.MediaPlayer.Event.Playing -> {
                    if (!prepared) { prepared = true; errors = 0; if (startAt > 0) { p.setTime(startAt); startAt = 0 } }
                    changed()
                }
                org.videolan.libvlc.MediaPlayer.Event.LengthChanged -> { prepared = true; changed() }
                org.videolan.libvlc.MediaPlayer.Event.Paused, org.videolan.libvlc.MediaPlayer.Event.Stopped -> changed()
                org.videolan.libvlc.MediaPlayer.Event.EndReached -> main.post { ended() }
                org.videolan.libvlc.MediaPlayer.Event.EncounteredError -> main.post {
                    prepared = false
                    errors++
                    if (errors < tracks.size.coerceAtMost(5)) main.postDelayed({ next() }, 300) else changed()
                }
            }
        }
    }

    private fun load(play: Boolean) {
        val c = app ?: return
        val t = current ?: return
        val p = player(c)
        prepared = false
        try {
            val o = Vlc.open(c, t, audioOnly = true)
            p.media = o.media; o.media.release()
            opened?.close(); opened = o
            if (play && takeFocus()) p.play() else { p.play(); p.pause() }
        } catch (_: Throwable) {
            errors++
            if (errors < tracks.size.coerceAtMost(5)) main.postDelayed({ next() }, 300)
        }
        changed()
    }

    fun toggle() {
        val p = mp ?: return
        if (p.isPlaying) p.pause() else if (takeFocus()) { Video.pause(); Wheel.video = null; p.play() }
        changed()
    }

    fun pause() { try { if (mp?.isPlaying == true) mp?.pause() } catch (_: Throwable) { }; changed() }
    fun play() { try { if (mp != null && takeFocus()) { Video.pause(); mp?.play() } } catch (_: Throwable) { }; changed() }

    fun next() {
        if (tracks.isEmpty()) return
        index = when {
            shuffle && tracks.size > 1 -> { var n: Int; do { n = tracks.indices.random() } while (n == index); n }
            index + 1 < tracks.size -> index + 1
            else -> 0
        }
        load(true)
    }

    fun prev() {
        if (tracks.isEmpty()) return
        if (position > 4000) { seek(0); return }
        index = if (index > 0) index - 1 else tracks.size - 1
        load(true)
    }

    fun seek(ms: Long) { try { if (prepared) mp?.setTime(ms.coerceAtLeast(0)) } catch (_: Throwable) { }; changed() }

    fun cycleRepeat() { repeat = (repeat + 1) % 3; changed() }
    fun toggleShuffle() { shuffle = !shuffle; changed() }

    private fun ended() {
        when {
            repeat == REPEAT_ONE -> load(true)
            shuffle || index + 1 < tracks.size -> next()
            repeat == REPEAT_ALL -> { index = 0; load(true) }
            else -> changed()
        }
    }

    fun stop() {
        try { mp?.stop() } catch (_: Throwable) { }
        prepared = false; opened?.close(); opened = null
        tracks = emptyList(); index = 0
        val am = app?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT >= 26) (focus as? AudioFocusRequest)?.let { am?.abandonAudioFocusRequest(it) } else am?.abandonAudioFocus(focusListener)
        session?.isActive = false
        changed()
    }

    // ---------- the car's sound: other apps (navigation, calls) take it for a moment ----------

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> { resumeOnGain = false; pause() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { resumeOnGain = playing; pause() }
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnGain) { resumeOnGain = false; play() }
        }
    }

    /** While a steering-wheel button is being learned: be the screen's active media app, so it sends us the buttons. */
    fun claimButtons(ctx: Context) {
        app = app ?: ctx.applicationContext
        val c = app!!
        takeFocus()
        val s = ensureSession(c)
        s.isActive = true
        s.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
            .setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
        Wheel.claimButtons(c)
    }

    /** Learning finished: back to the real state. */
    fun releaseButtons() { updateSession(); if (current == null) session?.isActive = false }

    private fun takeFocus(): Boolean {
        val c = app ?: return true
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        ensureSession(c)
        if (Build.VERSION.SDK_INT < 26) {
            @Suppress("DEPRECATION")
            return am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) != AudioManager.AUDIOFOCUS_REQUEST_FAILED
        }
        val req = (focus as? AudioFocusRequest) ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener(focusListener).build().also { focus = it }
        return am.requestAudioFocus(req) != AudioManager.AUDIOFOCUS_REQUEST_FAILED
    }

    // ---------- steering-wheel and Bluetooth buttons ----------

    fun session(ctx: Context): MediaSession = ensureSession(ctx.applicationContext)

    private fun ensureSession(c: Context): MediaSession {
        session?.let { return it }
        val s = MediaSession(c, "IBRA TUBE")
        s.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { if (!Wheel.fromSession(Wheel.TOGGLE, "session play")) play() }
            override fun onPause() { if (!Wheel.fromSession(Wheel.TOGGLE, "session pause")) pause() }
            override fun onSkipToNext() { if (!Wheel.fromSession(Wheel.NEXT, "session next")) next() }
            override fun onSkipToPrevious() { if (!Wheel.fromSession(Wheel.PREV, "session previous")) prev() }
            override fun onSeekTo(pos: Long) = seek(pos)
            override fun onStop() = stop()
            // the steering wheel: learned buttons, swapped buttons, 10-second jumps
            override fun onMediaButtonEvent(i: Intent): Boolean {
                @Suppress("DEPRECATION")
                val e: android.view.KeyEvent? = i.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                return Wheel.key(e) || super.onMediaButtonEvent(i)
            }
        })
        @Suppress("DEPRECATION")
        s.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
        try {
            s.setMediaButtonReceiver(PendingIntent.getBroadcast(c, 0,
                Intent(Intent.ACTION_MEDIA_BUTTON).setClass(c, WheelReceiver::class.java), Compat.IMMUTABLE))
        } catch (_: Throwable) { }
        Wheel.claimButtons(c)
        s.isActive = true
        session = s
        return s
    }

    private fun updateSession() {
        val s = session ?: return
        val t = current
        if (!s.isActive && t != null) s.isActive = true
        s.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP)
            .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, position, 1f)
            .build())
        if (t != null) s.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, t.name.substringBeforeLast('.'))
            .putString(MediaMetadata.METADATA_KEY_ALBUM, t.folder)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "IBRA TUBE")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, duration)
            .build())
    }
}

/** Keeps the music going while another app (maps…) is on the screen; the notification has the buttons. */
class AudioService : Service() {
    companion object {
        private var running = false
        fun start(ctx: Context) {
            Compat.startService(ctx, Intent(ctx, AudioService::class.java))
        }
        fun refresh(ctx: Context) {
            if (running) try { Compat.notifications(ctx).notify(3, build(ctx)) } catch (_: Throwable) { }
        }

        fun build(ctx: Context): Notification {
            val v = Music.useVideo
            val t = if (v) Video.current else Music.current
            val radio = t == null && NxCar.Radio.on
            fun act(icon: Int, label: String, action: String, code: Int) = Compat.action(ctx, icon, label,
                PendingIntent.getService(ctx, code, Intent(ctx, AudioService::class.java).setAction(action), Compat.IMMUTABLE))
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).putExtra("tab", if (radio) "radio" else if (v) "videos" else "audio"), Compat.IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return Compat.builder(ctx, Engine.CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(if (radio) "📻 FM " + fmText(NxCar.Radio.freq) else t?.name?.substringBeforeLast('.') ?: "IBRA TUBE")
                .setContentText(if (radio) (Prefs.radioName(NxCar.Radio.freq) ?: L.t("راديو السيارة", "Car radio")) else t?.folder ?: "")
                .setContentIntent(open)
                .addAction(act(android.R.drawable.ic_media_previous, L.t("السابق", "Previous"), "prev", 11))
                .addAction(act(if (if (radio) true else if (v) Video.playing else Music.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, L.t("تشغيل/إيقاف", "Play/Pause"), "toggle", 12))
                .addAction(act(android.R.drawable.ic_media_next, L.t("التالي", "Next"), "next", 13))
                .addAction(act(android.R.drawable.ic_menu_close_clear_cancel, L.t("إغلاق", "Close"), "stop", 14))
                .setStyle(Notification.MediaStyle().setMediaSession(Music.session(ctx).sessionToken).setShowActionsInCompactView(0, 1, 2))
                .setOngoing(true)
                .build()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = true
        when (intent?.action) {
            "prev" -> if (Music.useVideo) Video.prev() else if (Music.current == null && NxCar.Radio.on) NxCar.Radio.next(false) else Music.prev()
            "toggle" -> if (Music.useVideo) Video.toggle() else if (Music.current == null && NxCar.Radio.on) NxCar.Radio.power(false) else Music.toggle()
            "next" -> if (Music.useVideo) Video.next() else if (Music.current == null && NxCar.Radio.on) NxCar.Radio.next(true) else Music.next()
            "stop" -> {
                Music.stop(); Video.pause(); running = false
                Compat.stopForeground(this); stopSelf()
                return START_NOT_STICKY
            }
        }
        val n = build(this)
        if (Build.VERSION.SDK_INT >= 29) startForeground(3, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(3, n)
        return START_NOT_STICKY
    }

    override fun onDestroy() { running = false; super.onDestroy() }
}
