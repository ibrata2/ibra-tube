package com.ibrata2.ibratube

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import org.videolan.libvlc.util.VLCVideoLayout

/** The video in full screen (the same player as the Videos page's box): big buttons over the picture. */
class VideoActivity : Activity() {
    companion object { @Volatile var showing = false }

    private val red = Color.parseColor("#D7141F")
    private lateinit var surface: VLCVideoLayout
    private lateinit var controls: View
    private lateinit var titleView: TextView
    private lateinit var seek: SeekBar
    private lateinit var now: TextView
    private lateinit var total: TextView
    private lateinit var playBtn: TextView
    private lateinit var scaleBtn: TextView
    private val ui = Handler(Looper.getMainLooper())
    private var dragging = false

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
    private fun circle(c: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c) }
    private fun big(s: String, size: Float, bg: Int, click: () -> Unit) = TextView(this).apply {
        text = s; textSize = size; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
        background = circle(bg); isClickable = true; setOnClickListener { click(); showControls() }
    }

    private val tick = object : Runnable {
        override fun run() {
            val d = Video.duration
            if (!dragging && d > 0) {
                seek.max = d.toInt(); seek.progress = Video.position.toInt()
                now.text = fmtTime(Video.position); total.text = fmtTime(d)
            }
            playBtn.text = if (Video.playing) "❚❚" else "▶"
            titleView.text = Video.current?.name?.substringBeforeLast('.') ?: ""
            ui.postDelayed(this, 500)
        }
    }
    private val hide = Runnable { controls.visibility = View.GONE; immersive() }
    private fun fillText() = if (Video.fill) L.t("الصورة كاملة", "Whole picture") else L.t("ملء الشاشة", "Fill the screen")
    private val changed = { scaleBtn.text = fillText(); if (Video.current == null) finish() }
    private val error: (String) -> Unit = { m -> android.widget.Toast.makeText(this, m, android.widget.Toast.LENGTH_SHORT).show() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Video.current == null) { finish(); return }
        showing = true
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        surface = VLCVideoLayout(this)
        root.addView(surface, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val touch = View(this).apply { setOnClickListener { if (controls.visibility == View.VISIBLE) { controls.visibility = View.GONE; immersive() } else showControls() } }
        root.addView(touch, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        val c = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#66000000")) }
        controls = c
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        // back to the small box of the page
        top.addView(big("", 26f, Color.parseColor("#77000000")) { finish() }.also { FullIcon.on(it, false) }, LinearLayout.LayoutParams(dp(76), dp(76)))
        titleView = TextView(this).apply { textSize = 22f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; maxLines = 1; setPadding(dp(16), 0, dp(16), 0); textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
        top.addView(titleView, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        // the picture: whole picture (bars) or filling the screen
        scaleBtn = TextView(this).apply {
            textSize = 18f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setPadding(dp(18), 0, dp(18), 0)
            background = GradientDrawable().apply { cornerRadius = dp(30).toFloat(); setColor(Color.parseColor("#77000000")) }
            setOnClickListener { Video.toggleFill(); showControls() }
        }
        top.addView(scaleBtn, LinearLayout.LayoutParams(WRAP_CONTENT, dp(60)))
        c.addView(top, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))

        val mid = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        fun gap() = mid.addView(View(this), LinearLayout.LayoutParams(dp(28), 1))
        mid.addView(big("", 30f, Color.parseColor("#55FFFFFF")) { Video.prev() }.also { SkipIcon.on(it, false) }, LinearLayout.LayoutParams(dp(88), dp(88))); gap()
        mid.addView(big("-10", 22f, Color.parseColor("#55FFFFFF")) { Video.skip(-10_000) }, LinearLayout.LayoutParams(dp(88), dp(88))); gap()
        playBtn = big("❚❚", 38f, red) { Video.toggle() }
        mid.addView(playBtn, LinearLayout.LayoutParams(dp(120), dp(120))); gap()
        mid.addView(big("+10", 22f, Color.parseColor("#55FFFFFF")) { Video.skip(10_000) }, LinearLayout.LayoutParams(dp(88), dp(88))); gap()
        mid.addView(big("", 30f, Color.parseColor("#55FFFFFF")) { Video.next() }.also { SkipIcon.on(it, true) }, LinearLayout.LayoutParams(dp(88), dp(88)))
        c.addView(mid, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(20))
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        now = TextView(this).apply { textSize = 20f; setTextColor(Color.WHITE) }
        total = TextView(this).apply { textSize = 20f; setTextColor(Color.WHITE) }
        seek = SeekBar(this).apply {
            progressTintList = android.content.res.ColorStateList.valueOf(red)
            thumbTintList = android.content.res.ColorStateList.valueOf(red)
            setPadding(dp(24), dp(16), dp(24), dp(16))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) now.text = fmtTime(p.toLong()) }
                override fun onStartTrackingTouch(s: SeekBar) { dragging = true; ui.removeCallbacks(hide) }
                override fun onStopTrackingTouch(s: SeekBar) { dragging = false; Video.seek(s.progress.toLong()); showControls() }
            })
        }
        bottom.addView(now)
        bottom.addView(seek, LinearLayout.LayoutParams(0, dp(56), 1f))
        bottom.addView(total)
        bottom.addView(big("", 24f, Color.parseColor("#77000000")) { finish() }.also { FullIcon.on(it, false) }, LinearLayout.LayoutParams(dp(64), dp(64)).apply { marginStart = dp(14) })
        c.addView(bottom, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        root.addView(c, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        setContentView(root)

        scaleBtn.text = fillText()
        Video.attach(this, surface)
        Video.watch(changed)
        showControls()
        ui.post(tick)
    }

    private fun showControls() {
        controls.visibility = View.VISIBLE
        ui.removeCallbacks(hide)
        ui.postDelayed(hide, 4500)
    }

    @Suppress("DEPRECATION")
    private fun immersive() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    override fun onResume() {
        super.onResume(); Video.onError = error
        if (::surface.isInitialized) { Video.attach(this, surface); showControls() }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = Wheel.key(event) || super.dispatchKeyEvent(event)

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { Video.skip(10_000); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { Video.skip(-10_000); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onPause() {
        super.onPause()
        if (Video.onError === error) Video.onError = null
        Video.save()
        // leaving to another app (not back to the page): stop the picture
        if (!isFinishing) Video.background()   // another app on the screen: the sound goes on
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        if (::surface.isInitialized) { Video.unwatch(changed); Video.detach(surface) }
        showing = false
        super.onDestroy()
    }
}
