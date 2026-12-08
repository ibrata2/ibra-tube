package com.ibrata2.ibratube

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors

/** The "Videos" page or the "Audio" page: pick a drive (the device's memory, a flash drive, a card), walk its folders,
 * tap a file to play it. "All" shows every video (or sound) the system knows, grouped by folder. */
class LocalPage(private val a: Activity, private val kind: String) {
    private val bg = Color.parseColor("#0E0E11")
    private val card = Color.parseColor("#1A1A1F")
    private val line = Color.parseColor("#2C2C33")
    private val ink = Color.parseColor("#F2F2F4")
    private val muted = Color.parseColor("#A0A0AA")
    private val red = Color.parseColor("#D7141F")
    private val video = kind == Local.VIDEO

    private val ui = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(2)
    private var drives: List<Local.Drive> = emptyList()
    private var drive = -1                 // -1 = all
    private val path = ArrayList<File>()   // the folders walked into on a drive
    private var bucket: Local.Item? = null // the folder opened in "all"
    private var items: List<Local.Item> = emptyList()
    private var loading = 0
    private var visible = false
    private var pendingFolder: File? = null
    private var pendingPlay = -1

    private val driveRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val pathText = text("", 18f, ink, true)
    private val countText = text("", 16f, muted)
    private lateinit var upBtn: TextView
    private val notice = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; visibility = View.GONE }
    private val grid = GridView(a)
    private val adapter = Adapter()
    val view: View

    // the music bar (audio page only)
    private var bar: View? = null
    private lateinit var barTitle: TextView
    private lateinit var barPlay: TextView
    private lateinit var barRepeat: TextView
    private lateinit var barShuffle: TextView
    private lateinit var barSeek: SeekBar
    private lateinit var barNow: TextView
    private lateinit var barTotal: TextView
    private var dragging = false
    private val musicChanged = { paintBar(); adapter.notifyDataSetChanged() }
    private val tick = object : Runnable {
        override fun run() { paintProgress(); if (visible) ui.postDelayed(this, 500) }
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), a.resources.displayMetrics).toInt()
    private fun round(color: Int, radius: Int = 16, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); if (stroke != null) setStroke(dp(1), stroke)
    }
    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(a).apply {
        text = s; setTextColor(color); textSize = size; if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private fun button(s: String, color: Int = card, fg: Int = ink, size: Float = 19f, click: () -> Unit) = TextView(a).apply {
        text = s; setTextColor(fg); textSize = size; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        setPadding(dp(22), dp(14), dp(22), dp(14)); background = round(color, 16, if (color == card) line else null)
        isClickable = true; setOnClickListener { click() }
    }

    init {
        val root = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(10), dp(14), 0); setBackgroundColor(bg) }
        root.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(driveRow) })

        val pathRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(10)) }
        upBtn = button(L.t("⬆  رجوع", "⬆  Up")) { back() }
        pathRow.addView(upBtn)
        pathRow.addView(pathText.apply { maxLines = 1; setPadding(dp(14), 0, dp(14), 0); textDirection = View.TEXT_DIRECTION_FIRST_STRONG }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        pathRow.addView(countText)
        root.addView(pathRow)

        val body = FrameLayout(a)
        grid.apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = dp(if (video) 230 else 400)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            horizontalSpacing = dp(12); verticalSpacing = dp(12)
            setPadding(0, 0, 0, dp(16)); clipToPadding = false
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            adapter = this@LocalPage.adapter
            setOnItemClickListener { _, _, pos, _ -> open(pos) }
        }
        body.addView(grid, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        body.addView(notice, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(body, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        if (!video) root.addView(musicBar())
        view = root
        Music.watch(musicChanged)
        reload()
    }

    // ---------- drives ----------

    fun reload() {
        pool.execute {
            val d = Local.drives(a)
            ui.post {
                val was = drives.getOrNull(drive)?.dir
                drives = d
                drive = if (was == null) -1 else d.indexOfFirst { it.dir == was }
                if (drive < 0 && was != null) { path.clear() }
                pendingFolder?.let { goTo(it) } ?: run { paintDrives(); load() }
            }
        }
    }

    private fun paintDrives() {
        driveRow.removeAllViews()
        fun chip(label: String, icon: Int?, on: Boolean, click: () -> Unit) = driveRow.addView(
            button(label, if (on) red else card, if (on) Color.WHITE else ink, 19f, click).apply {
                if (icon != null) {
                    val d = a.getDrawable(icon)!!.apply { setBounds(0, 0, dp(42), dp(42)) }
                    setCompoundDrawablesRelative(d, null, null, null); compoundDrawablePadding = dp(10)
                    setPadding(dp(12), dp(6), dp(22), dp(6))
                }
            },
            LinearLayout.LayoutParams(WRAP_CONTENT, dp(64)).apply { marginEnd = dp(10) })
        chip(if (video) L.t("كل الفيديوهات", "All videos") else L.t("كل الصوتيات", "All audio"), R.drawable.ic_files, drive == -1) { pick(-1) }
        drives.forEachIndexed { i, d -> chip(d.name, if (d.icon == "📱") R.drawable.ic_memory else R.drawable.ic_usb, drive == i) { pick(i) } }
        chip("🔄", null, false) { reload() }
    }

    private fun pick(i: Int) {
        drive = i; path.clear(); bucket = null
        drives.getOrNull(i)?.dir?.let { path.add(it) }
        paintDrives(); load()
    }

    /** Opens a folder on a drive (and plays one of its files) — used by the test tools. */
    fun openFolder(dir: File, play: Int) {
        pendingFolder = dir; pendingPlay = play
        if (drives.isNotEmpty()) goTo(dir)
    }

    private fun goTo(dir: File) {
        pendingFolder = null
        val target = dir.absolutePath
        val i = drives.indexOfFirst { d -> d.dir != null && target.startsWith(d.dir.absolutePath) }
        if (i < 0) { paintDrives(); load(); return }
        drive = i; bucket = null; path.clear()
        var f: File? = dir
        val chain = ArrayList<File>()
        while (f != null && f.absolutePath.length >= drives[i].dir!!.absolutePath.length) { chain.add(0, f); f = f.parentFile }
        path.addAll(chain)
        paintDrives(); load()
    }

    /** One folder up; false when already at the top. */
    fun back(): Boolean {
        if (drive == -1 && bucket != null) { bucket = null; load(); return true }
        if (path.size > 1) { path.removeAt(path.size - 1); load(); return true }
        return false
    }

    // ---------- the list ----------

    private fun load() {
        val n = ++loading
        val atDrive = drives.getOrNull(drive)
        val dir = path.lastOrNull()
        val b = bucket
        upBtn.visibility = if ((drive == -1 && b != null) || path.size > 1) View.VISIBLE else View.GONE
        pathText.text = when {
            drive == -1 && b != null -> "📁 " + b.name
            drive == -1 -> if (video) L.t("كل الفيديوهات حسب المجلد", "All videos by folder") else L.t("كل الصوتيات حسب المجلد", "All audio by folder")
            else -> (atDrive?.icon ?: "") + " " + (atDrive?.name ?: "") + (if (path.size > 1) " / " + path.drop(1).joinToString(" / ") { it.name } else "")
        }
        countText.text = "…"
        if (!hasPermission()) { showNotice(false); items = emptyList(); adapter.notifyDataSetChanged(); countText.text = ""; return }
        pool.execute {
            val result: List<Local.Item>? = when {
                drive == -1 && b == null -> Local.buckets(a, kind).ifEmpty { Local.scanFolders(drives, kind) }
                drive == -1 -> Local.everything(a, kind, b!!.bucket)
                dir != null -> Local.list(dir, kind)
                else -> emptyList()
            }
            ui.post {
                if (n != loading) return@post
                if (result == null) { items = emptyList(); showNotice(true) }
                else {
                    items = result
                    if (result.isEmpty()) showEmpty() else notice.visibility = View.GONE
                }
                val files = items.count { !it.isDir }
                val dirs = items.count { it.isDir }
                countText.text = listOfNotNull(
                    if (dirs > 0) "$dirs " + L.t("مجلد", "folders") else null,
                    if (files > 0) "$files " + (if (video) L.t("فيديو", "videos") else L.t("ملف صوتي", "tracks")) else null,
                ).joinToString(" · ")
                adapter.notifyDataSetChanged()
                grid.setSelection(0)
                if (pendingPlay >= 0) {
                    val files = items.filter { !it.isDir }
                    val i = pendingPlay; pendingPlay = -1
                    files.getOrNull(i)?.let { open(items.indexOf(it)) }
                }
            }
        }
    }

    private fun open(pos: Int) {
        val item = items.getOrNull(pos) ?: return
        if (item.isDir) {
            if (drive == -1 && item.file != null) { goTo(item.file); return }
            if (drive == -1) bucket = item else path.add(item.file!!)
            load(); return
        }
        val files = items.filter { !it.isDir }
        val i = files.indexOf(item)
        if (video) {
            VideoActivity.list = files; VideoActivity.index = i
            a.startActivity(Intent(a, VideoActivity::class.java))
        } else Music.start(a, files, i)
    }

    // ---------- permission and empty notices ----------

    private fun perms(): Array<String> = if (Build.VERSION.SDK_INT >= 33)
        arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
    else if (Build.VERSION.SDK_INT < 29) arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    fun hasPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) return true
        val need = if (Build.VERSION.SDK_INT >= 33) (if (video) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_MEDIA_AUDIO) else Manifest.permission.READ_EXTERNAL_STORAGE
        return Compat.granted(a, need)
    }

    /** allFiles: the folder couldn't be read even with the permission → ask for access to all files (flash drives). */
    private fun showNotice(allFiles: Boolean) {
        notice.removeAllViews()
        notice.visibility = View.VISIBLE
        notice.setBackgroundColor(bg)
        notice.addView(text("🔒", 54f, ink).apply { gravity = Gravity.CENTER })
        notice.addView(text(
            if (allFiles) L.t("حتى يفتح الفلاش والهارد، اسمح للتطبيق بالوصول لكل الملفات", "To open flash drives and disks, allow access to all files")
            else if (video) L.t("حتى نعرض الفيديوهات، اسمح للتطبيق بقراءة الملفات", "To show your videos, allow the app to read files")
            else L.t("حتى نعرض الصوتيات، اسمح للتطبيق بقراءة الملفات", "To show your audio, allow the app to read files"),
            20f, ink, true).apply { gravity = Gravity.CENTER; setPadding(dp(24), dp(10), dp(24), dp(18)) })
        notice.addView(button(L.t("✓  السماح", "✓  Allow"), red, Color.WHITE, 22f) { askPermission(allFiles) },
            LinearLayout.LayoutParams(dp(300), dp(76)))
    }

    private fun showEmpty() {
        notice.removeAllViews()
        notice.visibility = View.VISIBLE
        notice.setBackgroundColor(Color.TRANSPARENT)
        notice.addView(text(if (video) "🎬" else "🎵", 54f, muted).apply { gravity = Gravity.CENTER })
        notice.addView(text(
            if (video) L.t("ماكو فيديوهات هنا", "No videos here") else L.t("ماكو ملفات صوت هنا", "No audio files here"),
            20f, muted, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) })
    }

    fun askPermission(allFiles: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 30 && (allFiles || hasRuntimeAnswer())) {
            try {
                a.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + a.packageName)))
            } catch (_: Throwable) {
                try { a.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } catch (_: Throwable) { }
            }
            return
        }
        if (Build.VERSION.SDK_INT >= 23) a.requestPermissions(perms(), 7)
    }

    /** The phone already said no once (Android won't ask again): go to the settings instead. */
    private fun hasRuntimeAnswer() = perms().all { Compat.granted(a, it) }

    // ---------- the grid ----------

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(p: Int) = items[p]
        override fun getItemId(p: Int) = p.toLong()

        override fun getView(p: Int, convert: View?, parent: ViewGroup?): View {
            val item = items[p]
            val holder = (convert?.tag as? Holder) ?: Holder()
            holder.bind(item)
            return holder.root
        }
    }

    private inner class Holder {
        val root = LinearLayout(a).apply {
            orientation = if (video) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = if (video) Gravity.NO_GRAVITY else Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        val frame = FrameLayout(a).apply { background = round(Color.parseColor("#26262C"), 12) }
        val icon = text("", 40f, muted).apply { gravity = Gravity.CENTER }
        val pic = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = round(Color.TRANSPARENT, 12) }
        val name = text("", 17f, ink, true).apply { maxLines = 2; textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
        val sub = text("", 14f, muted).apply { maxLines = 1 }

        init {
            frame.addView(icon, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            frame.addView(pic, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            val words = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(if (video) 0 else dp(14), if (video) dp(8) else 0, 0, 0) }
            words.addView(name); words.addView(sub)
            if (video) {
                root.addView(frame, LinearLayout.LayoutParams(MATCH_PARENT, dp(118)))
                root.addView(words, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            } else {
                root.addView(frame, LinearLayout.LayoutParams(dp(68), dp(68)))
                root.addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
            root.tag = this
        }

        fun bind(item: Local.Item) {
            val playingNow = !video && !item.isDir && Music.current?.key == item.key
            root.background = round(if (playingNow) Color.parseColor("#2A1416") else card, 16, if (playingNow) red else line)
            name.text = if (item.isDir) item.name else item.name.substringBeforeLast('.')
            name.setTextColor(if (playingNow) red else ink)
            sub.text = when {
                item.isDir && item.count > 0 -> "${item.count} " + (if (video) L.t("فيديو", "videos") else L.t("ملف", "files"))
                item.isDir -> L.t("مجلد", "Folder")
                else -> listOfNotNull(
                    if (item.duration > 0) fmtTime(item.duration) else null,
                    if (item.size > 0) size(item.size) else null,
                    item.name.substringAfterLast('.', "").uppercase().ifEmpty { null },
                ).joinToString(" · ")
            }
            icon.text = when { item.isDir -> "📁"; playingNow -> "🔊"; video -> "🎬"; else -> "🎵" }
            pic.setImageDrawable(null)
            pic.tag = item.key
            if (video && !item.isDir && !Local.hasNoThumb(item)) {
                val cached = Local.cachedThumb(item)
                if (cached != null) pic.setImageBitmap(cached)
                else pool.execute {
                    val b = Local.thumb(a, item)
                    ui.post { if (pic.tag == item.key && b != null) pic.setImageBitmap(b) }
                }
            }
        }
    }

    // ---------- the music bar ----------

    private fun musicBar(): View {
        val b = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = round(Color.parseColor("#17171C"), 20, line); setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        fun ctl(s: String, size: Float, color: Int, w: Int, click: () -> Unit) = TextView(a).apply {
            text = s; textSize = size; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            isClickable = true; setOnClickListener { click() }
        }.also { b.addView(it, LinearLayout.LayoutParams(dp(w), dp(w)).apply { marginEnd = dp(10) }) }
        SkipIcon.on(ctl("", 26f, Color.parseColor("#2C2C33"), 70) { Music.prev() }, false)
        barPlay = ctl("▶", 32f, red, 84) { Music.toggle() }
        SkipIcon.on(ctl("", 26f, Color.parseColor("#2C2C33"), 70) { Music.next() }, true)

        val mid = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, dp(8), 0) }
        barTitle = text("", 19f, ink, true).apply { maxLines = 1; textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
        mid.addView(barTitle)
        val seekRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        barNow = text("0:00", 15f, muted)
        barTotal = text("0:00", 15f, muted)
        barSeek = SeekBar(a).apply {
            progressTintList = android.content.res.ColorStateList.valueOf(red)
            thumbTintList = android.content.res.ColorStateList.valueOf(red)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) barNow.text = fmtTime(p.toLong()) }
                override fun onStartTrackingTouch(s: SeekBar) { dragging = true }
                override fun onStopTrackingTouch(s: SeekBar) { dragging = false; Music.seek(s.progress.toLong()) }
            })
        }
        seekRow.addView(barNow); seekRow.addView(barSeek, LinearLayout.LayoutParams(0, dp(48), 1f)); seekRow.addView(barTotal)
        mid.addView(seekRow)
        b.addView(mid, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))

        barShuffle = ctl("🔀", 24f, Color.parseColor("#2C2C33"), 64) { Music.toggleShuffle() }
        barRepeat = ctl("🔁", 24f, Color.parseColor("#2C2C33"), 64) { Music.cycleRepeat() }
        bar = b
        val wrap = FrameLayout(a).apply { setPadding(0, dp(6), 0, dp(12)) }
        wrap.addView(b)
        paintBar()
        return wrap
    }

    private fun paintBar() {
        val b = bar ?: return
        val t = Music.current
        (b.parent as? View)?.visibility = if (t == null) View.GONE else View.VISIBLE
        if (t == null) return
        barTitle.text = t.name.substringBeforeLast('.')
        barPlay.text = if (Music.playing) "❚❚" else "▶"
        barRepeat.text = when (Music.repeat) { Music.REPEAT_ONE -> "🔂"; else -> "🔁" }
        (barRepeat.background as GradientDrawable).setColor(if (Music.repeat == Music.REPEAT_OFF) Color.parseColor("#2C2C33") else red)
        (barShuffle.background as GradientDrawable).setColor(if (Music.shuffle) red else Color.parseColor("#2C2C33"))
        paintProgress()
    }

    private fun paintProgress() {
        if (bar == null || dragging) return
        val d = Music.duration
        barSeek.max = d.toInt().coerceAtLeast(1)
        barSeek.progress = Music.position.toInt()
        barNow.text = fmtTime(Music.position)
        barTotal.text = fmtTime(d)
        barPlay.text = if (Music.playing) "❚❚" else "▶"
    }

    /** The page came on screen / went away. */
    fun shown(on: Boolean) {
        visible = on
        ui.removeCallbacks(tick)
        if (on) { paintBar(); if (bar != null) ui.post(tick); if (items.isEmpty()) load() }
    }
}
