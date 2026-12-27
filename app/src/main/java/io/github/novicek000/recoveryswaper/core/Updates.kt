package io.github.novicek000.recoveryswaper.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray

const val REPOSITORY_URL = "https://github.com/Novicek000/RecoverySwaper"

data class Release(val version: String, val url: String)

object Updates {
    private const val RELEASES = "https://api.github.com/repos/Novicek000/RecoverySwaper/releases?per_page=20"

    /** The newest release that is newer than [current], or null. Blocks; call it off the main thread. */
    fun check(current: String): Release? {
        val connection = URL(RELEASES).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "RecoverySwaper")
            if (connection.responseCode != 200) throw IOException("GitHub answered ${connection.responseCode}")
            return newest(connection.inputStream.bufferedReader().use { it.readText() }, current)
        } finally {
            connection.disconnect()
        }
    }

    fun newest(json: String, current: String): Release? {
        val releases = JSONArray(json)
        return (0 until releases.length()).map { releases.getJSONObject(it) }
            .filter { !it.optBoolean("draft") }
            // A release whose APK is still being built is not an update yet.
            .filter { release ->
                val assets = release.optJSONArray("assets") ?: JSONArray()
                (0 until assets.length()).any { assets.getJSONObject(it).optString("name").endsWith(".apk") }
            }
            .map { Release(it.getString("tag_name").removePrefix("v"), it.getString("html_url")) }
            .filter { it.url.startsWith("$REPOSITORY_URL/", ignoreCase = true) && compareVersions(it.version, current) > 0 }
            .maxWithOrNull { a, b -> compareVersions(a.version, b.version) }
    }

    /** Orders versions such as 1.0.0-beta1 < 1.0.0-beta2 < 1.0.0 < 1.0.1. */
    fun compareVersions(a: String, b: String): Int {
        fun numbers(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val x = numbers(a)
        val y = numbers(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val order = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (order != 0) return order
        }
        val preA = a.substringAfter('-', "")
        val preB = b.substringAfter('-', "")
        if (preA.isEmpty() || preB.isEmpty()) return preB.length.coerceAtMost(1) - preA.length.coerceAtMost(1)
        val word = preA.trimEnd(Char::isDigit).compareTo(preB.trimEnd(Char::isDigit))
        if (word != 0) return word
        fun number(v: String) = v.takeLastWhile(Char::isDigit).toIntOrNull() ?: 0
        return number(preA).compareTo(number(preB))
    }
}
