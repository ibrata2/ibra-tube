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
    private var accOn = true
    private var visibleAtOff = false
    private var lastAccAt = 0L

    /** Android 10+: coming back to the screen by itself needs "display over other apps". */
    fun canComeBack(c: Context) = android.os.Build.VERSION.SDK_INT < 23 || android.provider.Settings.canDrawOverlays(c)
    fun askComeBack(c: Context) {
        if (canComeBack(c)) return
        try {
            c.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Throwable) { }
    }

    private fun tabFor(w: String) = when (w) { "video" -> "videos"; "music" -> if (Music.current?.uri?.scheme?.startsWith("http") == true) "radio" else "audio"; "radio" -> "radio"; else -> "" }

    /** The screen opens its own radio (or the home) when the car starts: put IBRA TUBE back in front, on the same page. */
    private fun front(tab: String, tries: Int = 0) {
        val c = app ?: return
        if (MainActivity.visible || tries > 3) return
        try {
            val i = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            if (tab.isNotEmpty()) i.putExtra("tab", tab)
            c.startActivity(i)
        } catch (_: Throwable) { }
        // the screen's radio app may open after us: look again
        main.postDelayed({ front(tab, tries + 1) }, 3500)
    }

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
        try {
            app!!.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(x: Context, i: Intent) { if (i.action == Intent.ACTION_SCREEN_ON) screenOn() }
            }, android.content.IntentFilter(Intent.ACTION_SCREEN_ON))
        } catch (_: Throwable) { }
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
        lastAccAt = System.currentTimeMillis()
        if (on == accOn) return
        accOn = on
        if (!on) {
            visibleAtOff = MainActivity.visible
            save()
            accOffPlaying = try { if (JSONObject(Prefs.resumeState).optBoolean("playing")) JSONObject(Prefs.resumeState).optString("what") else "" } catch (_: Throwable) { "" }
            holding = true
            Music.pause(); Video.pause()
        } else {
            holding = false
            val w = accOffPlaying; accOffPlaying = ""
            if (!Prefs.resumeOn) return
            if (w.isNotEmpty()) main.postDelayed({ play(w) }, 2500)
            // the radio: tell the chip again a little later (the screen's own radio app starts too)
            if (w == "radio") main.postDelayed({ if (!NxCar.Radio.on || NxCar.mySource != NxCar.SRC_RADIO) play(w) }, 7000)
            if (w.isNotEmpty() || visibleAtOff) main.postDelayed({ front(tabFor(w)) }, 3000)
        }
    }

    private fun play(w: String) = when (w) {
        "video" -> Video.play()
        "music" -> Music.play()
        "radio" -> NxCar.Radio.tune(NxCar.Radio.freq)
        else -> Unit
    }

    /** Fallback for screens that don't tell the key: the screen came on again. */
    fun screenOn() {
        if (System.currentTimeMillis() - lastAccAt < 60_000) return   // the car service already told us
        if (!Prefs.resumeOn) return
        val w = try { JSONObject(Prefs.resumeState).let { if (it.optBoolean("playing")) it.optString("what") else "" } } catch (_: Throwable) { "" }
        if (w == "radio" && !NxCar.Radio.on) main.postDelayed({ play(w) }, 2500)
        if (w.isNotEmpty()) main.postDelayed({ front(tabFor(w)) }, 3000)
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
            main.postDelayed({ front(tabFor(o.optString("what"))) }, 3000)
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
