package com.ibrata2.ibratube

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Environment
import android.os.IBinder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Developer tool: copies the head unit's own system code (the compiled .vdex/.odex next to its apps, the
 * framework jars, the radio settings) and a short report into one ZIP, so the radio and the steering-wheel
 * buttons can be studied. Reads only files every app may read; nothing on the screen is changed. */
object DevExport {
    private val keywords = listOf("yunovo", "nx", "player", "radio", "fm", "carservice", "mcu", "can", "car")

    fun run(ctx: Context, progress: (String) -> Unit): File {
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "IBRA TUBE").apply { mkdirs() }
        val out = File(dir, "ibra-system-export.zip")
        val report = StringBuilder()
        val added = HashSet<String>()
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            fun add(f: File, name: String = "files" + f.absolutePath) {
                if (!f.isFile || !f.canRead() || !added.add(name)) return
                if (f.length() > 60L * 1024 * 1024) { report.append("skipped (big) ${f.absolutePath}\n"); return }
                try {
                    zip.putNextEntry(ZipEntry(name)); f.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
                } catch (e: Throwable) { report.append("could not read ${f.absolutePath}: ${e.message}\n") }
            }
            fun addTree(d: File, depth: Int = 0) {
                if (depth > 4) return
                d.listFiles()?.forEach { if (it.isDirectory) addTree(it, depth + 1) else if (!it.name.endsWith(".apk")) add(it) }
            }
            fun text(name: String, s: String) { zip.putNextEntry(ZipEntry(name)); zip.write(s.toByteArray()); zip.closeEntry() }

            // 1. the code of the head unit's own apps (cn.yunovo.* and anything car/radio-like)
            progress(L.t("جمع تطبيقات الشاشة…", "Collecting the screen's apps…"))
            val pm = ctx.packageManager
            @Suppress("DEPRECATION")
            val apps = pm.getInstalledApplications(0)
            report.append("== packages ==\n")
            for (ai in apps) {
                val p = ai.packageName.lowercase()
                val src = ai.sourceDir ?: continue
                report.append("${ai.packageName}  $src  uid=${ai.uid}\n")
                val mine = p.startsWith("cn.yunovo") || (src.startsWith("/system") && keywords.any { p.contains(it) })
                if (!mine) continue
                val apkDir = File(src).parentFile ?: continue
                addTree(apkDir)                                    // oat/arm/*.odex, *.vdex, lib/*
                File(ai.nativeLibraryDir ?: "").listFiles()?.forEach { add(it) }
            }

            // 2. framework jars and their compiled code (the Yunovo SDK may live here)
            progress(L.t("جمع ملفات النظام…", "Collecting system files…"))
            val boot = (System.getenv("BOOTCLASSPATH") ?: "") + ":" + (System.getenv("SYSTEMSERVERCLASSPATH") ?: "")
            report.append("\n== BOOTCLASSPATH ==\n${System.getenv("BOOTCLASSPATH")}\n== SYSTEMSERVERCLASSPATH ==\n${System.getenv("SYSTEMSERVERCLASSPATH")}\n")
            val fw = File("/system/framework")
            report.append("\n== /system/framework ==\n")
            fw.walkTopDown().maxDepth(3).forEach { report.append("${it.absolutePath}  ${it.length()}\n") }
            fw.walkTopDown().maxDepth(3).filter { it.isFile }.forEach { f ->
                val n = f.name.lowercase()
                if (keywords.any { n.contains(it) } || (n.endsWith(".jar") && f.length() < 8_000_000 && !boot.contains("/" + f.name))) add(f)
                // boot jars of the vendor: their code is in arm/boot-<name>.vdex
                if ((n.startsWith("boot-") || n.startsWith("boot.")) && keywords.any { n.contains(it) }) add(f)
            }
            // the radio's settings and other vendor configs
            listOf("/system/etc/nxPlayer", "/system/etc/nx", "/system/etc/yunovo", "/system/vendor/etc/nxPlayer").forEach { addTree(File(it)) }
            File("/system/etc").listFiles()?.filter { f -> keywords.any { f.name.lowercase().contains(it) } }?.forEach { if (it.isDirectory) addTree(it) else add(it) }

            // 3. a report: system properties, binder services, devices
            progress(L.t("كتابة التقرير…", "Writing the report…"))
            report.append("\n== getprop ==\n").append(cmd("getprop"))
            report.append("\n== services ==\n").append(services())
            report.append("\n== /dev ==\n").append(cmd("ls -l /dev"))
            report.append("\n== /dev/fm ==\n").append(cmd("ls -l /dev/fm /dev/radio* /dev/ttyMT* /dev/ttyS*"))
            report.append("\n== carservice ==\n").append(carService(ctx))
            report.append("\n== wheel ==\nlast key=${Wheel.lastKey} source=${Wheel.lastSource}\n")
            text("report.txt", report.toString())
        }
        return out
    }

    private fun cmd(c: String): String = try {
        val p = Runtime.getRuntime().exec(arrayOf("sh", "-c", c))
        val s = p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()
        p.waitFor(); s
    } catch (e: Throwable) { "error: $e\n" }

    /** The binder services the system lists (hidden API, readable on Android 8). */
    private fun services(): String = try {
        val sm = Class.forName("android.os.ServiceManager")
        @Suppress("UNCHECKED_CAST")
        val names = sm.getMethod("listServices").invoke(null) as Array<String>
        val get = sm.getMethod("getService", String::class.java)
        names.joinToString("\n") { n ->
            val d = try { (get.invoke(null, n) as? IBinder)?.interfaceDescriptor } catch (_: Throwable) { null }
            "$n  [$d]"
        } + "\n"
    } catch (e: Throwable) { "error: $e\n" }

    /** Connects to the Yunovo car service (exported) and notes its interface name. */
    private fun carService(ctx: Context): String {
        val latch = CountDownLatch(1)
        var res = "no answer"
        val conn = object : ServiceConnection {
            override fun onServiceConnected(n: ComponentName, b: IBinder) {
                res = "connected $n descriptor=${try { b.interfaceDescriptor } catch (e: Throwable) { e.toString() }}"; latch.countDown()
            }
            override fun onServiceDisconnected(n: ComponentName) {}
        }
        return try {
            val i = Intent("action.cn.yunovo.nxos.carservice").setPackage("cn.yunovo.nxos.carservice")
            val ok = ctx.applicationContext.bindService(i, conn, Context.BIND_AUTO_CREATE)
            if (ok) latch.await(5, TimeUnit.SECONDS) else res = "bind refused"
            try { ctx.applicationContext.unbindService(conn) } catch (_: Throwable) { }
            res + "\n"
        } catch (e: Throwable) { "error: $e\n" }
    }
}
