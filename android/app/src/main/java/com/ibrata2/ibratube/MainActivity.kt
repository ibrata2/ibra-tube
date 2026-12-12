package com.ibrata2.ibratube

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.webkit.CookieManager
import android.webkit.WebStorage
import com.yausername.youtubedl_android.YoutubeDL
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** IBRA TUBE for the car screen. Pages along the top: Videos and Audio (files on the device, a flash drive, a card or
 * a disk), YouTube (browse, watch, download), the downloader (paste or share a link), my files and settings. */
class MainActivity : Activity() {
    companion object { @Volatile var visible = false }
    private val bg = Color.parseColor("#0E0E11")
    private val card = Color.parseColor("#1A1A1F")
    private val line = Color.parseColor("#2C2C33")
    private val ink = Color.parseColor("#F2F2F4")
    private val muted = Color.parseColor("#A0A0AA")
    private val red = Color.parseColor("#D7141F")
    private val green = Color.parseColor("#4CC26B")

    private lateinit var link: EditText
    private lateinit var active: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var updateBar: TextView
    private lateinit var youtube: YouTubePage
    private lateinit var ytDownload: TextView
    private val pages = mutableListOf<View>()
    private val tabs = mutableListOf<TextView>()
    private var tab = 0
    private var mode = "best"
    private val modeButtons = mutableListOf<Pair<String, TextView>>()
    private val thumbs = HashMap<String, Bitmap?>()
    private val refresh = { render() }
    /** The car app: a wide head-unit screen — menu down the side, the pages laid out side by side, bigger to tap. */
    private val car = true
    private lateinit var listRight: LinearLayout
    private lateinit var videos: LocalPage
    private lateinit var audio: LocalPage
    private lateinit var radio: RadioPage
    private val YT = 3
    private val FILES = 5
    private val drivesChanged = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: Intent) { videos.reload(); audio.reload() }
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
    private fun round(color: Int, radius: Int = 14, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); if (stroke != null) setStroke(dp(1), stroke)
    }
    private fun text(s: String, size: Float = 14f, color: Int = ink, bold: Boolean = false) = TextView(this).apply {
        text = s; setTextColor(color); textSize = size * 1.3f; if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private fun button(s: String, color: Int = card, fg: Int = ink, click: () -> Unit) = TextView(this).apply {
        text = s; setTextColor(fg); textSize = 18f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        setPadding(dp(20), dp(14), dp(20), dp(14)); background = round(color, 14, if (color == card) line else null)
        isClickable = true; setOnClickListener { click() }
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = if (L.ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        mode = Prefs.defaultMode
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        val content = FrameLayout(this)
        videos = LocalPage(this, Local.VIDEO)
        audio = LocalPage(this, Local.AUDIO)
        pages += videos.view
        pages += audio.view
        radio = RadioPage(this)
        pages += radio.view
        pages += youtubePage()
        pages += downloaderPage()
        pages += filesPage()
        pages += settingsPage()
        pages.forEach { content.addView(it, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }

        // the pages along the top: big buttons for the car screen
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(Color.parseColor("#141418"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        nav.addView(ImageView(this).apply { setImageResource(R.drawable.logo) }, LinearLayout.LayoutParams(dp(70), dp(70)).apply { marginEnd = dp(8) })
        listOf(R.drawable.ic_videos to L.t("فيديوهات", "Videos"), R.drawable.ic_audio to L.t("صوتيات", "Audio"), R.drawable.ic_radio to L.t("راديو", "Radio"),
            R.drawable.ic_youtube to "YouTube", R.drawable.ic_download to L.t("المحمّل", "Downloader"),
            R.drawable.ic_files to L.t("ملفاتي", "My files"), R.drawable.ic_settings to L.t("الإعدادات", "Settings")).forEachIndexed { i, (icon, name) ->
            val b = TextView(this).apply {
                text = name; gravity = Gravity.CENTER; textSize = 16f; maxLines = 1
                val d = getDrawable(icon)!!.apply { setBounds(0, 0, dp(46), dp(46)) }
                setCompoundDrawables(null, d, null, null); compoundDrawablePadding = dp(2)
                setPadding(dp(2), dp(6), dp(2), dp(4))
                isClickable = true; setOnClickListener { show(i) }
            }
            tabs += b
            nav.addView(b, LinearLayout.LayoutParams(0, dp(92), 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        }
        root.addView(nav, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(content, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)

        // Android 6 to 9: downloads are written straight into the Download folder
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT <= 28 && !Compat.granted(this, Manifest.permission.WRITE_EXTERNAL_STORAGE))
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 7)
        if (Build.VERSION.SDK_INT >= 33 && !Compat.granted(this, Manifest.permission.POST_NOTIFICATIONS))
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        PlaybackService.onStop = { runOnUiThread { youtube.pause() } }
        show(Prefs.lastTab.coerceIn(0, pages.size - 1))
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED); addAction(Intent.ACTION_MEDIA_UNMOUNTED); addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_EJECT); addDataScheme("file")
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(drivesChanged, filter, RECEIVER_EXPORTED) else registerReceiver(drivesChanged, filter)
        handle(intent)
        if (Downloads.jobs.any { it.status == Job.WAITING }) DownloadService.start(this)
        checkUpdate()
    }

    private fun show(i: Int) {
        tab = i
        Prefs.lastTab = i
        pages.forEachIndexed { k, p -> p.visibility = if (k == i) View.VISIBLE else View.GONE }
        tabs.forEachIndexed { k, t ->
            t.setTextColor(if (k == i) Color.WHITE else muted); t.typeface = if (k == i) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            t.background = if (k == i) round(red, 16) else round(Color.parseColor("#1E1E24"), 16)
        }
        videos.shown(i == 0)
        audio.shown(i == 1)
        if (i == FILES) render()
        if (i == 2) radio.paint()
    }

    /** Steering-wheel buttons while the app is on screen. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = Wheel.key(event) || super.dispatchKeyEvent(event)

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 7) { videos.reload(); audio.reload() }
    }

    override fun onDestroy() {
        try { unregisterReceiver(drivesChanged) } catch (_: Throwable) { }
        super.onDestroy()
    }

    // ---------- YouTube ----------

    private fun youtubePage(): View {
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(Color.parseColor("#141418"))
            setPadding(dp(8), dp(6), dp(8), dp(6)); layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        fun icon(s: String, c: () -> Unit) = bar.addView(text(s, 20f, ink).apply {
            setPadding(dp(22), dp(8), dp(22), dp(8)); isClickable = true; setOnClickListener { c() } })
        youtube = YouTubePage(this) { url -> runOnUiThread { ytDownload.visibility = if (YouTubePage.videoLink(url) != null) View.VISIBLE else View.GONE } }
        icon("‹") { youtube.back() }
        icon("›") { if (youtube.web.canGoForward()) youtube.web.goForward() }
        icon("⟳") { youtube.web.reload() }
        icon("⌂") { youtube.home() }
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        ytDownload = button(L.t("⬇ تحميل", "⬇ Download"), red, Color.WHITE) { downloadFromYouTube() }.apply { visibility = View.GONE; setPadding(dp(14), dp(6), dp(14), dp(6)) }
        bar.addView(ytDownload)
        v.addView(bar)
        v.addView(youtube.web, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        return v
    }

    private fun downloadFromYouTube() {
        val url = YouTubePage.videoLink(youtube.web.url) ?: return
        val keys = arrayOf("best", "1080", "720", "480", "mp3")
        val names = arrayOf(L.t("فيديو — أفضل جودة", "Video — best"), "1080p", "720p", "480p", L.t("صوت MP3", "Audio MP3"))
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(L.t("تحميل هذا الفيديو", "Download this video"))
            .setItems(names) { _, w ->
                Downloads.add(this, Job(url = url, mode = keys[w]))
                DownloadService.start(this)
                toast(L.t("بدأ التحميل — شوفه بـ «ملفاتي»", "Download started — see “My files”"))
            }.show()
    }

    override fun onBackPressed() {
        if (tab == 0 && videos.back()) return
        if (tab == 1 && audio.back()) return
        if (tab == YT && youtube.back()) return
        if (tab != 0) { show(0); return }
        @Suppress("DEPRECATION") super.onBackPressed()
    }

    override fun onStop() {
        super.onStop()
        if (!VideoActivity.showing) Video.background()
        // leaving the app: a YouTube video that plays keeps going (the page is never paused here); nothing playing → no notification
        youtube.isPlaying { playing ->
            if (playing && Prefs.backgroundPlay) {
                youtube.web.postDelayed({ youtube.play() }, 400)
                youtube.web.postDelayed({ youtube.play() }, 1500)
            } else {
                if (!Prefs.backgroundPlay) youtube.pause()
                PlaybackService.stop(this)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        visible = false
        Downloads.unwatch(refresh)
        // started while the app is still on screen (Android does not allow it later); stopped again if nothing plays
        if (Prefs.backgroundPlay && youtube.web.url != null) try { PlaybackService.start(this) } catch (_: Throwable) { }
    }

    override fun onStart() {
        super.onStart()
        PlaybackService.stop(this)
    }

    // ---------- the downloader ----------

    private fun downloaderPage(): View {
        val page = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), 0, dp(8), 0) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), 0) }

        // header: logo, name, "about"
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(ImageView(this).apply { setImageResource(R.drawable.logo) }, LinearLayout.LayoutParams(dp(42), dp(42)))
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, dp(10), 0) }
        names.addView(text("IBRA TUBE", 18f, ink, true))
        names.addView(text(L.t("برمجة وتطوير ابراهيم الخزرجي", "Programmed and developed by Ibrahim Al-Khazraji"), 11.5f, muted))
        head.addView(names, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        head.addView(button("ⓘ") { about() })
        root.addView(head)

        updateBar = button("", red, Color.WHITE) {}.apply { visibility = View.GONE }
        root.addView(updateBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })

        // the link
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = round(card, 16, line); setPadding(dp(14), dp(12), dp(14), dp(14)) }
        box.addView(text(L.t("الصق الرابط", "Paste the link"), 13f, muted))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        link = EditText(this).apply {
            hint = "https://…"; setHintTextColor(muted); setTextColor(ink); textSize = 14f; isSingleLine = true
            inputType = InputType.TYPE_TEXT_VARIATION_URI; imeOptions = EditorInfo.IME_ACTION_GO; textDirection = View.TEXT_DIRECTION_LTR
            background = round(bg, 10, line); setPadding(dp(10), dp(10), dp(10), dp(10))
            setOnEditorActionListener { _, _, _ -> download(); true }
        }
        row.addView(link, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(button(L.t("لصق", "Paste")) { paste(true) }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(8) })
        box.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })

        // the quality
        box.addView(text(L.t("الجودة", "Quality"), 13f, muted).apply { setPadding(0, dp(12), 0, dp(6)) })
        val modes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("best" to L.t("أفضل جودة", "Best"), "1080" to "1080p", "720" to "720p", "480" to "480p", "mp3" to L.t("صوت MP3", "Audio MP3")).forEach { (key, label) ->
            val b = button(label) { mode = key; paintModes() }
            modeButtons.add(key to b)
            modes.addView(b, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(6) })
        }
        box.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(modes) })
        paintModes()
        box.addView(button(L.t("⬇  تحميل", "⬇  Download"), red, Color.WHITE) { download() }.apply { textSize = 16f },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) })
        box.addView(text(L.t("يوتيوب، انستغرام، تيك توك، فيسبوك، X وأي ملف مباشر. تقدر كذلك من أي تطبيق: مشاركة ← IBRA TUBE. يوصلك إشعار من يكمل التحميل.",
            "YouTube, Instagram, TikTok, Facebook, X and any direct file. Or from any app: Share → IBRA TUBE. You get a notification when it's done."), 11.5f, muted).apply { setPadding(0, dp(10), 0, 0) })
        root.addView(box, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })

        // what is downloading now: under the link on the phone, beside it in the car
        val now = if (car) LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(14), dp(16), 0) } else root
        now.addView(text(L.t("جاري التحميل", "Downloading now"), 16f, ink, true).apply { setPadding(0, if (car) 0 else dp(16), 0, dp(8)) })
        active = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(24)) }
        now.addView(ScrollView(this).apply { addView(active) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        if (!car) return root
        page.addView(ScrollView(this).apply { addView(root) }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1.1f))
        page.addView(now, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        return page
    }

    // ---------- my files ----------

    private fun filesPage(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), 0) }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(10)) }
        head.addView(text(L.t("ملفاتي", "My files"), 20f, ink, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        head.addView(button(L.t("حذف المكتملة من القائمة", "Clear finished")) { clearFinished() }.apply { textSize = 16f; setPadding(dp(16), dp(10), dp(16), dp(10)) })
        root.addView(head)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(24)) }
        if (car) {
            // two columns of files on the wide screen
            val cols = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            listRight = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(24)) }
            cols.addView(list, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
            cols.addView(listRight, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
            root.addView(ScrollView(this).apply { addView(cols) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        } else root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        return root
    }

    // ---------- settings ----------

    private fun settingsPage(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(24)) }
        col.addView(text(L.t("الإعدادات", "Settings"), 20f, ink, true).apply { setPadding(0, 0, 0, dp(10)) })
        fun section(s: String) = col.addView(text(s, 13f, muted, true).apply { setPadding(dp(4), dp(14), dp(4), dp(6)) })
        fun item(title: String, value: () -> String, click: (TextView) -> Unit) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = round(card, 12, line); setPadding(dp(14), dp(12), dp(14), dp(12)) }
            r.addView(text(title, 14f, ink), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            val v = text(value(), 13f, red, true)
            r.addView(v)
            r.setOnClickListener { click(v) }
            col.addView(r, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(6) })
        }
        fun choice(title: String, keys: Array<String>, names: Array<String>, get: () -> String, set: (String) -> Unit) =
            item(title, { names[keys.indexOf(get()).coerceAtLeast(0)] }) { v ->
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title)
                    .setSingleChoiceItems(names, keys.indexOf(get())) { d, w -> set(keys[w]); v.text = names[w]; d.dismiss() }.show()
            }
        fun toggle(title: String, get: () -> Boolean, set: (Boolean) -> Unit) =
            item(title, { if (get()) L.t("مفعّل", "On") else L.t("مطفّأ", "Off") }) { v -> set(!get()); v.text = if (get()) L.t("مفعّل", "On") else L.t("مطفّأ", "Off") }

        section(L.t("التحميل", "Downloading"))
        choice(L.t("الجودة الافتراضية", "Default quality"), arrayOf("best", "1080", "720", "480", "mp3"),
            arrayOf(L.t("أفضل جودة", "Best"), "1080p", "720p", "480p", "MP3"), { Prefs.defaultMode }) { Prefs.defaultMode = it; mode = it; paintModes() }
        choice(L.t("جودة MP3", "MP3 quality"), arrayOf("0", "320K", "192K", "128K"),
            arrayOf(L.t("أعلى جودة", "Highest"), "320 kbps", "192 kbps", "128 kbps"), { Prefs.mp3Quality }) { Prefs.mp3Quality = it }
        choice(L.t("أجزاء بنفس الوقت", "Pieces at once"), arrayOf("2", "4", "8", "16"), arrayOf("2", "4", "8", "16"),
            { Prefs.connections.toString() }) { Prefs.connections = it.toInt() }
        toggle(L.t("حفظ الفيديو بالاستوديو تلقائياً", "Save videos to the gallery automatically"), { Prefs.autoGallery }) { Prefs.autoGallery = it }
        toggle(L.t("لصق الرابط من الحافظة تلقائياً", "Paste the link from the clipboard automatically"), { Prefs.autoPaste }) { Prefs.autoPaste = it }
        item(L.t("مكان الملفات", "Where files go"), { "Download/IBRA TUBE" }) { }

        section(L.t("الإشعارات والتشغيل", "Notifications and playback"))
        toggle(L.t("إشعار من يكمل التحميل", "Notify when a download is done"), { Prefs.notify }) { Prefs.notify = it }
        toggle(L.t("يوتيوب يكمل بالخلفية", "YouTube keeps playing in the background"), { Prefs.backgroundPlay }) { Prefs.backgroundPlay = it }

        section(L.t("التحكم بالدركسون", "Steering wheel control"))
        toggle(L.t("أزرار الدركسون (التالي والسابق)", "Steering wheel buttons (next and previous)"), { Wheel.enabled }) { Wheel.enabled = it }
        fun learn(title: String, get: () -> Int, set: (Int) -> Unit) = item(title, { Wheel.keyName(get()) }) { v ->
            val msg = text(L.t("اضغط الزر الآن على الدركسون…", "Press the button on the steering wheel now…"), 20f, ink, true).apply {
                gravity = Gravity.CENTER; setPadding(dp(24), dp(30), dp(24), dp(30)) }
            lateinit var d: AlertDialog
            val got: (Int) -> Unit = { code -> runOnUiThread {
                set(code); v.text = Wheel.keyName(code)
                toast(L.t("تم الحفظ: ", "Saved: ") + Wheel.keyName(code) + " — " + Wheel.lastSource); try { d.dismiss() } catch (_: Throwable) { } } }
            Wheel.learning = got
            Music.claimButtons(this)
            d = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(title).setView(msg)
                .setNegativeButton(L.t("إلغاء", "Cancel")) { _, _ -> }
                .setOnDismissListener { Wheel.learning = null; Music.releaseButtons() }
                .setOnKeyListener { _, code, e -> if (e.action == KeyEvent.ACTION_DOWN && code != KeyEvent.KEYCODE_BACK) Wheel.learning?.let { Wheel.learning = null; it(code) }; code != KeyEvent.KEYCODE_BACK }
                .show()
        }
        learn(L.t("تعليم زر التالي", "Learn the Next button"), { Wheel.nextKey }) { Wheel.nextKey = it }
        learn(L.t("تعليم زر السابق", "Learn the Previous button"), { Wheel.prevKey }) { Wheel.prevKey = it }
        toggle(L.t("اعكس التالي والسابق", "Swap next and previous"), { Wheel.swap }) { Wheel.swap = it }
        choice(L.t("شنو تسوي الأزرار", "What the buttons do"), arrayOf("track", "seek"),
            arrayOf(L.t("الملف التالي / السابق", "Next / previous file"), L.t("تقديم / ترجيع 10 ثواني", "Jump 10 seconds")), { Wheel.mode }) { Wheel.mode = it }
        item(L.t("إرجاع أزرار الدركسون للأصل", "Reset the steering wheel buttons"), { "" }) { Wheel.reset(); toast(L.t("تم", "Done")); recreate() }
        item(L.t("سجل رسائل الشاشة (للفحص)", "The screen's messages (for checking)"), { "" }) {
            val t = android.widget.TextView(this).apply {
                text = (listOf(L.t("آخر زر: ", "Last button: ") + Wheel.lastSource, "") + NxCar.log).joinToString("\n")
                textSize = 14f; setTextColor(Color.WHITE); setPadding(dp(18), dp(10), dp(18), dp(10)); setTextIsSelectable(true)
                textDirection = View.TEXT_DIRECTION_LTR
            }
            android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(L.t("اضغط أزرار الدركسون ثم افتح هذا", "Press the wheel's buttons, then open this"))
                .setView(android.widget.ScrollView(this).apply { addView(t) }).setPositiveButton(L.t("تمام", "OK"), null).show()
        }
        section(L.t("تشغيل السيارة", "The car"))
        toggle(L.t("كمّل التشغيل بعد إطفاء السيارة وتشغيلها (من نفس المكان)", "Continue after the car is turned off and on (from the same place)"), { Prefs.resumeOn }) { Prefs.resumeOn = it }
        // Android 10+ lets an app come back to the screen by itself only with "display over other apps"
        item(L.t("يرجع التطبيق قدامك بعد تشغيل السيارة (بدل راديو الشاشة)", "Come back on screen after the car starts (instead of the screen's radio)"),
            { if (Resume.canComeBack(this)) L.t("مسموح", "Allowed") else L.t("اضغط للسماح", "Tap to allow") }) { v ->
            Resume.askComeBack(this); v.postDelayed({ v.text = if (Resume.canComeBack(this)) L.t("مسموح", "Allowed") else L.t("اضغط للسماح", "Tap to allow") }, 4000)
        }

        section(L.t("للمطوّر", "Developer"))
        item(L.t("تصدير ملفات الشاشة (للراديو والدركسون)", "Export the screen's files (radio and steering wheel)"), { "ZIP" }) { v ->
            v.text = "…"
            Thread {
                val r = try { DevExport.run(this) { m -> runOnUiThread { v.text = m } }.let { L.t("تم ✓ انحفظ بالتنزيلات / IBRA TUBE / ", "Done ✓ saved in Downloads / IBRA TUBE / ") + it.name + "  (" + size(it.length()) + ")" } }
                        catch (e: Throwable) { L.t("فشل: ", "Failed: ") + e.message }
                runOnUiThread {
                    v.text = "ZIP"
                    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert).setMessage(r).setPositiveButton("OK", null).show()
                }
            }.start()
        }

        section("YouTube")
        choice(L.t("صفحة البداية", "Start page"), arrayOf("https://m.youtube.com/", "https://music.youtube.com/"), arrayOf("YouTube", "YouTube Music"),
            { Prefs.youtubeHome }) { Prefs.youtubeHome = it; youtube.home() }
        item(L.t("مسح بيانات يوتيوب (تسجيل الخروج)", "Clear YouTube data (sign out)"), { "" }) {
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
            youtube.web.clearCache(true)
            youtube.home()
            toast(L.t("تم المسح", "Cleared"))
        }

        section(L.t("المحرّك", "Engine"))
        item(L.t("تحديث محرّك التحميل", "Update the download engine"), { "yt-dlp" }) { v ->
            v.text = "…"
            thread {
                val r = try { Engine.await(); YoutubeDL.getInstance().updateYoutubeDL(this, YoutubeDL.UpdateChannel.STABLE); L.t("تم ✓", "Done ✓") }
                        catch (e: Throwable) { L.t("تعذّر", "Failed") }
                runOnUiThread { v.text = r }
            }
        }
        section(L.t("حول", "About"))
        item(L.t("حول التطبيق", "About"), { BuildConfig.VERSION_NAME }) { about() }
        if (car) {
            // the wide screen: settings in a centred column, not stretched across
            val frame = FrameLayout(this)
            frame.addView(col, FrameLayout.LayoutParams(dp(720), WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
            return ScrollView(this).apply { addView(frame) }
        }
        return ScrollView(this).apply { addView(col) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        visible = true
        Downloads.watch(refresh)
        render()
        // back from the settings (permission to read the files): look again
        if (tab == 0 || tab == 1) { videos.reload(); audio.reload() }
        if (link.text.isEmpty() && Prefs.autoPaste) paste(false)
    }

    /** A link shared from another app (YouTube "Share", the browser…) or opened from the test tools. */
    private fun handle(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra("radioDemo", false)) { radio.demo = true; radio.section(false) }
        if (intent.getBooleanExtra("radioOnline", false)) radio.section(true)
        intent.getStringExtra("yt")?.let { u -> youtube.web.loadUrl(u); youtube.web.postDelayed({ youtube.dump() }, 14000) }
        intent.getStringExtra("folder")?.let { f ->
            val page = if (intent.getStringExtra("tab") == "audio") audio else videos
            page.openFolder(java.io.File(f), intent.getIntExtra("play", -1))
        }
        when (intent.getStringExtra("tab")) { "videos" -> show(0); "audio" -> show(1); "radio" -> show(2); "youtube" -> show(YT); "downloader" -> show(4); "files" -> show(FILES); "settings" -> show(6) }
        val shared = intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.dataString ?: return
        val url = Regex("https?://\\S+").find(shared)?.value ?: return
        link.setText(url)
        show(4)
        intent.getStringExtra("mode")?.let { mode = it; paintModes() }
        if (intent.getBooleanExtra("start", false)) download()
    }

    private fun paste(always: Boolean) {
        val clip = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
        val t = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
        val url = Regex("https?://\\S+").find(t)?.value
        if (url != null) link.setText(url) else if (always) Toast.makeText(this, L.t("لا يوجد رابط بالحافظة", "No link on the clipboard"), Toast.LENGTH_SHORT).show()
    }

    private fun paintModes() {
        modeButtons.forEach { (key, b) ->
            val on = key == mode
            b.background = round(if (on) red else card, 12, if (on) null else line)
            b.setTextColor(if (on) Color.WHITE else ink)
        }
    }

    private fun download() {
        val url = Regex("https?://\\S+").find(link.text.toString())?.value
        if (url == null) { Toast.makeText(this, L.t("الصق رابطاً صحيحاً", "Paste a valid link"), Toast.LENGTH_SHORT).show(); return }
        Downloads.add(this, Job(url = url, mode = mode))
        link.setText("")
        DownloadService.start(this)
        Toast.makeText(this, L.t("بدأ التحميل", "Download started"), Toast.LENGTH_SHORT).show()
    }

    private fun clearFinished() {
        synchronized(Downloads.jobs) { Downloads.jobs.removeAll { !it.active } }
        Downloads.save(this)
        render()
    }

    private fun render() {
        val jobs = synchronized(Downloads.jobs) { Downloads.jobs.toList() }
        active.removeAllViews()
        val now = jobs.filter { it.active }
        if (now.isEmpty()) active.addView(text(L.t("لا يوجد تحميل الآن. الملفات المكتملة بـ «ملفاتي».", "Nothing downloading. Finished files are in “My files”."), 13f, muted))
        for (j in now) active.addView(row(j), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(8) })
        list.removeAllViews()
        if (car) listRight.removeAllViews()
        if (jobs.isEmpty()) {
            list.addView(text(L.t("لا توجد ملفات بعد.", "No files yet."), 13f, muted).apply { setPadding(0, dp(8), 0, 0) })
            return
        }
        jobs.forEachIndexed { n, j ->
            val col = if (car && n % 2 == 1) listRight else list
            col.addView(row(j), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(8) })
        }
    }

    private fun row(j: Job): View {
        val outer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; background = round(card, 14, line); setPadding(dp(10), dp(10), dp(12), dp(10)) }
        // small picture: a frame of the video, the picture itself, or an icon
        val pic = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = round(Color.TRANSPARENT, 10) }
        val icon = text(when { j.status != Job.DONE -> "⬇"; Media.isAudio(j.mime) -> "♪"; Media.isVideo(j.mime) -> "▶"; else -> "📄" }, 22f, muted).apply { gravity = Gravity.CENTER }
        val frame = FrameLayout(this).apply { background = round(Color.parseColor("#26262C"), 10) }
        frame.addView(icon, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        frame.addView(pic, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        outer.addView(frame, LinearLayout.LayoutParams(dp(96), dp(96)).apply { marginEnd = dp(10) })
        val uri = j.uri
        if (j.status == Job.DONE && uri != null && (Media.isVideo(j.mime) || j.mime?.startsWith("image/") == true)) {
            if (thumbs.containsKey(uri)) pic.setImageBitmap(thumbs[uri])
            else thread { val b = Media.thumbnail(this, Uri.parse(uri)); thumbs[uri] = b; runOnUiThread { pic.setImageBitmap(b) } }
            frame.setOnClickListener { open(j) }
        }

        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        outer.addView(v, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val name = j.title.ifEmpty { j.url }
        v.addView(text(name, 14f, ink, true).apply { maxLines = 2; textDirection = View.TEXT_DIRECTION_FIRST_STRONG })
        val modeName = when (j.mode) { "mp3" -> "MP3"; "best" -> L.t("أفضل جودة", "Best"); else -> j.mode + "p" }
        val status = when (j.status) {
            Job.WAITING -> L.t("بالانتظار", "Waiting") to muted
            Job.RUNNING -> (j.detail.ifEmpty { L.t("جاري التحميل", "Downloading") }) to red
            Job.DONE -> j.detail to green
            Job.CANCELLED -> L.t("أُلغي", "Cancelled") to muted
            else -> (L.t("فشل: ", "Failed: ") + (j.error ?: "")) to red
        }
        v.addView(text("$modeName · ${status.first}", 12f, status.second).apply { setPadding(0, dp(4), 0, 0); maxLines = 3; textDirection = View.TEXT_DIRECTION_FIRST_STRONG })
        if (j.status == Job.RUNNING) {
            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000; progress = (j.progress * 10).toInt(); isIndeterminate = j.progress <= 0f
                progressTintList = android.content.res.ColorStateList.valueOf(red)
            }
            v.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, dp(10)).apply { topMargin = dp(6) })
        }
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        fun act(s: String, c: () -> Unit) = actions.addView(button(s) { c() }.apply { textSize = 17f; setPadding(dp(20), dp(12), dp(20), dp(12)) },
            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(6) })
        when (j.status) {
            Job.DONE -> {
                act(if (Media.isVideo(j.mime) || Media.isAudio(j.mime)) L.t("▶ تشغيل", "▶ Play") else L.t("فتح", "Open")) { open(j) }
                act(L.t("مشاركة", "Share")) { share(j) }
                act("⋯") { more(j) }
            }
            Job.WAITING, Job.RUNNING -> act(L.t("إلغاء", "Cancel")) { DownloadService.cancel(this, j) }
            else -> {
                act(L.t("إعادة المحاولة", "Retry")) { j.status = Job.WAITING; j.error = null; Downloads.save(this); DownloadService.start(this); render() }
                act(L.t("إزالة", "Remove")) { Downloads.remove(this, j) }
            }
        }
        v.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(actions) })
        return outer
    }

    /** Plays videos and sounds in the app; other files open in the app that handles them. */
    private fun open(j: Job) {
        val uri = j.uri
        if (uri != null && (Media.isVideo(j.mime) || Media.isAudio(j.mime))) {
            val item = Local.Item(j.title.ifEmpty { j.detail.substringBefore(" — ") }, false, uri = Uri.parse(uri), folder = "IBRA TUBE")
            if (Media.isVideo(j.mime)) {
                show(0); Video.start(this, listOf(item), 0)
            } else { Music.start(this, listOf(item), 0); show(1) }
            return
        }
        openWith(j)
    }

    private fun openWith(j: Job) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(j.uri), j.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) {
            toast(L.t("لا يوجد تطبيق يفتح هذا الملف", "No app can open this file"))
        }
    }

    /** Instagram, WhatsApp, Telegram, Bluetooth, Nearby Share… */
    private fun share(j: Job) {
        val i = Intent(Intent.ACTION_SEND).setType(j.mime ?: "*/*").putExtra(Intent.EXTRA_STREAM, Uri.parse(j.uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, L.t("مشاركة", "Share")))
    }

    private fun more(j: Job) {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        items += L.t("فتح بتطبيق آخر", "Open with another app") to { openWith(j) }
        if (Media.isVideo(j.mime)) items += L.t("حفظ بالاستوديو", "Save to the gallery") to {
            thread {
                val ok = try { Media.toGallery(this, Uri.parse(j.uri), j.detail.substringBefore(" — ").ifEmpty { j.title + ".mp4" }, j.mime ?: "video/mp4"); true } catch (_: Throwable) { false }
                runOnUiThread { toast(if (ok) L.t("تم الحفظ بالاستوديو ✓", "Saved to the gallery ✓") else L.t("تعذّر الحفظ", "Couldn't save")) }
            }
        }
        if ((Media.isVideo(j.mime) || Media.isAudio(j.mime)) && j.mime != "audio/mpeg") items += L.t("تحويل إلى MP3", "Convert to MP3") to { toMp3(j) }
        items += L.t("حذف الملف", "Delete the file") to {
            try { contentResolver.delete(Uri.parse(j.uri), null, null) } catch (_: Throwable) { }
            Downloads.remove(this, j)
        }
        items += L.t("إزالة من القائمة فقط", "Remove from the list only") to { Downloads.remove(this, j) }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(j.title).setItems(items.map { it.first }.toTypedArray()) { _, w -> items[w].second() }.show()
    }

    /** A new MP3 next to the video (shown at the top of the list). */
    private fun toMp3(j: Job) {
        val job = Job(url = j.url, mode = "mp3", title = j.title, status = Job.RUNNING, detail = L.t("جاري التحويل إلى MP3…", "Converting to MP3…"))
        Downloads.add(this, job)
        thread {
            try {
                val name = j.detail.substringBefore(" — ").ifEmpty { j.title }
                val mp3 = Media.toMp3(this, Uri.parse(j.uri), name)
                val uri = publishFile(this, mp3, "audio/mpeg")
                job.uri = uri.toString(); job.mime = "audio/mpeg"; job.title = mp3.nameWithoutExtension
                job.status = Job.DONE; job.progress = 100f; job.detail = mp3.name + " — " + size(mp3.length())
                mp3.delete()
            } catch (e: Throwable) {
                job.status = Job.FAILED; job.error = L.t("تعذّر التحويل: ", "Couldn't convert: ") + (e.message ?: ""); job.detail = ""
            }
            Downloads.save(this)
            Downloads.changed()
        }
    }

    private fun about() {
        val msg = L.t(
            "IBRA TUBE ${BuildConfig.VERSION_NAME}\n\nبرمجة وتطوير ابراهيم الخزرجي\n\nالملفات تُحفظ في: التنزيلات / IBRA TUBE\n\nموقع البرامج: ibraprogram.netlify.app\nتيليجرام: t.me/ibraprogram\nتيك توك: ibraprogram",
            "IBRA TUBE ${BuildConfig.VERSION_NAME}\n\nProgrammed and developed by Ibrahim Al-Khazraji\n\nFiles are saved in: Downloads / IBRA TUBE\n\nApps website: ibraprogram.netlify.app\nTelegram: t.me/ibraprogram\nTikTok: ibraprogram")
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(L.t("حول", "About")).setMessage(msg)
            .setPositiveButton(L.t("موقع البرامج", "Website")) { _, _ -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://ibraprogram.netlify.app/"))) }
            .setNeutralButton(L.t("تيليجرام", "Telegram")) { _, _ -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/ibraprogram"))) }
            .setNegativeButton(L.t("تيك توك", "TikTok")) { _, _ -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.tiktok.com/@ibraprogram"))) }
            .show()
    }

    /** A newer version on GitHub: a red bar at the top opens the APK for this phone. */
    private fun checkUpdate() {
        thread {
            try {
                val c = URL("https://api.github.com/repos/ibrata2/ibra-tube/releases/latest").openConnection() as HttpURLConnection
                c.setRequestProperty("Accept", "application/vnd.github+json")
                c.connectTimeout = 15000; c.readTimeout = 15000
                val json = JSONObject(c.inputStream.bufferedReader().readText())
                val latest = json.getString("tag_name").trimStart('v')
                if (!newer(latest, BuildConfig.VERSION_NAME)) return@thread
                val abi = if (Build.SUPPORTED_ABIS.firstOrNull() == "armeabi-v7a") "armv7" else "arm64"
                val assets = json.getJSONArray("assets")
                var apk: String? = null
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val want = "IBRA-TUBE-$abi.apk"
                    if (a.getString("name") == want) apk = a.getString("browser_download_url")
                }
                val target = apk ?: "https://ibraprogram.netlify.app/"
                runOnUiThread {
                    updateBar.text = L.t("⬆  يتوفر إصدار جديد $latest — اضغط للتحميل", "⬆  Version $latest is available — tap to download")
                    updateBar.setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target))) }
                    updateBar.visibility = View.VISIBLE
                }
            } catch (_: Exception) { }
        }
    }

    private fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val p = x.getOrElse(i) { 0 }; val q = y.getOrElse(i) { 0 }
            if (p != q) return p > q
        }
        return false
    }
}
