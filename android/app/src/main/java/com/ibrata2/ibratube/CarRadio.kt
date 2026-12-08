package com.ibrata2.ibratube

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

/** The Radio page. On Yunovo head units (the Pioneer Y6…) it is a full FM radio inside the app: dial, ±0.1,
 * seek, search all stations, favourites, all through the screen's own car service. Elsewhere it shows the
 * old page that opens the car's radio app. */
class RadioPage(private val a: Activity) {
    private val launcher by lazy { RadioLauncher(a) }
    private val online by lazy { OnlineRadio(a) }
    private val outer = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private val root = FrameLayout(a)
    private val onlineBox = FrameLayout(a)
    val view: View get() = outer
    private var onlineMode = false
    private lateinit var segFm: TextView
    private lateinit var segNet: TextView
    private var full: View? = null
    var demo = false   // screenshots on the emulator (no car service there)

    private val ink = Color.parseColor("#F2F2F4")
    private val muted = Color.parseColor("#A0A0AA")
    private val red = Color.parseColor("#D7141F")
    private val card = Color.parseColor("#1A1A1F")
    private val line = Color.parseColor("#2C2C33")

    private lateinit var freqText: TextView
    private lateinit var stateText: TextView
    private lateinit var nameText: TextView
    private lateinit var nameBtn: TextView
    private lateinit var dial: SeekBar
    private lateinit var powerBtn: TextView
    private val powerBg by lazy { round(red, 20) }
    private lateinit var favBtn: TextView
    private lateinit var scanBtn: TextView
    private lateinit var tabFav: TextView
    private lateinit var tabFound: TextView
    private lateinit var grid: GridLayout
    private var showFav = true
    private var dragging = false
    private val demoFound = listOf(8800, 9050, 9330, 9500, 9810, 10050, 10230, 10480)
    private var demoFav = mutableListOf(9050, 9810, 10230)
    private var demoFreq = 9810

    private val onCar: (String, Bundle) -> Unit = { _, _ -> paint() }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), a.resources.displayMetrics).toInt()
    private fun round(c: Int, r: Int = 18, stroke: Int? = null) = GradientDrawable().apply { setColor(c); cornerRadius = dp(r).toFloat(); if (stroke != null) setStroke(dp(1), stroke) }
    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(a).apply {
        text = s; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private fun btn(s: String, size: Float, bg: Int, click: () -> Unit) = TextView(a).apply {
        text = s; textSize = size; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        background = round(bg, 20, if (bg == card) line else null); isClickable = true; setOnClickListener { click() }
    }

    init {
        // the two sections: the antenna radio and the internet stations
        val seg = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(dp(16), dp(8), dp(16), 0) }
        segFm = btn("📻  " + L.t("راديو FM (الاريل)", "FM radio (antenna)"), 18f, red) { section(false) }
        segNet = btn("🌐  " + L.t("إذاعات أونلاين (عراقية وعربية)", "Online stations (Iraqi & Arab)"), 18f, card) { section(true) }
        seg.addView(segFm, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(8) })
        seg.addView(segNet, LinearLayout.LayoutParams(0, dp(52), 1.25f))
        outer.addView(seg, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        outer.addView(root, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        outer.addView(onlineBox, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        onlineBox.visibility = View.GONE
        NxCar.listen(onCar)
        NxCar.connect(a)
        paint()
    }

    /** Switch between the FM radio and the online stations (warns that the internet is needed). */
    fun section(net: Boolean) {
        if (net && onlineBox.childCount == 0) onlineBox.addView(online.view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val entering = net && !onlineMode
        onlineMode = net
        root.visibility = if (net) View.GONE else View.VISIBLE
        onlineBox.visibility = if (net) View.VISIBLE else View.GONE
        (segFm.background as GradientDrawable).setColor(if (!net) red else card)
        (segNet.background as GradientDrawable).setColor(if (net) red else card)
        if (entering) online.opened()
        if (!net) paint()
    }

    private val useFull: Boolean get() = demo || NxCar.installed(a)

    private fun build(): View {
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(16), dp(8), dp(16), dp(10)) }

        // ---- left: the frequency, the dial and the big buttons ----
        val left = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = round(card, 22, line); setPadding(dp(16), dp(4), dp(16), dp(10))
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val top = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL }
        freqText = text("98.10", 54f, ink, true).apply { typeface = Typeface.create("sans-serif-light", Typeface.BOLD) }
        top.addView(freqText)
        top.addView(text("  MHz  FM", 20f, red, true).apply { setPadding(0, 0, 0, dp(12)) })
        left.addView(top)
        nameText = text("", 21f, ink, true).apply { gravity = Gravity.CENTER; maxLines = 1; textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
        left.addView(nameText, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        stateText = text("", 15f, muted).apply { gravity = Gravity.CENTER }
        left.addView(stateText)

        dial = SeekBar(a).apply {
            max = (10800 - 8750) / 10
            progressTintList = android.content.res.ColorStateList.valueOf(red)
            thumbTintList = android.content.res.ColorStateList.valueOf(red)
            setPadding(dp(26), dp(10), dp(26), dp(10))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) freqText.text = fmText(8750 + p * 10) }
                override fun onStartTrackingTouch(s: SeekBar) { dragging = true }
                override fun onStopTrackingTouch(s: SeekBar) { dragging = false; tune(8750 + s.progress * 10) }
            })
        }
        left.addView(dial, LinearLayout.LayoutParams(MATCH_PARENT, dp(50)))
        val scale = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(26), 0, dp(26), dp(6)) }
        listOf("87.5", "92", "96", "100", "104", "108").forEachIndexed { i, s ->
            scale.addView(text(s, 13f, muted).apply { gravity = if (i == 0) Gravity.START else if (i == 5) Gravity.END else Gravity.CENTER }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        left.addView(scale, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val keys = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun key(v: View, w: Int) = keys.addView(v, LinearLayout.LayoutParams(dp(w), dp(72)).apply { marginStart = dp(5); marginEnd = dp(5) })
        key(btn("", 24f, Color.parseColor("#2C2C33")) { seek(false) }.also { SkipIcon.on(it, false) }, 92)
        key(btn("−", 40f, Color.parseColor("#2C2C33")) { step(false) }, 84)
        powerBtn = btn("", 38f, red) { power() }
        powerBtn.background = android.graphics.drawable.LayerDrawable(arrayOf(powerBg, PowerIcon()))
        key(powerBtn, 104)
        key(btn("+", 40f, Color.parseColor("#2C2C33")) { step(true) }, 84)
        key(btn("", 24f, Color.parseColor("#2C2C33")) { seek(true) }.also { SkipIcon.on(it, true) }, 92)
        left.addView(keys, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2) })

        val more = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        favBtn = btn("♡  " + L.t("مفضلة", "Favourite"), 18f, Color.parseColor("#2C2C33")) { toggleFav() }
        nameBtn = btn("✎  " + L.t("الاسم", "Name"), 18f, Color.parseColor("#2C2C33")) { rename(freq()) }
        scanBtn = btn("🔍  " + L.t("بحث كل المحطات", "Search all stations"), 18f, Color.parseColor("#2C2C33")) { scan() }
        more.addView(favBtn, LinearLayout.LayoutParams(0, dp(60), 1f).apply { marginEnd = dp(8) })
        more.addView(nameBtn, LinearLayout.LayoutParams(0, dp(60), 0.85f).apply { marginEnd = dp(8) })
        more.addView(scanBtn, LinearLayout.LayoutParams(0, dp(60), 1.45f))
        left.addView(more, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        row.addView(left, LinearLayout.LayoutParams(0, MATCH_PARENT, 1.35f))

        // ---- right: favourites / stations found ----
        val right = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        val tabs = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        tabFav = btn("♥  " + L.t("المفضلة", "Favourites"), 17f, red) { showFav = true; paint() }
        tabFound = btn("📻  " + L.t("المحطات", "Stations"), 17f, card) { showFav = false; paint() }
        tabs.addView(tabFav, LinearLayout.LayoutParams(0, dp(56), 1f).apply { marginEnd = dp(6) })
        tabs.addView(tabFound, LinearLayout.LayoutParams(0, dp(56), 1f).apply { marginEnd = dp(6) })
        tabs.addView(btn("🌐", 24f, Color.parseColor("#2C2C33")) { online() }, LinearLayout.LayoutParams(dp(56), dp(56)))
        right.addView(tabs)
        grid = GridLayout(a).apply { columnCount = 2 }
        right.addView(ScrollView(a).apply { addView(grid); setPadding(0, dp(10), 0, 0) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        row.addView(right, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        return row
    }

    // ---------- actions ----------

    private fun tune(f: Int) { if (demo) { demoFreq = f; paint() } else NxCar.Radio.tune(f) }
    private fun step(up: Boolean) { if (demo) tune(demoFreq + if (up) 10 else -10) else NxCar.Radio.step(up) }
    private fun seek(up: Boolean) { if (!demo) NxCar.Radio.seek(up) }
    private fun power() { if (!demo) NxCar.Radio.power(!NxCar.Radio.on) }
    private fun scan() { if (!demo) NxCar.Radio.scanAll(!NxCar.Radio.searching) }
    private fun toggleFav() {
        val f = freq()
        if (demo) { if (f in demoFav) demoFav.remove(f) else demoFav.add(0, f); paint(); return }
        NxCar.Radio.favorite(f, f !in NxCar.Radio.favorites)
    }

    private fun dialog() = android.app.AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
    private fun toast(s: String) = android.widget.Toast.makeText(a, s, android.widget.Toast.LENGTH_LONG).show()

    /** Write a name for a station. */
    private fun rename(f: Int) {
        val e = android.widget.EditText(a).apply {
            setText(Prefs.radioName(f) ?: ""); textSize = 22f; setSingleLine(); selectAll()
            hint = L.t("اسم الإذاعة", "Station name")
        }
        val box = FrameLayout(a).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(e) }
        dialog().setTitle(fmText(f) + " FM").setView(box)
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ -> Prefs.setRadioName(f, e.text.toString()); paint() }
            .setNeutralButton(L.t("مسح الاسم", "Clear")) { _, _ -> Prefs.setRadioName(f, null); paint() }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
        e.requestFocus()
    }

    /** Long press on a station: name, favourite, delete. */
    private fun menu(f: Int) {
        val fav = f in favs()
        val hidden = Prefs.radioHidden
        val items = mutableListOf<Pair<String, () -> Unit>>(
            ("✎  " + L.t("كتابة اسم", "Write a name")) to { rename(f) },
            (if (fav) "♡  " + L.t("شيلها من المفضلة", "Remove from favourites") else "♥  " + L.t("أضفها للمفضلة", "Add to favourites")) to {
                if (demo) { if (fav) demoFav.remove(f) else demoFav.add(0, f); paint() } else NxCar.Radio.favorite(f, !fav)
            },
            ("🗑  " + L.t("حذف المحطة (ما تطلع بالقوائم)", "Delete the station (hide it)")) to {
                Prefs.radioHidden = hidden + f
                if (fav) { if (demo) demoFav.remove(f) else NxCar.Radio.favorite(f, false) }
                paint()
            },
        )
        if (hidden.isNotEmpty()) items += ("↺  " + L.t("إرجاع المحطات المحذوفة", "Bring back deleted stations") + " (${hidden.size})") to { Prefs.radioHidden = emptySet(); paint() }
        dialog().setTitle(fmText(f) + " FM" + (Prefs.radioName(f)?.let { "  ·  $it" } ?: ""))
            .setItems(items.map { it.first }.toTypedArray()) { _, w -> items[w].second() }.show()
    }

    /** Look up the stations of the user's city online: names + frequencies, save them as favourites. */
    private fun online() {
        val keys = RadioNames.cities.keys.toList()
        val names = keys.map { (if (L.ar) RadioNames.cities[it] else it) ?: it }.toTypedArray()
        dialog().setTitle(L.t("🌐 إذاعات منطقتك — اختر المدينة", "🌐 Stations of your area — choose the city"))
            .setSingleChoiceItems(names, keys.indexOf(Prefs.radioCity).coerceAtLeast(0)) { d, w ->
                d.dismiss(); Prefs.radioCity = keys[w]; lookUp(keys[w], names[w])
            }.show()
    }

    private fun lookUp(city: String, title: String) {
        val msg = text(L.t("جاري البحث بالإنترنت عن إذاعات ", "Searching online for the stations of ") + title + "…", 20f, ink).apply { setPadding(dp(24), dp(24), dp(24), dp(24)) }
        val wait = dialog().setView(msg).setCancelable(true).show()
        Thread {
            val list = try { RadioNames.city("iq", city) { done, total -> a.runOnUiThread { msg.text = L.t("جاري البحث… ", "Searching… ") + "$done / $total" } } } catch (_: Throwable) { emptyList() }
            a.runOnUiThread {
                try { wait.dismiss() } catch (_: Throwable) { }
                if (list.isEmpty()) { toast(L.t("ما لكيت إذاعات لهالمدينة — تأكد من الإنترنت أو جرّب مدينة ثانية", "No stations found — check the internet or try another city")); return@runOnUiThread }
                Prefs.setOnlineNames(Prefs.onlineNames + list.associate { it.freq to it.name })
                showFound(title, list)
                paint()
            }
        }.start()
    }

    private fun showFound(title: String, list: List<RadioNames.Station>) {
        val rows = list.map { fmText(it.freq) + "   " + it.name }.toTypedArray()
        val pick = BooleanArray(list.size) { list[it].freq !in Prefs.radioHidden }
        dialog().setTitle(L.t("إذاعات ", "Stations of ") + title + " (${list.size})")
            .setMultiChoiceItems(rows, pick) { _, w, on -> pick[w] = on }
            .setPositiveButton(L.t("♥ حفظ المختارة بالمفضلة", "♥ Save the chosen ones")) { _, _ ->
                val chosen = list.filterIndexed { i, _ -> pick[i] }.map { it.freq }
                if (demo) { demoFav = (chosen + demoFav).distinct().toMutableList() }
                else chosen.sortedDescending().forEach { NxCar.Radio.favorite(it, true) }   // each one goes first: end up in order
                showFav = true; paint()
                toast(L.t("انحفظت ", "Saved ") + chosen.size + L.t(" إذاعة بالمفضلة", " stations to favourites"))
            }
            .setNeutralButton(L.t("الأسماء بس", "Names only")) { _, _ -> paint() }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
    }

    private fun freq() = if (demo) demoFreq else NxCar.Radio.freq
    private fun favs() = if (demo) demoFav else NxCar.Radio.favorites
    private fun found() = if (demo) demoFound.filter { it !in Prefs.radioHidden } else NxCar.Radio.found

    // ---------- drawing ----------

    fun paint() {
        if (!useFull) {
            if (root.childCount == 0 || root.getChildAt(0) !== launcher.view) { root.removeAllViews(); root.addView(launcher.view) }
            launcher.paint(); return
        }
        if (full == null) { full = build(); root.removeAllViews(); root.addView(full, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
        val f = freq()
        val on = demo || NxCar.Radio.on
        val searching = !demo && NxCar.Radio.searching
        if (!dragging) { freqText.text = fmText(f); dial.progress = ((f - 8750) / 10).coerceIn(0, dial.max) }
        freqText.setTextColor(if (on) ink else muted)
        stateText.text = when {
            !demo && !NxCar.available -> L.t("يتصل براديو السيارة…", "Connecting to the car radio…")
            searching -> L.t("جاري البحث عن المحطات…", "Searching for stations…")
            !on -> L.t("الراديو مطفي — اضغط زر التشغيل الأحمر", "Radio off — tap the power button")
            else -> L.t("راديو السيارة · FM فقط بهذا الجهاز", "Car radio · this unit has FM only")
        }
        powerBg.setColor(if (on) red else Color.parseColor("#2C2C33"))
        val isFav = f in favs()
        favBtn.text = (if (isFav) "♥  " else "♡  ") + L.t("مفضلة", "Favourite")
        nameText.text = Prefs.radioName(f) ?: ""
        nameText.visibility = if (nameText.text.isEmpty()) View.GONE else View.VISIBLE
        (favBtn.background as GradientDrawable).setColor(if (isFav) red else Color.parseColor("#2C2C33"))
        scanBtn.text = if (searching) "■  " + L.t("إيقاف البحث", "Stop searching") else "🔍  " + L.t("بحث كل المحطات", "Search all stations")
        (tabFav.background as GradientDrawable).setColor(if (showFav) red else card)
        (tabFound.background as GradientDrawable).setColor(if (!showFav) red else card)
        tabFav.text = "♥  " + L.t("المفضلة", "Favourites") + " (${favs().size})"
        tabFound.text = "📻  " + L.t("المحطات", "Stations") + " (${found().size})"

        grid.removeAllViews()
        val list = if (showFav) favs() else found()
        if (list.isEmpty()) {
            grid.addView(text(if (showFav) L.t("ماكو مفضلة بعد — اضغط ♡ مفضلة على أي محطة", "No favourites yet — tap ♡ on a station")
                              else L.t("اضغط «بحث كل المحطات»", "Tap “Search all stations”"), 17f, muted).apply { setPadding(dp(6), dp(20), dp(6), 0) },
                GridLayout.LayoutParams().apply { columnSpec = GridLayout.spec(0, 2); width = dp(380) })
            return
        }
        val w = (grid.width.takeIf { it > 0 } ?: dp(380)) / 2 - dp(8)
        for (st in list) {
            val now = st == f
            val nm = Prefs.radioName(st)
            val label = android.text.SpannableString(fmText(st) + if (nm != null) "\n" + nm else "")
            if (nm != null) {
                val at = fmText(st).length + 1
                label.setSpan(android.text.style.RelativeSizeSpan(0.6f), at, label.length, 0)
                label.setSpan(android.text.style.StyleSpan(Typeface.NORMAL), at, label.length, 0)
            }
            val chip = btn("", 24f, if (now) red else card) { tune(st) }.apply {
                text = label; maxLines = 2; setLineSpacing(0f, 0.9f)
                setOnLongClickListener { menu(st); true }
            }
            grid.addView(chip, GridLayout.LayoutParams().apply { width = w; height = dp(72); setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
    }
}
