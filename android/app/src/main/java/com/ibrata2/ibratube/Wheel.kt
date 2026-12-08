package com.ibrata2.ibratube

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.Build
import android.view.KeyEvent

/** Steering-wheel buttons (الدركسون): next / previous / play-pause, for the music and the video player.
 * Every head unit sends its own key, so the app can "learn" the button: tap Learn, then press it on the wheel. */
object Wheel {
    const val NEXT = 1
    const val PREV = 2
    const val TOGGLE = 3

    private lateinit var p: SharedPreferences
    private var app: Context? = null

    /** While learning: the next button pressed is given here instead of being acted on. */
    @Volatile var learning: ((Int) -> Unit)? = null
    /** The video player while it is open: it takes the buttons instead of the music. */
    var video: ((Int) -> Unit)? = null
    /** The last button the screen sent (shown in the settings, helps with odd head units). */
    var lastKey = 0; private set
    private var lastTime = 0L

    fun init(ctx: Context) {
        app = ctx.applicationContext
        p = ctx.getSharedPreferences("wheel", Context.MODE_PRIVATE)
        listenToHeadUnit(ctx.applicationContext)
    }

    var enabled: Boolean
        get() = p.getBoolean("on", true)
        set(v) = p.edit().putBoolean("on", v).apply()
    var nextKey: Int
        get() = p.getInt("next", KeyEvent.KEYCODE_MEDIA_NEXT)
        set(v) = p.edit().putInt("next", v).apply()
    var prevKey: Int
        get() = p.getInt("prev", KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        set(v) = p.edit().putInt("prev", v).apply()
    /** Some screens have the two buttons the wrong way round. */
    var swap: Boolean
        get() = p.getBoolean("swap", false)
        set(v) = p.edit().putBoolean("swap", v).apply()
    /** "track": next/previous file — "seek": jump 10 seconds forward/back. */
    var mode: String
        get() = p.getString("mode", "track") ?: "track"
        set(v) = p.edit().putString("mode", v).apply()

    fun reset() = p.edit().remove("next").remove("prev").remove("swap").remove("mode").apply()

    fun keyName(code: Int): String = when (code) {
        KeyEvent.KEYCODE_MEDIA_NEXT -> L.t("التالي (قياسي)", "Next (standard)")
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> L.t("السابق (قياسي)", "Previous (standard)")
        0 -> "—"
        else -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_") + " ($code)"
    }

    private fun action(code: Int): Int? {
        val a = when (code) {
            nextKey -> NEXT
            prevKey -> PREV
            KeyEvent.KEYCODE_MEDIA_NEXT -> NEXT
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> PREV
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> TOGGLE
            else -> return null
        }
        return if (swap && a != TOGGLE) (if (a == NEXT) PREV else NEXT) else a
    }

    /** A key from the screen (activity, media session or media-button receiver). true = taken. */
    fun key(e: KeyEvent?): Boolean {
        e ?: return false
        if (e.action != KeyEvent.ACTION_DOWN) return learning != null || (enabled && action(e.keyCode) != null)
        if (e.repeatCount > 0) return true
        return press(e.keyCode)
    }

    fun press(code: Int): Boolean {
        // the same press often arrives twice (activity + media session): keep one
        val now = System.currentTimeMillis()
        if (code == lastKey && now - lastTime < 250) return true
        lastKey = code; lastTime = now
        learning?.let { learning = null; it(code); return true }
        if (!enabled) return false
        val a = action(code) ?: return false
        run(a)
        return true
    }

    fun run(a: Int) {
        video?.let { it(a); return }
        if (Music.current == null) return
        when (a) {
            NEXT -> if (mode == "seek") Music.seek(Music.position + 10_000) else Music.next()
            PREV -> if (mode == "seek") Music.seek((Music.position - 10_000).coerceAtLeast(0)) else Music.prev()
            TOGGLE -> Music.toggle()
        }
    }

    // ---------- head units that send their own messages instead of keys ----------

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_MEDIA_BUTTON) {
                @Suppress("DEPRECATION")
                key(i.getParcelableExtra(Intent.EXTRA_KEY_EVENT)); return
            }
            val cmd = (i.getStringExtra("command") ?: i.action ?: "").lowercase()
            when {
                cmd.endsWith("next") -> press(KeyEvent.KEYCODE_MEDIA_NEXT)
                cmd.endsWith("previous") || cmd.endsWith("prev") -> press(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                cmd.endsWith("togglepause") || cmd.endsWith("pause") || cmd.endsWith("play") -> if (enabled) run(TOGGLE)
            }
        }
    }

    private fun listenToHeadUnit(c: Context) {
        val f = IntentFilter().apply {
            addAction("com.android.music.musicservicecommand")
            addAction("com.android.music.musicservicecommand.next")
            addAction("com.android.music.musicservicecommand.previous")
            addAction("com.android.music.musicservicecommand.togglepause")
            addAction("com.android.music.musicservicecommand.pause")
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED) else c.registerReceiver(receiver, f)
        } catch (_: Throwable) { }
    }

    /** Old-style "media button receiver": some head units only send the wheel's buttons this way. */
    @Suppress("DEPRECATION")
    fun claimButtons(c: Context) {
        try {
            val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.registerMediaButtonEventReceiver(ComponentName(c, WheelReceiver::class.java))
        } catch (_: Throwable) { }
    }
}

/** Receives the wheel's media buttons when the app is in the background (declared in the manifest). */
class WheelReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_MEDIA_BUTTON) return
        @Suppress("DEPRECATION")
        val e: KeyEvent? = i.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
        if (Wheel.key(e) && isOrderedBroadcast) abortBroadcast()
    }
}
