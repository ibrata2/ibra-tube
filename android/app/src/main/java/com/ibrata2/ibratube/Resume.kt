package com.ibrata2.ibratube

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/** Settings → "continue after the car is turned off": remembers what was playing (videos, songs, the FM radio, an online
 * station) and the second it reached, and goes on from there when the car (the screen) is turned on again. */
object Resume {
    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    @Volatile private var holding = false     // the car is off: what we pause now must still count as "was playing"
    private var accOffPlaying = ""
    private var restored = false

    private fun what(): String = when {
        Video.current != null && (Video.playing || Wheel.video != null) && !Music.playing -> "video"
        Music.current != null -> "music"
        NxCar.Radio.on && NxCar.mySource == NxCar.SRC_RADIO -> "radio"
        else -> ""
    }
    private fun playingNow(w: String) = when (w) { "video" -> Video.playing; "music" -> Music.playing; "radio" -> NxCar.Radio.on; else -> false }

    private val saver = object : Runnable {
        override fun run() { save(); main.postDelayed(this, 5000) }
    }

    fun init(c: Context) {
        app = c.applicationContext
        main.postDelayed(saver, 5000)
        // a fresh start of the app (the screen was turned on, or restarted): go on from where it stopped
        main.postDelayed({ restore() }, 3500)
    }

    fun save() {
        if (holding) return
        val w = what()
        if (w.isEmpty()) return
        val o = JSONObject().put("what", w).put("playing", playingNow(w))
        when (w) {
            "video" -> { Video.save(); o.put("items", Prefs.itemsJson(Video.list)).put("index", Video.index) }
            "music" -> o.put("items", Prefs.itemsJson(Music.tracks)).put("index", Music.index).put("pos", Music.position)
            "radio" -> o.put("freq", NxCar.Radio.freq)
        }
        Prefs.resumeState = o.toString()
    }

    /** The car's key (ACC) from the Yunovo screen. */
    fun acc(on: Boolean) {
        if (!on) {
            save()
            accOffPlaying = try { if (JSONObject(Prefs.resumeState).optBoolean("playing")) JSONObject(Prefs.resumeState).optString("what") else "" } catch (_: Throwable) { "" }
            holding = true
            Music.pause(); Video.pause()
        } else {
            holding = false
            val w = accOffPlaying; accOffPlaying = ""
            if (!Prefs.resumeOn || w.isEmpty()) return
            main.postDelayed({
                when (w) {
                    "video" -> Video.play()
                    "music" -> Music.play()
                    "radio" -> NxCar.Radio.tune(NxCar.Radio.freq)
                }
            }, 2500)
        }
    }

    /** After the screen started again: play the saved list from the saved file and second. */
    fun restore(tries: Int = 0) {
        if (restored) return
        val c = app ?: return
        if (!Prefs.resumeOn || Video.current != null || Music.current != null) return
        val o = try { JSONObject(Prefs.resumeState) } catch (_: Throwable) { return }
        if (!o.optBoolean("playing")) { restored = true; return }
        // a flash drive or a disk is ready a little after the screen: wait for the file (up to half a minute)
        val first = try { Prefs.itemsFrom(o.getJSONArray("items")).getOrNull(o.optInt("index"))?.file } catch (_: Throwable) { null }
        if (first != null && !first.exists() && tries < 15) { main.postDelayed({ restore(tries + 1) }, 2000); return }
        restored = true
        try {
            when (o.optString("what")) {
                "video" -> { val l = Prefs.itemsFrom(o.getJSONArray("items")); if (l.isNotEmpty()) Video.start(c, l, o.optInt("index")) }
                "music" -> { val l = Prefs.itemsFrom(o.getJSONArray("items")); if (l.isNotEmpty()) Music.start(c, l, o.optInt("index"), o.optLong("pos")) }
                "radio" -> { NxCar.connect(c); main.postDelayed({ NxCar.Radio.tune(o.optInt("freq", Prefs.radioFreq)) }, 2500) }
            }
        } catch (_: Throwable) { }
    }
}

/** The screen was turned on: start the app (and from it, what was playing). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (!Prefs.resumeOn) return
        try {
            c.startActivity(Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("resumed", true))
        } catch (_: Throwable) { }
    }
}
