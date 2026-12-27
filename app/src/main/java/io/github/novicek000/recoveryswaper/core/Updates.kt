package io.github.novicek000.recoveryswaper.core

import io.github.novicek000.recoveryswaper.BuildConfig
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import org.json.JSONArray

const val REPOSITORY_URL = "https://github.com/Novicek000/RecoverySwaper"

/** [sha256] is what GitHub says about the APK, or null if it says nothing. */
data class Release(val version: String, val apkUrl: String, val sha256: String? = null)

object Updates {
    /** The newest release that is newer than [current], or null. Blocks; call it off the main thread. */
    fun check(current: String): Release? {
        val json = get(BuildConfig.RELEASES_API) { connection -> connection.inputStream.bufferedReader().use { it.readText() } }
        return newest(json, current)
    }

    /** Saves the APK of [release] to [target]. Blocks; call it off the main thread. */
    fun download(release: Release, target: File) {
        val digest = MessageDigest.getInstance("SHA-256")
        get(release.apkUrl) { connection ->
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                }
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (release.sha256 != null && release.sha256 != actual) throw IOException("the download is damaged")
    }

    private fun <T> get(url: String, read: (HttpURLConnection) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("User-Agent", "RecoverySwaper")
            if (connection.responseCode != 200) throw IOException("GitHub answered ${connection.responseCode}")
            return read(connection)
        } finally {
            connection.disconnect()
        }
    }

    fun newest(json: String, current: String, downloads: String = BuildConfig.DOWNLOADS): Release? {
        val releases = JSONArray(json)
        return (0 until releases.length()).map { releases.getJSONObject(it) }
            .filter { !it.optBoolean("draft") }
            // A release whose APK is still being built is not an update yet.
            .mapNotNull { release ->
                val assets = release.optJSONArray("assets") ?: JSONArray()
                val apk = (0 until assets.length()).map(assets::getJSONObject).find { it.optString("name").endsWith(".apk") }
                apk?.let {
                    Release(
                        release.getString("tag_name").removePrefix("v"),
                        it.getString("browser_download_url"),
                        it.optString("digest").takeIf { digest -> digest.startsWith("sha256:") }?.removePrefix("sha256:"),
                    )
                }
            }
            .filter { it.apkUrl.startsWith(downloads, ignoreCase = true) && compareVersions(it.version, current) > 0 }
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
