package com.ibrata2.ibratube

import java.net.HttpURLConnection
import java.net.URL

/** Looks up the FM stations of a city online (onlineradiobox.com): their names and frequencies.
 * Pure Kotlin (no Android) so it can be tested on the build machine. */
object RadioNames {
    class Station(val name: String, val freq: Int)      // freq: 9150 = 91.50 MHz

    /** City name as the site writes it → Arabic name for the app. */
    val cities = linkedMapOf(
        "Baghdad" to "بغداد", "Basra" to "البصرة", "Erbil" to "أربيل", "Mosul" to "الموصل", "Kirkuk" to "كركوك",
        "Najaf" to "النجف", "Karbala" to "كربلاء", "Sulaymaniyah" to "السليمانية", "Duhok" to "دهوك",
        "Hillah" to "الحلة", "Nasiriyah" to "الناصرية", "Amarah" to "العمارة", "Diwaniyah" to "الديوانية",
        "Kut" to "الكوت", "Ramadi" to "الرمادي", "Baqubah" to "بعقوبة", "Samawah" to "السماوة", "Tikrit" to "تكريت",
    )

    private const val BASE = "https://onlineradiobox.com"

    fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12000; c.readTimeout = 15000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 8.1) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
        c.setRequestProperty("Accept-Language", "en")
        return try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
    }

    private fun clean(html: String) = html
        .replace(Regex("(?is)<script.*?</script>|<style.*?</style>"), " ")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"")
        .replace(Regex("\\s+"), " ")

    /** The station pages listed for a city (several pages). */
    fun slugs(country: String, city: String, pages: Int = 3): List<String> {
        val out = LinkedHashSet<String>()
        val skip = setOf("search", "genre", "favorites", "login", "about", "app", "top")
        for (p in 0 until pages) {
            val html = try { get("$BASE/$country/$city" + if (p > 0) "?p=$p" else "") } catch (_: Throwable) { break }
            val before = out.size
            Regex("href=\"/$country/([a-z0-9_\\-]+)/\"").findAll(html).forEach { m ->
                val s = m.groupValues[1]
                if (s !in skip && !s.equals(city, true)) out += s
            }
            if (out.size == before) break
        }
        return out.toList()
    }

    /** The frequency of one station in the city (or null) and its name. */
    fun station(country: String, slug: String, city: String): Station? {
        val html = try { get("$BASE/$country/$slug/frequency/") } catch (_: Throwable) { return null }
        val text = clean(html)
        val name = Regex("(?is)<h1[^>]*>(.*?)</h1>").find(html)?.groupValues?.get(1)?.let { clean(it).trim() }
            ?.removeSuffix(" frequencies")?.removeSuffix(" Frequencies")?.removeSuffix(" Transmitter frequencies")?.trim()
            ?: Regex("(?is)<title>(.*?)</title>").find(html)?.groupValues?.get(1)?.let { clean(it).substringBefore(" Transmitter").substringBefore(" frequencies").substringBefore(" - ").trim() }
            ?: slug
        // "Baghdad 91.5 MHz" / "Baghdad: 91.5 FM"
        val m = Regex("(?i)" + Regex.escape(city) + "[^0-9]{0,40}?(\\d{2,3}(?:[.,]\\d{1,2})?)\\s*(?:MHz|FM)").find(text) ?: return null
        val f = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        if (f < 87.5 || f > 108.0) return null
        val nice = name.replace(Regex("(?i)\\s*(transmitters?|frequenc(y|ies))\\s*$"), "").trim().ifEmpty { slug }
        return Station(nice, Math.round(f * 100).toInt())
    }

    /** All the FM stations of a city with a frequency, sorted. progress(done, total). */
    fun city(country: String, city: String, progress: (Int, Int) -> Unit = { _, _ -> }): List<Station> {
        val list = slugs(country, city)
        val out = ArrayList<Station>()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        val done = java.util.concurrent.atomic.AtomicInteger()
        val futures = list.map { s -> pool.submit<Station?> { station(country, s, city).also { progress(done.incrementAndGet(), list.size) } } }
        futures.forEach { try { it.get()?.let { st -> synchronized(out) { out += st } } } catch (_: Throwable) { } }
        pool.shutdown()
        return out.distinctBy { it.freq }.sortedBy { it.freq }
    }
}
