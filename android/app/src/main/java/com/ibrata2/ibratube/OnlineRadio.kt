package com.ibrata2.ibratube

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Internet radio: Iraqi and Arab stations from the free radio-browser.info directory. Needs the internet. */
class OnlineRadio(private val a: Activity) {
    class Station(val name: String, val url: String, val place: String, val tags: String, val id: String)

    private val ink = Color.parseColor("#F2F2F4")
    private val muted = Color.parseColor("#A0A0AA")
    private val red = Color.parseColor("#D7141F")
    private val card = Color.parseColor("#1A1A1F")
    private val line = Color.parseColor("#2C2C33")

    /** Country code → Arabic name. "FAV" = my favourites. */
    private val countries = linkedMapOf(
        "FAV" to "♥ مفضلتي", "IQ" to "العراق", "SA" to "السعودية", "KW" to "الكويت", "AE" to "الإمارات", "QA" to "قطر",
        "BH" to "البحرين", "OM" to "عُمان", "JO" to "الأردن", "SY" to "سوريا", "LB" to "لبنان", "PS" to "فلسطين",
        "EG" to "مصر", "YE" to "اليمن", "SD" to "السودان", "LY" to "ليبيا", "TN" to "تونس", "DZ" to "الجزائر", "MA" to "المغرب",
    )
    private var country = "IQ"
    private var query = ""
    private var items: List<Station> = emptyList()
    private val cache = HashMap<String, List<Station>>()
    private val ui = Handler(Looper.getMainLooper())

    private val chips = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
    private val info = TextView(a)
    private val grid = GridView(a)
    private val adapter = Adapter()
    private lateinit var barTitle: TextView
    private lateinit var barPlay: TextView
    private lateinit var bar: View
    val view: View

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), a.resources.displayMetrics).toInt()
    private fun round(c: Int, r: Int = 16, stroke: Int? = null) = GradientDrawable().apply { setColor(c); cornerRadius = dp(r).toFloat(); if (stroke != null) setStroke(dp(1), stroke) }
    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(a).apply { text = s; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD }
    private fun btn(s: String, size: Float, bg: Int, click: () -> Unit) = TextView(a).apply {
        text = s; textSize = size; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        setPadding(dp(18), 0, dp(18), 0); background = round(bg, 16, if (bg == card) line else null); isClickable = true; setOnClickListener { click() }
    }

    private val musicChanged = { paintBar(); adapter.notifyDataSetChanged() }

    init {
        val root = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(6), dp(14), dp(10)) }
        root.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, LinearLayout.LayoutParams(MATCH_PARENT, dp(60)))

        val searchRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(6)) }
        val box = EditText(a).apply {
            hint = L.t("ابحث باسم الإذاعة…", "Search by station name…"); textSize = 19f; setTextColor(ink); setHintTextColor(muted); setSingleLine()
            background = round(card, 14, line); setPadding(dp(16), 0, dp(16), 0); imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { v, _, _ -> query = v.text.toString().trim(); load(); true }
        }
        searchRow.addView(box, LinearLayout.LayoutParams(0, dp(56), 1f))
        searchRow.addView(btn("🔍", 22f, red) { query = box.text.toString().trim(); load() }, LinearLayout.LayoutParams(dp(70), dp(56)).apply { marginStart = dp(8) })
        searchRow.addView(info.apply { textSize = 15f; setTextColor(muted); setPadding(dp(14), 0, 0, 0) })
        root.addView(searchRow)

        grid.apply {
            numColumns = 3; horizontalSpacing = dp(10); verticalSpacing = dp(10)
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            adapter = this@OnlineRadio.adapter
            setOnItemClickListener { _, _, pos, _ -> play(pos) }
            setOnItemLongClickListener { _, _, pos, _ -> toggleFav(items[pos]); true }
        }
        root.addView(grid, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        // now playing
        val b = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = round(Color.parseColor("#17171C"), 18, line)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        barTitle = text("", 19f, ink, true).apply { maxLines = 1; textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
        barPlay = btn("❚❚", 26f, red) { Music.toggle() }
        b.addView(barTitle, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        b.addView(barPlay, LinearLayout.LayoutParams(dp(76), dp(60)))
        b.addView(btn("■", 22f, Color.parseColor("#2C2C33")) { Music.stop() }, LinearLayout.LayoutParams(dp(66), dp(60)).apply { marginStart = dp(8) })
        bar = b
        root.addView(b, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        view = root
        paintChips()
        Music.watch(musicChanged)
        paintBar()
    }

    /** Shown each time the section is opened. */
    fun opened() {
        android.app.AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("🌐 " + L.t("إذاعات أونلاين", "Online radio"))
            .setMessage(L.t("هذا القسم يحتاج إنترنت (واي فاي أو بيانات الموبايل).\nالإذاعات تشتغل من النت مو من الاريل، وتستهلك بيانات.",
                "This section needs the internet (Wi-Fi or mobile data).\nThe stations play from the internet, not the antenna, and use data."))
            .setPositiveButton(L.t("تمام", "OK"), null).show()
        if (items.isEmpty()) load()
    }

    private fun paintChips() {
        chips.removeAllViews()
        countries.forEach { (code, ar) ->
            val on = code == country
            chips.addView(btn(if (L.ar) ar else code, 18f, if (on) red else card) { country = code; query = ""; load(); paintChips() },
                LinearLayout.LayoutParams(WRAP_CONTENT, dp(54)).apply { marginEnd = dp(8) })
        }
    }

    // ---------- the directory ----------

    private val servers = listOf("https://de1.api.radio-browser.info", "https://nl1.api.radio-browser.info", "https://at1.api.radio-browser.info", "https://all.api.radio-browser.info",
        // old screens (Android 7 and older) don't trust the site's certificate: plain http works there
        "http://de1.api.radio-browser.info", "http://nl1.api.radio-browser.info", "http://at1.api.radio-browser.info")

    private fun fetch(path: String): JSONArray {
        var last: Throwable? = null
        for (s in servers) try {
            val c = URL(s + path).openConnection() as HttpURLConnection
            c.connectTimeout = 10000; c.readTimeout = 15000; c.setRequestProperty("User-Agent", "IBRA-TUBE/1.0")
            return try { JSONArray(c.inputStream.bufferedReader().readText()) } finally { c.disconnect() }
        } catch (e: Throwable) { last = e }
        throw last ?: Exception("no server")
    }

    private fun parse(arr: JSONArray): List<Station> = (0 until arr.length()).mapNotNull { i ->
        val o = arr.getJSONObject(i)
        val url = o.optString("url_resolved").ifEmpty { o.optString("url") }
        if (url.isEmpty()) null else Station(o.optString("name").trim(), url,
            listOf(o.optString("state"), o.optString("country")).filter { it.isNotBlank() }.joinToString(" · "),
            o.optString("tags").split(",").take(2).joinToString(" "), o.optString("stationuuid"))
    }.distinctBy { it.name.lowercase() }

    private fun load() {
        if (country == "FAV" && query.isEmpty()) { items = favorites(); show(); return }
        val key = "$country|$query"
        cache[key]?.let { items = it; show(); return }
        info.text = L.t("جاري التحميل…", "Loading…")
        Thread {
            val r = try {
                val q = URLEncoder.encode(query, "UTF-8")
                val path = when {
                    query.isNotEmpty() && country != "FAV" -> "/json/stations/search?name=$q&countrycode=$country&hidebroken=true&order=clickcount&reverse=true&limit=150"
                    query.isNotEmpty() -> "/json/stations/search?name=$q&language=arabic&hidebroken=true&order=clickcount&reverse=true&limit=150"
                    else -> "/json/stations/bycountrycodeexact/$country?hidebroken=true&order=clickcount&reverse=true&limit=200"
                }
                parse(fetch(path))
            } catch (_: Throwable) { null }
            ui.post {
                if (r == null) { info.text = L.t("ماكو إنترنت — تأكد من الاتصال", "No internet — check the connection"); items = emptyList(); adapter.notifyDataSetChanged(); return@post }
                cache[key] = r; items = r; show()
            }
        }.start()
    }

    private fun show() {
        info.text = if (items.isEmpty()) L.t("ماكو إذاعات", "No stations") else "${items.size} " + L.t("إذاعة", "stations")
        adapter.notifyDataSetChanged(); grid.setSelection(0)
    }

    // ---------- favourites (kept in the app) ----------

    private fun favorites(): List<Station> = try {
        val arr = JSONArray(Prefs.onlineFavs)
        (0 until arr.length()).map { arr.getJSONObject(it).let { o -> Station(o.getString("n"), o.getString("u"), o.optString("p"), "", o.optString("i")) } }
    } catch (_: Throwable) { emptyList() }

    private fun isFav(s: Station) = favorites().any { it.url == s.url }

    private fun toggleFav(s: Station) {
        val list = favorites().toMutableList()
        val had = list.removeAll { it.url == s.url }
        if (!had) list.add(0, s)
        Prefs.onlineFavs = JSONArray(list.map { JSONObject().put("n", it.name).put("u", it.url).put("p", it.place).put("i", it.id) }).toString()
        android.widget.Toast.makeText(a, if (had) L.t("انشالت من المفضلة", "Removed from favourites") else L.t("♥ انحفظت بالمفضلة", "♥ Saved to favourites"), android.widget.Toast.LENGTH_SHORT).show()
        if (country == "FAV") { items = favorites(); show() } else adapter.notifyDataSetChanged()
    }

    // ---------- playing (through the app's music player: background, steering wheel next / previous) ----------

    private fun play(pos: Int) {
        if (NxCar.Radio.on) NxCar.Radio.power(false)
        val list = items.map { Local.Item(it.name, false, uri = Uri.parse(it.url), folder = it.place.ifEmpty { L.t("إذاعة أونلاين", "Online radio") }) }
        Music.start(a, list, pos)
    }

    private fun paintBar() {
        val t = Music.current
        val online = t?.uri?.scheme?.startsWith("http") == true
        bar.visibility = if (online) View.VISIBLE else View.GONE
        if (!online) return
        barTitle.text = "📡  " + t!!.name + if (!Music.playing && Music.duration == 0L) "   …" else ""
        barPlay.text = if (Music.playing) "❚❚" else "▶"
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(p: Int) = items[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, convert: View?, parent: ViewGroup?): View {
            val s = items[p]
            val v = (convert as? LinearLayout) ?: LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(10), dp(14), dp(10)); minimumHeight = dp(92)
                addView(text("", 19f, ink, true).apply { maxLines = 2; textDirection = View.TEXT_DIRECTION_FIRST_STRONG })
                addView(text("", 14f, muted).apply { maxLines = 1; textDirection = View.TEXT_DIRECTION_FIRST_STRONG })
            }
            val playing = Music.current?.uri?.toString() == s.url
            v.background = round(if (playing) Color.parseColor("#2A1416") else card, 16, if (playing) red else line)
            (v.getChildAt(0) as TextView).apply { text = (if (isFav(s)) "♥ " else "") + s.name; setTextColor(if (playing) red else ink) }
            (v.getChildAt(1) as TextView).text = listOf(s.place, s.tags).filter { it.isNotBlank() }.joinToString(" · ")
            return v
        }
    }
}
