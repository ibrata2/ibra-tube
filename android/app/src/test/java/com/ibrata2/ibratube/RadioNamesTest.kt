package com.ibrata2.ibratube

import org.junit.Test
import java.io.File

/** Not a pass/fail test: looks the cities up online and writes what it found (checked by hand). */
class RadioNamesTest {
    @Test
    fun lookUpCities() {
        val out = StringBuilder()
        for (city in listOf("Baghdad", "Basra", "Erbil", "Najaf")) {
            val slugs = try { RadioNames.slugs("iq", city) } catch (e: Throwable) { out.append("$city slugs error $e\n"); continue }
            out.append("== $city: ${slugs.size} station pages: ${slugs.take(40)}\n")
            val list = RadioNames.city("iq", city)
            list.forEach { out.append("  ${fmt(it.freq)}  ${it.name}\n") }
        }
        File(System.getProperty("user.dir"), "../../radio-names.txt").writeText(out.toString())
        println(out)
    }
    private fun fmt(f: Int) = "%.2f".format(f / 100.0)
}
