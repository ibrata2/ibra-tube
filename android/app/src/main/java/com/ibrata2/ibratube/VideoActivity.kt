package com.ibrata2.ibratube

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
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
import android.widget.VideoView

/** The video player for the car screen: big buttons, the next video of the folder starts by itself,
 * and every video continues from where it was stopped. */
class VideoActivity : Activity() {
    companion object {
        var list: List<Local.Item> = emptyList()
        var index = 0
    }

    private val red = Color.parseColor("#D7141F")
    private lateinit var video: StretchVideo
    private lateinit var controls: View
    private lateinit var titleView: TextView
    private lateinit var seek: SeekBar
    private lateinit var now: TextView
    private lateinit var total: TextView
    private lateinit var playBtn: TextView
    private lateinit var scaleBtn: TextView
    private val ui = Handler(Looper.getMainLooper())
    private var dragging = false
    private var fill = false

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
    private fun circle(c: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c) }
    private fun big(s: String, size: Float, bg: Int, click: () -> Unit) = TextView(this).apply {
        text = s; textSize = size; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
        background = circle(bg); isClickable = true; setOnClickListener { click(); showControls() }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!dragging && video.duration > 0) {
                seek.max = video.duration; seek.progress = video.currentPosition
                now.text = fmtTime(video.currentPosition.toLong()); total.text = fmtTime(video.duration.toLong())
            }
            playBtn.text = if (video.isPlaying) "❚❚" else "▶"
            ui.postDelayed(this, 500)
        }
    }
    private val hide = Runnable { controls.visibility = View.GONE; immersive() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Music.pause()
        if (list.isEmpty()) { finish(); return }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        video = StretchVideo(this)
        root.addView(video, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
        root.setOnClickListener { if (controls.visibility == View.VISIBLE) { controls.visibility = View.GONE; immersive() } else showControls() }

        // the controls over the picture
        val c = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#66000000")) }
        controls = c
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        top.addView(big("✕", 26f, Color.parseColor("#55FFFFFF")) { finish() }, LinearLayout.LayoutParams(dp(64), dp(64)))
        titleView = TextView(this).apply { textSize = 22f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; maxLines = 1; setPadding(dp(16), 0, dp(16), 0); textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
        top.addView(titleView, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        scaleBtn = big("⤢", 26f, Color.parseColor("#55FFFFFF")) { fill = !fill; applyScale() }
        top.addView(scaleBtn, LinearLayout.LayoutParams(dp(64), dp(64)))
        c.addView(top, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))

        val mid = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        fun gap() = mid.addView(View(this), LinearLayout.LayoutParams(dp(28), 1))
        mid.addView(big("", 30f, Color.parseColor("#55FFFFFF")) { go(index - 1) }.also { SkipIcon.on(it, false) }, LinearLayout.LayoutParams(dp(88), dp(88))); gap()
        mid.addView(big("-10", 22f, Color.parseColor("#55FFFFFF")) { video.seekTo((video.currentPosition - 10000).coerceAtLeast(0)) }, LinearLayout.LayoutParams(dp(88), dp(88))); gap()
        playBtn = big("❚❚", 38f, red) { if (video.isPlaying) video.pause() else video.start() }
        mid.addView(playBtn, LinearLayout.LayoutParams(dp(120), dp(120))); gap()
        mid.addView(big("+10", 22f, Color.parseColor("#55FFFFFF")) { video.seekTo(video.currentPosition + 10000) }, LinearLayout.LayoutParams(dp(88), dp(88))); gap()
        mid.addView(big("", 30f, Color.parseColor("#55FFFFFF")) { go(index + 1) }.also { SkipIcon.on(it, true) }, LinearLayout.LayoutParams(dp(88), dp(88)))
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
            minimumHeight = dp(48)
            setPadding(dp(24), dp(16), dp(24), dp(16))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) now.text = fmtTime(p.toLong()) }
                override fun onStartTrackingTouch(s: SeekBar) { dragging = true; ui.removeCallbacks(hide) }
                override fun onStopTrackingTouch(s: SeekBar) { dragging = false; video.seekTo(s.progress); showControls() }
            })
        }
        bottom.addView(now)
        bottom.addView(seek, LinearLayout.LayoutParams(0, dp(56), 1f))
        bottom.addView(total)
        c.addView(bottom, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        root.addView(c, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        setContentView(root)

        video.setOnCompletionListener { Prefs.setPosition(list[index].key, 0); if (index + 1 < list.size) go(index + 1) else finish() }
        video.setOnErrorListener { _, _, _ ->
            android.widget.Toast.makeText(this, L.t("ما يشتغل هذا الملف", "This file can't be played"), android.widget.Toast.LENGTH_SHORT).show()
            if (index + 1 < list.size) go(index + 1) else finish()
            true
        }
        go(index)
        ui.post(tick)
    }

    private fun go(i: Int) {
        if (i < 0 || i >= list.size) return
        if (video.duration > 0) save()
        index = i
        val item = list[i]
        titleView.text = item.name.substringBeforeLast('.')
        video.setVideoURI(item.playUri)
        video.setOnPreparedListener { mp: MediaPlayer ->
            val at = Prefs.position(item.key)
            if (at > 5000 && at < mp.duration - 10000) video.seekTo(at.toInt())
            video.start()
        }
        showControls()
    }

    /** Fit the whole picture, or fill the screen. */
    private fun applyScale() {
        video.stretch = fill
        video.requestLayout()
        scaleBtn.text = if (fill) "⤡" else "⤢"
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

    private fun save() {
        val item = list.getOrNull(index) ?: return
        Prefs.setPosition(item.key, video.currentPosition.toLong())
    }

    /** Steering-wheel buttons (learned in the settings). */
    private val wheel: (Int) -> Unit = { a ->
        runOnUiThread {
            when (a) {
                Wheel.NEXT -> if (Wheel.mode == "seek") video.seekTo(video.currentPosition + 10000) else go(index + 1)
                Wheel.PREV -> if (Wheel.mode == "seek") video.seekTo((video.currentPosition - 10000).coerceAtLeast(0)) else go(index - 1)
                Wheel.TOGGLE -> if (video.isPlaying) video.pause() else video.start()
            }
            showControls()
        }
    }

    override fun onResume() { super.onResume(); Wheel.video = wheel; NxCar.mediaStarted() }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean = Wheel.key(event) || super.dispatchKeyEvent(event)

    /** Remote-control fast-forward / rewind. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { video.seekTo(video.currentPosition + 10000); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { video.seekTo((video.currentPosition - 10000).coerceAtLeast(0)); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onPause() {
        super.onPause()
        if (Wheel.video === wheel) Wheel.video = null
        NxCar.mediaPaused()
        if (!::video.isInitialized) return
        if (video.duration > 0) save()
        video.pause()
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}

/** A video view that can also fill the whole screen (stretched) instead of keeping black bars. */
class StretchVideo(ctx: android.content.Context) : VideoView(ctx) {
    var stretch = false
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (stretch) setMeasuredDimension(getDefaultSize(0, widthMeasureSpec), getDefaultSize(0, heightMeasureSpec))
        else super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
