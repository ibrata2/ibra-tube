package com.ibrata2.ibratube

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel

/** The car service of Yunovo head units (NXOS — the Pioneer Y6 and its brothers): the radio chip and the
 * steering-wheel buttons are behind it. Talks to it the same way its own apps do: cmd / get / register.
 * On other head units the service is missing and [available] stays false. */
object NxCar {
    private const val PKG = "cn.yunovo.nxos.carservice"
    private const val ACTION = "action.cn.yunovo.nxos.carservice"
    private const val SERVICE = "cn.yunovo.nxos.carservice.INxCarService"
    private const val CALLBACK = "cn.yunovo.nxos.carservice.INxCallback"

    // the screen's own numbers for "who is playing"
    const val SRC_RADIO = 4
    const val SRC_MEDIA_APP = 9      // a music app: the wheel's next/previous are sent to it as media keys
    const val SRC_OTHER_MEDIA = 17   // an app the screen doesn't know that plays sound
    const val ST_PLAY = 1
    const val ST_PAUSE = 3
    const val ST_STOP = 4

    private val ids = arrayOf(
        "RadioModule.freq", "RadioModule.freqList", "RadioModule.collectionList", "RadioModule.searchState",
        "RadioModule.powerOn", "AudioPolicyModule.handlePlayer", "AudioPolicyModule.handlePlayerOnlyCallback",
        "AudioPolicyModule.requestActive", "AccModule.accStatus",
    )

    @Volatile private var remote: IBinder? = null
    private var app: Context? = null
    private var binding = false
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<(String, Bundle) -> Unit>()
    /** The last value of each id the service sent. */
    val state = HashMap<String, Bundle>()

    fun installed(ctx: Context): Boolean = try { ctx.packageManager.getPackageInfo(PKG, 0); true } catch (_: Throwable) { false }
    val available: Boolean get() = remote?.isBinderAlive == true

    fun listen(l: (String, Bundle) -> Unit) { listeners.add(l) }
    fun unlisten(l: (String, Bundle) -> Unit) { listeners.remove(l) }

    /** The service calls this with every change (id inside the bundle). */
    private val callback = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) { reply?.writeString(CALLBACK); return true }
            if (code != 1) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(CALLBACK)
            val b = if (data.readInt() != 0) Bundle.CREATOR.createFromParcel(data) else return true
            b.classLoader = NxCar::class.java.classLoader
            val id = b.getString("id") ?: return true
            main.post {
                note(id, b)
                state[id] = b
                onEvent(id, b)
                listeners.toList().forEach { it(id, b) }
            }
            return true
        }
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName, b: IBinder) {
            remote = b; binding = false
            register(ids)
            main.post { listeners.toList().forEach { it("connected", Bundle()) } }
        }
        override fun onServiceDisconnected(n: ComponentName) { remote = null }
        override fun onBindingDied(name: ComponentName?) { remote = null; binding = false; connect(app ?: return) }
    }

    fun connect(ctx: Context) {
        app = ctx.applicationContext
        if (remote?.isBinderAlive == true || binding || !installed(ctx)) return
        binding = try {
            ctx.applicationContext.bindService(Intent(ACTION).setPackage(PKG), conn, Context.BIND_AUTO_CREATE)
        } catch (_: Throwable) { false }
    }

    // ---------- the four calls of the service ----------

    fun cmd(id: String, b: Bundle = Bundle()) {
        val r = remote ?: return
        val p = Parcel.obtain()
        try {
            p.writeInterfaceToken(SERVICE); p.writeString(id); p.writeInt(1); b.writeToParcel(p, 0)
            r.transact(1, p, null, IBinder.FLAG_ONEWAY)
        } catch (_: Throwable) { } finally { p.recycle() }
    }

    fun get(id: String, b: Bundle = Bundle()): Bundle? {
        val r = remote ?: return null
        val p = Parcel.obtain(); val q = Parcel.obtain()
        return try {
            p.writeInterfaceToken(SERVICE); p.writeString(id); p.writeInt(1); b.writeToParcel(p, 0)
            r.transact(2, p, q, 0); q.readException()
            if (q.readInt() != 0) Bundle.CREATOR.createFromParcel(q) else null
        } catch (_: Throwable) { null } finally { p.recycle(); q.recycle() }
    }

    private fun register(list: Array<String>) {
        val r = remote ?: return
        val p = Parcel.obtain()
        try {
            p.writeInterfaceToken(SERVICE); p.writeStringArray(list); p.writeStrongBinder(callback); p.writeInt(1)
            r.transact(3, p, null, IBinder.FLAG_ONEWAY)
        } catch (_: Throwable) { } finally { p.recycle() }
    }

    private fun int(id: String, key: String, v: Int) = cmd(id, Bundle().apply { putInt(key, v) })

    // ---------- who is playing (the wheel's buttons go to the active one) ----------

    @Volatile var mySource = 0; private set

    fun active(source: Int, status: Int) {
        if (remote == null) return
        if (status == ST_PLAY) mySource = source else if (mySource == source) mySource = 0
        cmd("AudioPolicyModule.requestActive", Bundle().apply { putInt("source", source); putInt("status", status) })
    }

    /** Our music or video started: the screen's radio stops and the wheel's buttons come to us. */
    fun mediaStarted() {
        if (remote == null) return
        if (Radio.on) int("RadioModule.powerOn", "value", 0)
        active(SRC_MEDIA_APP, ST_PLAY)
    }
    fun mediaPaused() { if (mySource == SRC_MEDIA_APP) active(SRC_MEDIA_APP, ST_PAUSE) }

    /** The last messages of the screen (Settings → steering wheel → messages log), to find out what a screen sends. */
    val log = ArrayDeque<String>()
    private fun note(id: String, b: Bundle) {
        if (id.startsWith("RadioModule.freq") || id == "RadioModule.collectionList") return
        val v = try { b.keySet().filter { it != "id" }.joinToString(" ") { k -> "$k=" + b.get(k) } } catch (_: Throwable) { "" }
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        log.addFirst("$t  ${id.substringAfter('.')}  $v")
        while (log.size > 60) log.removeLast()
    }

    /** Is the app playing something the wheel should move through? */
    private fun ours(): Boolean = Video.current != null || Music.current != null

    /** Messages of the service that matter app-wide: wheel buttons, another player, the car's key (ACC). */
    private fun onEvent(id: String, b: Bundle) {
        when (id) {
            // the wheel's next / previous for the playing app. The screen calls an app it doesn't know "other media" (17)
            // and tells only the listeners (it injects a key only for its own list of music apps, 9)
            "AudioPolicyModule.handlePlayer", "AudioPolicyModule.handlePlayerOnlyCallback" -> {
                val src = b.getInt("inputSource", b.getInt("targetSource", -1))
                val st = b.getInt("status", b.getInt("cmd", -1))
                val forUs = (src == mySource && src != 0) || ((src == SRC_MEDIA_APP || src == SRC_OTHER_MEDIA) && ours())
                if (!forUs) return
                when (st) {
                    7 -> Wheel.press(android.view.KeyEvent.KEYCODE_MEDIA_NEXT, "car service")
                    6 -> Wheel.press(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS, "car service")
                }
            }
            "AudioPolicyModule.requestActive" -> {
                // the screen's own players took over (its radio, music, movies, Bluetooth). 9 and 17 can be us: never stop for them
                val src = b.getInt("source", -1); val st = b.getInt("status", -1)
                if (st == ST_PLAY && src in intArrayOf(1, 4, 6, 7, 8) && src != mySource) {
                    if (mySource != SRC_RADIO) { Music.pause(); Video.pause() }
                    mySource = 0
                }
            }
            "AccModule.accStatus" -> Resume.acc(b.getInt("value", 1) == 1)
        }
    }

    // ---------- the radio (FM: 8750 … 10800 = 87.50 … 108.00 MHz) ----------

    object Radio {
        val freq: Int get() = state["RadioModule.freq"]?.getInt("value", 0)?.takeIf { it > 0 } ?: Prefs.radioFreq
        val on: Boolean get() = state["RadioModule.powerOn"]?.getInt("value", 0) == 1
        val searching: Boolean get() = state["RadioModule.searchState"]?.getInt("value", 0) == 1
        val found: List<Int> get() = state["RadioModule.freqList"]?.getIntegerArrayList("value")?.filter { it > 0 && it !in Prefs.radioHidden }?.sorted() ?: emptyList()
        val favorites: List<Int> get() = state["RadioModule.collectionList"]?.getIntegerArrayList("value")?.filter { it > 0 } ?: emptyList()

        fun power(on: Boolean) {
            if (on) {
                Music.pause(); Video.pause()
                int("RadioModule.powerOn", "value", 1)
                active(SRC_RADIO, ST_PLAY)
                // keeps the app alive while the radio plays (so it can come back when the car starts)
                app?.let { try { AudioService.start(it) } catch (_: Throwable) { } }
            } else {
                int("RadioModule.powerOn", "value", 0)
                active(SRC_RADIO, ST_STOP)
            }
        }
        fun tune(f: Int) {
            val v = f.coerceIn(8750, 10800)
            Prefs.radioFreq = v
            if (!on) power(true)
            cmd("RadioModule.freq", Bundle().apply { putInt("type", 1); putInt("value", v) })
        }
        fun step(up: Boolean) = tune(freq + if (up) 10 else -10)          // 0.1 MHz
        fun seek(up: Boolean) {
            if (!on) power(true)
            cmd("RadioModule.searchUpOrDown", Bundle().apply { putIntArray("value", intArrayOf(freq, if (up) 1 else 0)) })
        }
        fun scanAll(start: Boolean) { if (start && !on) power(true); int("RadioModule.search", "value", if (start) 1 else 0) }
        fun favorite(f: Int, add: Boolean) {
            if (add) cmd("RadioModule.addChannel", Bundle().apply { putInt("index", 0); putInt("value", f) })
            else int("RadioModule.removeChannel", "value", f)
        }
        /** Next / previous favourite (the wheel's buttons while the radio plays); found stations if no favourites. */
        fun next(up: Boolean) {
            val list = favorites.sorted().ifEmpty { found }
            if (list.isEmpty()) { seek(up); return }
            val f = freq
            val t = if (up) list.firstOrNull { it > f } ?: list.first() else list.lastOrNull { it < f } ?: list.last()
            tune(t)
        }
    }
}

fun fmText(f: Int) = "%.2f".format(java.util.Locale.US, f / 100.0)
