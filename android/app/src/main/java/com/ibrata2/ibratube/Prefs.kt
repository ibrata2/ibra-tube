package com.ibrata2.ibratube

import android.content.Context
import android.content.SharedPreferences

/** The app's settings (the Settings page changes them). */
object Prefs {
    private lateinit var p: SharedPreferences
    fun init(ctx: Context) { p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE); initPositions(ctx) }

    /** "best", "1080", "720", "480" or "mp3" — chosen first on the downloader page. */
    var defaultMode: String
        get() = p.getString("mode", "best") ?: "best"
        set(v) = p.edit().putString("mode", v).apply()
    /** MP3 quality for yt-dlp/FFmpeg: "0" best (VBR ~245k), "320K", "192K", "128K". */
    var mp3Quality: String
        get() = p.getString("mp3", "192K") ?: "192K"
        set(v) = p.edit().putString("mp3", v).apply()
    /** Pieces downloaded at once (for sites that send a video in pieces). */
    var connections: Int
        get() = p.getInt("connections", 4)
        set(v) = p.edit().putInt("connections", v).apply()
    var notify: Boolean
        get() = p.getBoolean("notify", true)
        set(v) = p.edit().putBoolean("notify", v).apply()
    var autoPaste: Boolean
        get() = p.getBoolean("autoPaste", true)
        set(v) = p.edit().putBoolean("autoPaste", v).apply()
    var backgroundPlay: Boolean
        get() = p.getBoolean("background", true)
        set(v) = p.edit().putBoolean("background", v).apply()
    /** Also put each downloaded video in the gallery (Movies/IBRA). */
    var autoGallery: Boolean
        get() = p.getBoolean("gallery", false)
        set(v) = p.edit().putBoolean("gallery", v).apply()
    /** The YouTube tab's start page: YouTube or YouTube Music. */
    var youtubeHome: String
        get() = p.getString("ytHome", "https://m.youtube.com/") ?: "https://m.youtube.com/"
        set(v) = p.edit().putString("ytHome", v).apply()
    /** Where each video was stopped (it continues from there). */
    private lateinit var pos: SharedPreferences
    fun position(key: String): Long { if (!::pos.isInitialized) return 0; return pos.getLong(key, 0) }
    fun setPosition(key: String, ms: Long) { if (::pos.isInitialized) pos.edit().putLong(key, ms).apply() }
    fun initPositions(ctx: Context) { pos = ctx.getSharedPreferences("positions", Context.MODE_PRIVATE) }
    /** The page the app opened on last time. */
    var lastTab: Int
        get() = p.getInt("tab", 0)
        set(v) = p.edit().putInt("tab", v).apply()
    /** The last radio station (8750 = 87.50 MHz). */
    var radioFreq: Int
        get() = p.getInt("radioFreq", 8750)
        set(v) = p.edit().putInt("radioFreq", v).apply()
    // ---------- radio: names, hidden stations, area ----------
    private fun radioMap(key: String): MutableMap<Int, String> = try {
        val o = org.json.JSONObject(p.getString(key, "{}") ?: "{}")
        o.keys().asSequence().associate { it.toInt() to o.getString(it) }.toMutableMap()
    } catch (_: Throwable) { mutableMapOf() }
    private fun saveRadioMap(key: String, m: Map<Int, String>) =
        p.edit().putString(key, org.json.JSONObject(m.mapKeys { it.key.toString() }).toString()).apply()

    /** Names the user wrote. */
    fun radioName(f: Int): String? = radioMap("radioNames")[f] ?: radioMap("radioOnline")[f]
    fun setRadioName(f: Int, name: String?) {
        val m = radioMap("radioNames"); if (name.isNullOrBlank()) m.remove(f) else m[f] = name.trim(); saveRadioMap("radioNames", m)
    }
    /** Names found online for the chosen city (the user's names win). */
    fun setOnlineNames(m: Map<Int, String>) = saveRadioMap("radioOnline", m)
    val onlineNames: Map<Int, String> get() = radioMap("radioOnline")

    /** Stations the user deleted from the lists. */
    var radioHidden: Set<Int>
        get() = (p.getString("radioHidden", "") ?: "").split(",").mapNotNull { it.toIntOrNull() }.toSet()
        set(v) = p.edit().putString("radioHidden", v.joinToString(",")).apply()

    /** Continue where it stopped after the car is turned off and on. */
    var resumeOn: Boolean
        get() = p.getBoolean("resumeOn", true)
        set(v) = p.edit().putBoolean("resumeOn", v).apply()
    var resumeState: String
        get() = p.getString("resumeState", "") ?: ""
        set(v) = p.edit().putString("resumeState", v).apply()

    fun itemsJson(items: List<Local.Item>) = org.json.JSONArray(items.map {
        org.json.JSONObject().put("n", it.name).put("f", it.file?.absolutePath ?: "").put("u", if (it.file == null) it.uri?.toString() ?: "" else "")
            .put("d", it.duration).put("s", it.size).put("o", it.folder)
    })
    fun itemsFrom(arr: org.json.JSONArray, folder: String? = null): MutableList<Local.Item> = (0 until arr.length()).map { i ->
        val j = arr.getJSONObject(i)
        val f = j.optString("f").ifEmpty { null }
        val u = j.optString("u").ifEmpty { null }
        Local.Item(j.optString("n"), false, file = f?.let { java.io.File(it) }, uri = u?.let { android.net.Uri.parse(it) },
            duration = j.optLong("d"), size = j.optLong("s"), folder = folder ?: j.optString("o"))
    }.toMutableList()

    // ---------- playlists (the user's own lists of videos / sounds) ----------
    fun playlists(kind: String): LinkedHashMap<String, MutableList<Local.Item>> {
        val out = LinkedHashMap<String, MutableList<Local.Item>>()
        try {
            val o = org.json.JSONObject(p.getString("pl_$kind", "{}") ?: "{}")
            o.keys().forEach { name ->
                val arr = o.getJSONArray(name)
                out[name] = (0 until arr.length()).map { i ->
                    val j = arr.getJSONObject(i)
                    val f = j.optString("f").ifEmpty { null }
                    val u = j.optString("u").ifEmpty { null }
                    Local.Item(j.optString("n"), false, file = f?.let { java.io.File(it) }, uri = u?.let { android.net.Uri.parse(it) },
                        duration = j.optLong("d"), size = j.optLong("s"), folder = name)
                }.toMutableList()
            }
        } catch (_: Throwable) { }
        return out
    }
    fun savePlaylists(kind: String, m: Map<String, List<Local.Item>>) {
        val o = org.json.JSONObject()
        m.forEach { (name, items) ->
            o.put(name, org.json.JSONArray(items.map { it ->
                org.json.JSONObject().put("n", it.name).put("f", it.file?.absolutePath ?: "").put("u", if (it.file == null) it.uri?.toString() ?: "" else "")
                    .put("d", it.duration).put("s", it.size)
            }))
        }
        p.edit().putString("pl_$kind", o.toString()).apply()
    }

    /** Favourite internet stations: JSON array of {n, u, p, i}. */
    var onlineFavs: String
        get() = p.getString("onlineFavs", "[]") ?: "[]"
        set(v) = p.edit().putString("onlineFavs", v).apply()

    var radioCity: String
        get() = p.getString("radioCity", "Baghdad") ?: "Baghdad"
        set(v) = p.edit().putString("radioCity", v).apply()
}
