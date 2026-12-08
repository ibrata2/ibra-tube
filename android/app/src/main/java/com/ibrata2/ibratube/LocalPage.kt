package com.ibrata2.ibratube

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import java.util.concurrent.Executors

/** The "Videos" page or the "Audio" page. The player is on the left (the video's box, or the song's picture),
 * the files on the right: pick a drive (the memory, a flash drive, a card), walk its folders, tap a file to play
 * the whole folder from it, or play your own playlists. The steering wheel's next / previous move through the list. */
class LocalPage(private val a: Activity, private val kind: String) {
    private val bg = Color.parseColor("#0E0E11")
    private val card = Color.parseColor("#1A1A1F")
    private val line = Color.parseColor("#2C2C33")
    private val ink = Color.parseColor("#F2F2F4")
    private val muted = Color.parseColor("#A0A0AA")
    private val red = Color.parseColor("#D7141F")
    private val dark = Color.parseColor("#2C2C33")
    private val video = kind == Local.VIDEO

    private val ui = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(2)
    private var drives: List<Local.Drive> = emptyList()
    private var drive = -1                 // -1 = all, -2 = playlists
    private val path = ArrayList<File>()   // the folders walked into on a drive
    private var bucket: Local.Item? = null // the folder opened in "all"
    private var playlist: String? = null   // the playlist opened
    private var items: List<Local.Item> = emptyList()
    private var loading = 0
    private var visible = false
    private var pendingFolder: File? = null
    private var pendingPlay = -1

    private val driveRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val pathText = text("", 17f, ink, true)
    private val countText = text("", 14f, muted)
    private lateinit var upBtn: TextView
    private lateinit var allBtn: TextView
    private lateinit var newBtn: TextView
    private val notice = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; visibility = View.GONE }
    private val grid = GridView(a)
    private val adapter = Adapter()
    val view: View

    // the player (left)
    private var box: VLCVideoLayout? = null
    private lateinit var placeholder: TextView
    private lateinit var art: ImageView
    private lateinit var title: TextView
    private lateinit var sub: TextView
    private lateinit var playBtn: TextView
    private lateinit var seek: SeekBar
    private lateinit var nowText: TextView
    private lateinit var totalText: TextView
    private var repeatBtn: TextView? = null
    private var shuffleBtn: TextView? = null
    private var fillBtn: TextView? = null
    private var dragging = false
    private var artKey: String? = null

    private val changed = { paintPlayer(); adapter.notifyDataSetChanged() }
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
    private fun button(s: String, color: Int = card, fg: Int = ink, size: Float = 18f, click: () -> Unit) = TextView(a).apply {
        text = s; setTextColor(fg); textSize = size; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        setPadding(dp(16), dp(8), dp(16), dp(8)); background = round(color, 16, if (color == card) line else null)
        isClickable = true; setOnClickListener { click() }
    }
    private fun dialog() = android.app.AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
    private fun toast(s: String) = android.widget.Toast.makeText(a, s, android.widget.Toast.LENGTH_SHORT).show()

    init {
        val root = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(10)); setBackgroundColor(bg) }
        root.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(driveRow) })

        // left: the player · right: the files (left / right on the screen, whatever the language)
        val split = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; layoutDirection = View.LAYOUT_DIRECTION_LTR; setPadding(0, dp(8), 0, 0) }
        split.addView(if (video) videoPanel() else audioPanel(), LinearLayout.LayoutParams(0, MATCH_PARENT, if (video) 1.2f else 1f))

        val right = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_LOCALE; setPadding(dp(10), 0, 0, 0) }
        val pathRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, 0, dp(6)) }
        upBtn = button(L.t("⬆ رجوع", "⬆ Up"), size = 16f) { back() }
        pathRow.addView(upBtn, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)).apply { marginEnd = dp(6) })
        val words = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        words.addView(pathText.apply { maxLines = 1; textDirection = View.TEXT_DIRECTION_FIRST_STRONG })
        words.addView(countText.apply { maxLines = 1 })
        pathRow.addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        newBtn = button(L.t("＋ قائمة", "＋ List"), size = 16f) { newPlaylist(null) }
        pathRow.addView(newBtn, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)).apply { marginStart = dp(6) })
        allBtn = button(L.t("▶ تشغيل الكل", "▶ Play all"), red, Color.WHITE, 16f) { playAll() }
        pathRow.addView(allBtn, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)).apply { marginStart = dp(6) })
        right.addView(pathRow)

        val body = FrameLayout(a)
        grid.apply {
            numColumns = 1
            verticalSpacing = dp(8)
            setPadding(0, 0, 0, dp(10)); clipToPadding = false
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            adapter = this@LocalPage.adapter
            setOnItemClickListener { _, _, pos, _ -> open(pos) }
            setOnItemLongClickListener { _, _, pos, _ -> menu(pos); true }
        }
        body.addView(grid, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        body.addView(notice, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        right.addView(body, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        split.addView(right, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        root.addView(split, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        view = root
        if (video) Video.watch(changed) else Music.watch(changed)
        paintPlayer()
        reload()
    }

    // ---------- the player panels ----------

    private fun ctl(row: LinearLayout, s: String, size: Float, color: Int, w: Int, click: () -> Unit) = TextView(a).apply {
        text = s; textSize = size; setTextColor(Color.WHITE); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        isClickable = true; setOnClickListener { click() }
    }.also { row.addView(it, LinearLayout.LayoutParams(dp(w), dp(w)).apply { marginStart = dp(5); marginEnd = dp(5) }) }

    private fun seekRow(onSeek: (Long) -> Unit): View {
        val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        nowText = text("0:00", 14f, muted); totalText = text("0:00", 14f, muted)
        seek = SeekBar(a).apply {
            progressTintList = android.content.res.ColorStateList.valueOf(red)
            thumbTintList = android.content.res.ColorStateList.valueOf(red)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) nowText.text = fmtTime(p.toLong()) }
                override fun onStartTrackingTouch(s: SeekBar) { dragging = true }
                override fun onStopTrackingTouch(s: SeekBar) { dragging = false; onSeek(s.progress.toLong()) }
            })
        }
        r.addView(nowText); r.addView(seek, LinearLayout.LayoutParams(0, dp(40), 1f)); r.addView(totalText)
        return r
    }

    private fun videoPanel(): View {
        val p = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = round(card, 18, line); setPadding(dp(8), dp(8), dp(8), dp(6)) }
        val frame = FrameLayout(a).apply { background = round(Color.BLACK, 14); clipToOutline = true }
        val l = VLCVideoLayout(a)
        box = l
        frame.addView(l, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        placeholder = text("🎬\n" + L.t("اختر فيديو من القائمة", "Pick a video from the list"), 19f, muted, true).apply { gravity = Gravity.CENTER }
        frame.addView(placeholder, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        // a tap on the picture: full screen
        frame.addView(View(a).apply { setOnClickListener { fullscreen() } }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        fillBtn = text("", 24f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#99000000")) }
            setOnClickListener { fullscreen() }
            FullIcon.on(this, true)
        }
        frame.addView(fillBtn, FrameLayout.LayoutParams(dp(60), dp(60), Gravity.TOP or Gravity.END).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) })
        p.addView(frame, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        title = text("", 17f, ink, true).apply { maxLines = 1; textDirection = View.TEXT_DIRECTION_FIRST_STRONG; setPadding(dp(6), dp(6), dp(6), 0) }
        p.addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        sub = text("", 1f, muted)  // not shown for videos
        p.addView(seekRow { Video.seek(it) })
        val keys = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        SkipIcon.on(ctl(keys, "", 24f, dark, 64) { Video.prev() }, false)
        ctl(keys, "-10", 17f, dark, 54) { Video.skip(-10_000) }
        playBtn = ctl(keys, "▶", 30f, red, 70) { if (Video.current == null) playAll() else Video.toggle() }
        ctl(keys, "+10", 17f, dark, 54) { Video.skip(10_000) }
        SkipIcon.on(ctl(keys, "", 24f, dark, 64) { Video.next() }, true)
        FullIcon.on(ctl(keys, "", 24f, dark, 64) { fullscreen() }, true)   // full screen
        p.addView(keys, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        Video.home = l   // VLC starts only with the first video (the app opens faster)
        return p
    }

    private fun audioPanel(): View {
        val p = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = round(card, 18, line); setPadding(dp(12), dp(10), dp(12), dp(8)) }
        val frame = FrameLayout(a).apply { background = round(Color.parseColor("#26262C"), 18); clipToOutline = true }
        placeholder = text("🎵", 74f, muted).apply { gravity = Gravity.CENTER }
        art = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        frame.addView(placeholder, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        frame.addView(art, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        p.addView(frame, LinearLayout.LayoutParams(dp(170), 0, 1f))
        title = text(L.t("اختر أغنية من القائمة", "Pick a song from the list"), 18f, ink, true).apply { maxLines = 1; gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_FIRST_STRONG; setPadding(0, dp(8), 0, 0) }
        p.addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        sub = text("", 14f, muted).apply { maxLines = 1; gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
        p.addView(sub, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        p.addView(seekRow { Music.seek(it) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val keys = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        shuffleBtn = ctl(keys, "🔀", 20f, dark, 54) { Music.toggleShuffle() }
        SkipIcon.on(ctl(keys, "", 24f, dark, 64) { Music.prev() }, false)
        playBtn = ctl(keys, "▶", 30f, red, 76) { if (Music.current == null) playAll() else Music.toggle() }
        SkipIcon.on(ctl(keys, "", 24f, dark, 64) { Music.next() }, true)
        repeatBtn = ctl(keys, "🔁", 20f, dark, 54) { Music.cycleRepeat() }
        p.addView(keys, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return p
    }

    private fun fullscreen() {
        if (Video.current == null) { toast(L.t("اختر فيديو من القائمة", "Pick a video from the list")); return }
        a.startActivity(Intent(a, VideoActivity::class.java))
    }

    private fun paintPlayer() {
        if (video) {
            val t = Video.current
            placeholder.visibility = if (t == null) View.VISIBLE else View.GONE
            title.text = t?.name?.substringBeforeLast('.') ?: L.t("اضغط على أي فيديو — يشتغل الفولدر كله", "Tap any video — the whole folder plays")
            box?.keepScreenOn = Video.playing
        } else {
            val t = Music.current
            title.text = t?.name?.substringBeforeLast('.') ?: L.t("اختر أغنية من القائمة", "Pick a song from the list")
            sub.text = t?.let { listOf(it.folder, "${Music.index + 1} / ${Music.tracks.size}").filter { s -> s.isNotBlank() }.joinToString("  ·  ") } ?: ""
            repeatBtn?.let { it.text = if (Music.repeat == Music.REPEAT_ONE) "🔂" else "🔁"; (it.background as GradientDrawable).setColor(if (Music.repeat == Music.REPEAT_OFF) dark else red) }
            shuffleBtn?.let { (it.background as GradientDrawable).setColor(if (Music.shuffle) red else dark) }
            if (t?.key != artKey) { artKey = t?.key; loadArt(t) }
        }
        paintProgress()
    }

    /** The song's own picture (inside the MP3), or the big note. */
    private fun loadArt(t: Local.Item?) {
        art.setImageDrawable(null); placeholder.visibility = View.VISIBLE
        if (t == null || t.uri?.scheme?.startsWith("http") == true) return
        val key = t.key
        pool.execute {
            val r = android.media.MediaMetadataRetriever()
            val b: Bitmap? = try {
                if (t.file != null) r.setDataSource(t.file.absolutePath) else r.setDataSource(a, t.uri)
                r.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size, BitmapFactory.Options().apply { inSampleSize = 2 }) }
            } catch (_: Throwable) { null } finally { try { r.release() } catch (_: Throwable) { } }
            ui.post { if (artKey == key && b != null) { art.setImageBitmap(b); placeholder.visibility = View.GONE } }
        }
    }

    private fun paintProgress() {
        if (!::seek.isInitialized) return
        val playing = if (video) Video.playing else Music.playing
        playBtn.text = if (playing) "❚❚" else "▶"
        if (dragging) return
        val d = if (video) Video.duration else Music.duration
        val at = if (video) Video.position else Music.position
        seek.max = d.toInt().coerceAtLeast(1)
        seek.progress = at.toInt()
        nowText.text = fmtTime(at)
        totalText.text = fmtTime(d)
    }

    // ---------- drives ----------

    fun reload() {
        pool.execute {
            val d = Local.drives(a)
            ui.post {
                val was = drives.getOrNull(drive)?.dir
                drives = d
                if (drive >= 0) {
                    drive = if (was == null) -1 else d.indexOfFirst { it.dir == was }
                    if (drive < 0) path.clear()
                }
                pendingFolder?.let { goTo(it) } ?: run { paintDrives(); load() }
            }
        }
    }

    private fun paintDrives() {
        driveRow.removeAllViews()
        fun chip(label: String, icon: Int?, on: Boolean, click: () -> Unit) = driveRow.addView(
            button(label, if (on) red else card, if (on) Color.WHITE else ink, 18f, click).apply {
                if (icon != null) {
                    val d = a.getDrawable(icon)!!.apply { setBounds(0, 0, dp(38), dp(38)) }
                    setCompoundDrawablesRelative(d, null, null, null); compoundDrawablePadding = dp(8)
                    setPadding(dp(10), dp(4), dp(18), dp(4))
                }
            },
            LinearLayout.LayoutParams(WRAP_CONTENT, dp(56)).apply { marginEnd = dp(8) })
        chip(if (video) L.t("كل الفيديوهات", "All videos") else L.t("كل الصوتيات", "All audio"), R.drawable.ic_files, drive == -1) { pick(-1) }
        drives.forEachIndexed { i, d -> chip(d.name, if (d.icon == "📱") R.drawable.ic_memory else R.drawable.ic_usb, drive == i) { pick(i) } }
        chip("📋  " + L.t("قوائم التشغيل", "Playlists"), null, drive == -2) { pick(-2) }
        chip("🔄", null, false) { reload() }
    }

    private fun pick(i: Int) {
        drive = i; path.clear(); bucket = null; playlist = null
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
        // /sdcard and /storage/emulated/0 are the same place: compare the real paths
        fun real(f: File) = try { f.canonicalFile } catch (_: Throwable) { f }
        val target = real(dir)
        val i = drives.indexOfFirst { d -> d.dir != null && (target.path + "/").startsWith(real(d.dir).path.trimEnd('/') + "/") }
        if (i < 0) { paintDrives(); load(); return }
        drive = i; bucket = null; playlist = null; path.clear()
        val top = real(drives[i].dir!!).path.length
        var f: File? = target
        val chain = ArrayList<File>()
        while (f != null && f.path.length >= top) { chain.add(0, f); f = f.parentFile }
        if (chain.isNotEmpty()) chain[0] = drives[i].dir!!
        path.addAll(chain)
        paintDrives(); load()
    }

    /** One folder up; false when already at the top. */
    fun back(): Boolean {
        if (drive == -2 && playlist != null) { playlist = null; load(); return true }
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
        val pl = playlist
        upBtn.visibility = if ((drive == -1 && b != null) || (drive == -2 && pl != null) || path.size > 1) View.VISIBLE else View.GONE
        newBtn.visibility = if (drive == -2 && pl == null) View.VISIBLE else View.GONE
        pathText.text = when {
            drive == -2 && pl != null -> "📋 $pl"
            drive == -2 -> L.t("قوائم التشغيل", "Playlists")
            drive == -1 && b != null -> "📁 " + b.name
            drive == -1 -> if (video) L.t("كل الفيديوهات حسب المجلد", "All videos by folder") else L.t("كل الصوتيات حسب المجلد", "All audio by folder")
            else -> (atDrive?.name ?: "") + (if (path.size > 1) " / " + path.drop(1).joinToString(" / ") { it.name } else "")
        }
        countText.text = "…"
        if (drive == -2) {
            val lists = Prefs.playlists(kind)
            items = if (pl == null) lists.map { (name, list) -> Local.Item(name, true, count = list.size, bucket = "pl:$name") }
                    else lists[pl] ?: emptyList()
            showList(n)
            return
        }
        if (!hasPermission()) { showNotice(false); items = emptyList(); adapter.notifyDataSetChanged(); countText.text = ""; allBtn.visibility = View.GONE; return }
        pool.execute {
            val result: List<Local.Item>? = when {
                drive == -1 && b == null -> Local.buckets(a, kind).ifEmpty { Local.scanFolders(drives, kind) }
                drive == -1 -> Local.everything(a, kind, b!!.bucket)
                dir != null -> Local.list(dir, kind)
                else -> emptyList()
            }
            ui.post {
                if (n != loading) return@post
                if (result == null) { items = emptyList(); showNotice(true); countText.text = ""; adapter.notifyDataSetChanged(); return@post }
                items = result
                showList(n)
            }
        }
    }

    private fun showList(n: Int) {
        if (n != loading) return
        if (items.isEmpty()) showEmpty() else notice.visibility = View.GONE
        val files = items.count { !it.isDir }
        val dirs = items.count { it.isDir }
        countText.text = listOfNotNull(
            if (dirs > 0) "$dirs " + (if (drive == -2) L.t("قائمة", "lists") else L.t("مجلد", "folders")) else null,
            if (files > 0) "$files " + (if (video) L.t("فيديو", "videos") else L.t("ملف صوتي", "tracks")) else null,
        ).joinToString(" · ")
        allBtn.visibility = if (files > 0) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
        grid.setSelection(0)
        if (pendingPlay >= 0) {
            val list = items.filter { !it.isDir }
            val i = pendingPlay; pendingPlay = -1
            list.getOrNull(i)?.let { open(items.indexOf(it)) }
        }
    }

    private fun open(pos: Int) {
        val item = items.getOrNull(pos) ?: return
        if (item.isDir) {
            if (drive == -2) { playlist = item.name; load(); return }
            if (drive == -1 && item.file != null) { goTo(item.file); return }
            if (drive == -1) bucket = item else path.add(item.file!!)
            load(); return
        }
        val files = items.filter { !it.isDir }
        play(files, files.indexOf(item))
    }

    private fun play(list: List<Local.Item>, i: Int) {
        if (list.isEmpty()) return
        if (video) Video.start(a, list, i) else Music.start(a, list, i)
    }

    private fun playAll() {
        val files = items.filter { !it.isDir }
        if (files.isNotEmpty()) play(files, 0)
        else if (items.isNotEmpty()) folderFiles(items.first()) { play(it, 0) }
    }

    /** The files inside a folder (or a playlist) of the list. */
    private fun folderFiles(item: Local.Item, done: (List<Local.Item>) -> Unit) {
        if (drive == -2) { done(Prefs.playlists(kind)[item.name] ?: emptyList()); return }
        pool.execute {
            val r = when {
                item.file != null -> Local.list(item.file, kind)?.filter { !it.isDir } ?: emptyList()
                item.bucket != null -> Local.everything(a, kind, item.bucket)
                else -> emptyList()
            }
            ui.post { if (r.isEmpty()) toast(L.t("ماكو ملفات بهذا المجلد", "No files in this folder")) else done(r) }
        }
    }

    // ---------- long press: play a folder, playlists ----------

    private fun menu(pos: Int) {
        val item = items.getOrNull(pos) ?: return
        val acts = mutableListOf<Pair<String, () -> Unit>>()
        if (drive == -2 && playlist == null) {
            acts += ("▶  " + L.t("تشغيل القائمة", "Play the list")) to { folderFiles(item) { play(it, 0) } }
            acts += ("✎  " + L.t("تغيير الاسم", "Rename")) to { renamePlaylist(item.name) }
            acts += ("🗑  " + L.t("حذف القائمة", "Delete the list")) to {
                val m = Prefs.playlists(kind); m.remove(item.name); Prefs.savePlaylists(kind, m); load()
            }
        } else if (item.isDir) {
            acts += ("▶  " + L.t("تشغيل الفولدر كامل", "Play the whole folder")) to { folderFiles(item) { play(it, 0) } }
            acts += ("＋  " + L.t("إضافة الفولدر لقائمة تشغيل", "Add the folder to a playlist")) to { folderFiles(item) { addTo(it) } }
        } else {
            val files = items.filter { !it.isDir }
            acts += ("▶  " + L.t("تشغيل", "Play")) to { play(files, files.indexOf(item)) }
            if (drive == -2) {
                acts += ("🗑  " + L.t("شيلها من القائمة", "Remove from the list")) to {
                    val m = Prefs.playlists(kind); m[playlist!!]?.removeAll { it.key == item.key }; Prefs.savePlaylists(kind, m); load()
                }
            } else acts += ("＋  " + L.t("إضافة لقائمة تشغيل", "Add to a playlist")) to { addTo(listOf(item)) }
        }
        dialog().setTitle(if (item.isDir) item.name else item.name.substringBeforeLast('.'))
            .setItems(acts.map { it.first }.toTypedArray()) { _, w -> acts[w].second() }.show()
    }

    private fun addTo(list: List<Local.Item>) {
        val names = Prefs.playlists(kind).keys.toList()
        val rows = (names.map { "📋  $it" } + ("＋  " + L.t("قائمة جديدة…", "New list…"))).toTypedArray()
        dialog().setTitle(L.t("أضف إلى قائمة تشغيل", "Add to a playlist"))
            .setItems(rows) { _, w -> if (w < names.size) save(names[w], list) else newPlaylist(list) }.show()
    }

    private fun save(name: String, list: List<Local.Item>) {
        val m = Prefs.playlists(kind)
        val target = m.getOrPut(name) { mutableListOf() }
        val have = target.map { it.key }.toMutableSet()
        list.forEach { if (have.add(it.key)) target += it }
        Prefs.savePlaylists(kind, m)
        toast(L.t("انضافت ", "Added ") + list.size + L.t(" إلى «", " to “") + name + L.t("»", "”"))
        if (drive == -2) load()
    }

    private fun ask(titleText: String, start: String, done: (String) -> Unit) {
        val e = EditText(a).apply { setText(start); textSize = 21f; setSingleLine(); selectAll(); hint = L.t("اسم القائمة", "List name") }
        val wrap = FrameLayout(a).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(e) }
        dialog().setTitle(titleText).setView(wrap)
            .setPositiveButton(L.t("حفظ", "Save")) { _, _ -> e.text.toString().trim().takeIf { it.isNotEmpty() }?.let(done) }
            .setNegativeButton(L.t("إلغاء", "Cancel"), null).show()
        e.requestFocus()
    }

    private fun newPlaylist(list: List<Local.Item>?) {
        val n = Prefs.playlists(kind).size + 1
        ask(L.t("قائمة تشغيل جديدة", "New playlist"), L.t("قائمتي ", "My list ") + n) { name ->
            if (list != null) save(name, list) else { val m = Prefs.playlists(kind); m.getOrPut(name) { mutableListOf() }; Prefs.savePlaylists(kind, m); load() }
        }
    }

    private fun renamePlaylist(old: String) = ask(L.t("تغيير اسم القائمة", "Rename the list"), old) { name ->
        val m = Prefs.playlists(kind)
        val out = LinkedHashMap<String, List<Local.Item>>()
        m.forEach { (k, v) -> out[if (k == old) name else k] = v }
        Prefs.savePlaylists(kind, out); load()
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
        notice.addView(text("🔒", 48f, ink).apply { gravity = Gravity.CENTER })
        notice.addView(text(
            if (allFiles) L.t("حتى يفتح الفلاش والهارد، اسمح للتطبيق بالوصول لكل الملفات", "To open flash drives and disks, allow access to all files")
            else if (video) L.t("حتى نعرض الفيديوهات، اسمح للتطبيق بقراءة الملفات", "To show your videos, allow the app to read files")
            else L.t("حتى نعرض الصوتيات، اسمح للتطبيق بقراءة الملفات", "To show your audio, allow the app to read files"),
            18f, ink, true).apply { gravity = Gravity.CENTER; setPadding(dp(16), dp(8), dp(16), dp(14)) })
        notice.addView(button(L.t("✓  السماح", "✓  Allow"), red, Color.WHITE, 21f) { askPermission(allFiles) },
            LinearLayout.LayoutParams(dp(260), dp(70)))
    }

    private fun showEmpty() {
        notice.removeAllViews()
        notice.visibility = View.VISIBLE
        notice.setBackgroundColor(Color.TRANSPARENT)
        notice.addView(text(if (drive == -2) "📋" else if (video) "🎬" else "🎵", 48f, muted).apply { gravity = Gravity.CENTER })
        notice.addView(text(
            when {
                drive == -2 && playlist == null -> L.t("ماكو قوائم بعد — اضغط «＋ قائمة»، أو اضغط مطوّلاً على أي ملف أو فولدر وأضفه", "No playlists yet — tap “＋ List”, or long-press any file or folder")
                drive == -2 -> L.t("القائمة فارغة — اضغط مطوّلاً على أي ملف وأضفه", "The list is empty — long-press any file to add it")
                video -> L.t("ماكو فيديوهات هنا", "No videos here")
                else -> L.t("ماكو ملفات صوت هنا", "No audio files here")
            }, 18f, muted, true).apply { gravity = Gravity.CENTER; setPadding(dp(16), dp(10), dp(16), 0) })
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

    // ---------- the list rows ----------

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(p: Int) = items[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, convert: View?, parent: ViewGroup?): View {
            val holder = (convert?.tag as? Holder) ?: Holder()
            holder.bind(items[p])
            return holder.root
        }
    }

    private inner class Holder {
        val root = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(8), dp(10), dp(8)) }
        val frame = FrameLayout(a).apply { background = round(Color.parseColor("#26262C"), 10); clipToOutline = true }
        val icon = text("", 28f, muted).apply { gravity = Gravity.CENTER }
        val pic = ImageView(a).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val name = text("", 16f, ink, true).apply { maxLines = 2; textDirection = View.TEXT_DIRECTION_FIRST_STRONG }
        val sub = text("", 13f, muted).apply { maxLines = 1 }

        init {
            frame.addView(icon, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            frame.addView(pic, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            val words = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
            words.addView(name); words.addView(sub)
            root.addView(frame, if (video) LinearLayout.LayoutParams(dp(112), dp(63)) else LinearLayout.LayoutParams(dp(54), dp(54)))
            root.addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            root.tag = this
        }

        fun bind(item: Local.Item) {
            val cur = if (video) Video.current else Music.current
            val playingNow = !item.isDir && cur?.key == item.key
            root.background = round(if (playingNow) Color.parseColor("#2A1416") else card, 14, if (playingNow) red else line)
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
            icon.text = when { item.isDir && drive == -2 -> "📋"; item.isDir -> "📁"; playingNow -> "🔊"; video -> "🎬"; else -> "🎵" }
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

    /** The page came on screen / went away. */
    fun shown(on: Boolean) {
        visible = on
        ui.removeCallbacks(tick)
        if (on) {
            if (video) { Video.onError = { toast(it) }; box?.let { if (!VideoActivity.showing && Video.current != null) Video.attach(a, it) } }
            paintPlayer(); ui.post(tick); if (items.isEmpty()) load()
        } else if (video && !VideoActivity.showing) Video.background()
    }
}
