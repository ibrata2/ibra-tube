package com.ibrata2.ibratube

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** The car's own FM/AM radio (local, no internet). Android lets only the head unit's built-in radio app drive the
 * tuner, so this page finds that app and opens it with one big button. */
class RadioLauncher(private val a: Activity) {
    private val card = Color.parseColor("#1A1A1F")
    private val line = Color.parseColor("#2C2C33")
    private val ink = Color.parseColor("#F2F2F4")
    private val muted = Color.parseColor("#A0A0AA")
    private val red = Color.parseColor("#D7141F")
    private val prefs = a.getSharedPreferences("radio", Activity.MODE_PRIVATE)

    /** Radio apps of the common head-unit makers (FYT, Topway, MTCx, Microntek, Autochips, Allwinner, Rockchip…). */
    private val known = listOf(
        "com.syu.radio", "com.fyt.radio", "com.ts.radio", "com.tw.radio", "com.topway.radio", "com.microntek.radio",
        "com.hct.radio", "com.autochips.radio", "com.android.fmradio", "com.mediatek.fmradio", "com.car.radio",
        "com.xy.radio", "com.nwd.radio", "com.qf.radio", "com.zxy.radio", "com.ex.radio", "com.carletter.radio",
        "com.bt.radio", "com.lsec.radio", "com.ykq.radio", "com.android.radio", "com.cyanogenmod.fmradio",
    )

    private val appName = text("", 22f, ink, true).apply { gravity = Gravity.CENTER }
    private val appIcon = ImageView(a)
    private val hint = text("", 16f, muted).apply { gravity = Gravity.CENTER }
    val view: View

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), a.resources.displayMetrics).toInt()
    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(a).apply {
        text = s; setTextColor(color); textSize = size; if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private fun big(s: String, bg: Int, fg: Int, size: Float, click: () -> Unit) = TextView(a).apply {
        text = s; setTextColor(fg); textSize = size; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        background = GradientDrawable().apply { setColor(bg); cornerRadius = dp(22).toFloat(); if (bg == card) setStroke(dp(1), line) }
        isClickable = true; setOnClickListener { click() }
    }

    init {
        val root = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(dp(24), dp(16), dp(24), dp(16)) }

        // left: the big FM / AM buttons
        val left = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        left.addView(ImageView(a).apply { setImageResource(R.drawable.ic_radio) }, LinearLayout.LayoutParams(dp(120), dp(120)))
        left.addView(text(L.t("راديو السيارة", "Car radio"), 28f, ink, true).apply { gravity = Gravity.CENTER })
        left.addView(text(L.t("FM و AM — بدون إنترنت", "FM and AM — no internet"), 17f, muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(18)) })
        val bands = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        bands.addView(big("FM", red, Color.WHITE, 40f) { open("FM") }, LinearLayout.LayoutParams(dp(190), dp(130)).apply { marginEnd = dp(16) })
        bands.addView(big("AM", card, ink, 40f) { open("AM") }, LinearLayout.LayoutParams(dp(190), dp(130)))
        left.addView(bands)
        root.addView(left, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.2f))

        // right: which radio app of the car is used
        val right = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(20), dp(20), dp(20), dp(20))
            background = GradientDrawable().apply { setColor(card); cornerRadius = dp(22).toFloat(); setStroke(dp(1), line) }
        }
        right.addView(appIcon, LinearLayout.LayoutParams(dp(84), dp(84)))
        right.addView(appName.apply { setPadding(0, dp(10), 0, dp(4)) })
        right.addView(hint.apply { setPadding(0, 0, 0, dp(16)) })
        right.addView(big(L.t("🔄  اختيار تطبيق الراديو", "🔄  Choose the radio app"), Color.parseColor("#26262C"), ink, 18f) { choose() },
            LinearLayout.LayoutParams(MATCH_PARENT, dp(70)))
        root.addView(right, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(24) })
        view = root
        paint()
    }

    private fun launchable(): List<ResolveInfo> =
        a.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)

    /** The chosen app, else a known head-unit radio, else any installed app whose name says radio / FM. */
    private fun radioPackage(): String? {
        val apps = launchable()
        val pkgs = apps.map { it.activityInfo.packageName }.toSet()
        prefs.getString("pkg", null)?.let { if (it in pkgs) return it }
        known.firstOrNull { it in pkgs }?.let { return it }
        return apps.firstOrNull {
            val label = it.loadLabel(a.packageManager).toString()
            val p = it.activityInfo.packageName
            p != a.packageName && (p.contains("radio", true) || p.contains("fm", true) || label.contains("radio", true) ||
                label.contains("راديو") || label.contains("إذاعة") || label.equals("FM", true) || label.contains("收音机"))
        }?.activityInfo?.packageName
    }

    fun paint() {
        val pkg = radioPackage()
        if (pkg == null) {
            appIcon.setImageDrawable(null)
            appName.text = L.t("ما لكينا راديو السيارة", "Car radio app not found")
            hint.text = L.t("اضغط «اختيار تطبيق الراديو» وحدد راديو الشاشة من القائمة", "Tap “Choose the radio app” and pick it from the list")
            return
        }
        val pm = a.packageManager
        try {
            val info = pm.getApplicationInfo(pkg, 0)
            appIcon.setImageDrawable(pm.getApplicationIcon(info))
            appName.text = pm.getApplicationLabel(info)
        } catch (_: Throwable) { appName.text = pkg }
        hint.text = L.t("التبديل بين FM و AM والمحطات المحفوظة داخل راديو السيارة", "Switch FM/AM and presets inside the car radio")
    }

    private fun open(band: String) {
        val pkg = radioPackage()
        if (pkg == null) { choose(); return }
        Music.pause()
        val i = a.packageManager.getLaunchIntentForPackage(pkg)
        if (i == null) { Toast.makeText(a, L.t("ما ينفتح تطبيق الراديو", "The radio app can't be opened"), Toast.LENGTH_SHORT).show(); return }
        // radio apps that understand a band ask get it; the others just open
        i.putExtra("band", band).putExtra("BAND", band).putExtra("type", band.lowercase())
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        a.startActivity(i)
    }

    /** Pick the car's radio app by hand from the installed apps (radio-looking apps first). */
    private fun choose() {
        val pm = a.packageManager
        val apps = launchable().filter { it.activityInfo.packageName != a.packageName }
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .distinctBy { it.second }
            .sortedWith(compareBy({ !(it.second.contains("radio", true) || it.second.contains("fm", true) || it.first.contains("راديو") || it.first.contains("radio", true)) }, { it.first.lowercase() }))
        AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(L.t("اختر راديو السيارة", "Choose the car radio"))
            .setItems(apps.map { it.first }.toTypedArray()) { _, w -> prefs.edit().putString("pkg", apps[w].second).apply(); paint() }
            .show()
    }
}
