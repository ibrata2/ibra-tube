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
    private val root = FrameLayout(a)
    val view: View get() = root
    private var full: View? = null
    var demo = false   // screenshots on the emulator (no car service there)

    private val ink = Color.parseColor("#F2F2F4")
    private val muted = Color.parseColor("#A0A0AA")
    private val red = Color.parseColor("#D7141F")
    private val card = Color.parseColor("#1A1A1F")
    private val line = Color.parseColor("#2C2C33")

    private lateinit var freqText: TextView
    private lateinit var stateText: TextView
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
        NxCar.listen(onCar)
        NxCar.connect(a)
        paint()
    }

    private val useFull: Boolean get() = demo || NxCar.installed(a)

    private fun build(): View {
        val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(16), dp(10), dp(16), dp(12)) }

        // ---- left: the frequency, the dial and the big buttons ----
        val left = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = round(card, 22, line); setPadding(dp(16), dp(10), dp(16), dp(14))
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val top = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL }
        freqText = text("98.10", 64f, ink, true).apply { typeface = Typeface.create("sans-serif-light", Typeface.BOLD) }
        top.addView(freqText)
        top.addView(text("  MHz  FM", 20f, red, true).apply { setPadding(0, 0, 0, dp(14)) })
        left.addView(top)
        stateText = text("", 16f, muted).apply { gravity = Gravity.CENTER }
        left.addView(stateText)

        dial = SeekBar(a).apply {
            max = (10800 - 8750) / 10
            progressTintList = android.content.res.ColorStateList.valueOf(red)
            thumbTintList = android.content.res.ColorStateList.valueOf(red)
            setPadding(dp(26), dp(16), dp(26), dp(16))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) freqText.text = fmText(8750 + p * 10) }
                override fun onStartTrackingTouch(s: SeekBar) { dragging = true }
                override fun onStopTrackingTouch(s: SeekBar) { dragging = false; tune(8750 + s.progress * 10) }
            })
        }
        left.addView(dial, LinearLayout.LayoutParams(MATCH_PARENT, dp(64)))
        val scale = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(26), 0, dp(26), dp(6)) }
        listOf("87.5", "92", "96", "100", "104", "108").forEachIndexed { i, s ->
            scale.addView(text(s, 13f, muted).apply { gravity = if (i == 0) Gravity.START else if (i == 5) Gravity.END else Gravity.CENTER }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        left.addView(scale, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val keys = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun key(v: View, w: Int) = keys.addView(v, LinearLayout.LayoutParams(dp(w), dp(84)).apply { marginStart = dp(5); marginEnd = dp(5) })
        key(btn("", 24f, Color.parseColor("#2C2C33")) { seek(false) }.also { SkipIcon.on(it, false) }, 92)
        key(btn("−", 40f, Color.parseColor("#2C2C33")) { step(false) }, 84)
        powerBtn = btn("", 38f, red) { power() }
        powerBtn.background = android.graphics.drawable.LayerDrawable(arrayOf(powerBg, PowerIcon()))
        key(powerBtn, 104)
        key(btn("+", 40f, Color.parseColor("#2C2C33")) { step(true) }, 84)
        key(btn("", 24f, Color.parseColor("#2C2C33")) { seek(true) }.also { SkipIcon.on(it, true) }, 92)
        left.addView(keys, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })

        val more = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        favBtn = btn("♡  " + L.t("مفضلة", "Favourite"), 19f, Color.parseColor("#2C2C33")) { toggleFav() }
        scanBtn = btn("🔍  " + L.t("بحث كل المحطات", "Search all stations"), 19f, Color.parseColor("#2C2C33")) { scan() }
        more.addView(favBtn, LinearLayout.LayoutParams(0, dp(70), 1f).apply { marginEnd = dp(8) })
        more.addView(scanBtn, LinearLayout.LayoutParams(0, dp(70), 1.4f))
        left.addView(more, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
        row.addView(left, LinearLayout.LayoutParams(0, MATCH_PARENT, 1.35f))

        // ---- right: favourites / stations found ----
        val right = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        val tabs = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
        tabFav = btn("♥  " + L.t("المفضلة", "Favourites"), 18f, red) { showFav = true; paint() }
        tabFound = btn("📻  " + L.t("المحطات", "Stations"), 18f, card) { showFav = false; paint() }
        tabs.addView(tabFav, LinearLayout.LayoutParams(0, dp(62), 1f).apply { marginEnd = dp(8) })
        tabs.addView(tabFound, LinearLayout.LayoutParams(0, dp(62), 1f))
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

    private fun freq() = if (demo) demoFreq else NxCar.Radio.freq
    private fun favs() = if (demo) demoFav else NxCar.Radio.favorites
    private fun found() = if (demo) demoFound else NxCar.Radio.found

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
            val chip = btn(fmText(st), 26f, if (now) red else card) { tune(st) }.apply {
                if (showFav) setOnLongClickListener { if (demo) { demoFav.remove(st); paint() } else NxCar.Radio.favorite(st, false); true }
            }
            grid.addView(chip, GridLayout.LayoutParams().apply { width = w; height = dp(72); setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
    }
}
