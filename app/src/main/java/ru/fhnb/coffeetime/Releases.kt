package ru.fhnb.coffeetime

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal const val REPO = "fhnb16/coffee-time-android"
private const val MAX_APK = 128L * 1024 * 1024

data class Release(val code: Int, val version: String, val date: String, val notes: String,
                   val url: String, val size: Long, val sha: String)

internal fun parseRelease(json: String, installed: Int): Release? {
    val data = JSONObject(json)
    if (data.optBoolean("draft") || data.optBoolean("prerelease")) return null
    val tag = data.getString("tag_name")
    val code = Regex("""v1\.0\.([1-9][0-9]*)""").matchEntire(tag)
        ?.groupValues?.get(1)?.toIntOrNull() ?: return null
    if (code <= installed) return null
    val version = tag.drop(1)
    val file = "Coffee-Time-$version.apk"
    val url = "https://github.com/$REPO/releases/download/$tag/$file"
    val assets = data.getJSONArray("assets")
    val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
        .single { it.getString("name") == file }
    require(apk.getString("browser_download_url") == url)
    val digest = apk.getString("digest")
    require(digest.matches(Regex("sha256:[0-9a-f]{64}")))
    val size = apk.getLong("size")
    require(size in 1..MAX_APK)
    return Release(code, version, data.optString("published_at").take(10),
        if (data.isNull("body")) "" else data.getString("body"), url, size, digest.removePrefix("sha256:"))
}

internal fun <T> request(address: String, read: (InputStream) -> T): T {
    val http = URL(address).openConnection() as HttpURLConnection
    try {
        http.setRequestProperty("User-Agent", "CoffeeTime-Android")
        http.connectTimeout = 12_000
        http.readTimeout = 25_000
        if (http.responseCode != 200) throw IOException("HTTP ${http.responseCode}")
        return http.inputStream.use(read)
    } finally {
        http.disconnect()
    }
}

internal fun latest(code: Int, fetch: () -> String? = {
    try {
        request("https://api.github.com/repos/$REPO/releases/latest") {
            it.bufferedReader().readText()
        }
    } catch (e: IOException) {
        if (e.message == "HTTP 404") null else throw e
    }
}): Release? = fetch()?.let { parseRelease(it, code) }

internal fun copyVerified(input: InputStream, target: File, release: Release, progress: (Int) -> Unit) {
    val digest = MessageDigest.getInstance("SHA-256")
    var count = 0L
    val buffer = ByteArray(64 * 1024)
    target.outputStream().use { out ->
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            count += n
            require(count <= release.size)
            digest.update(buffer, 0, n)
            out.write(buffer, 0, n)
            progress((100 * count / release.size).toInt())
        }
    }
    val actual = digest.digest().joinToString("") { "%02x".format(it) }
    require(count == release.size && actual == release.sha)
}

internal fun validUpdate(
    pkg: String, version: Long, signers: Set<String>,
    expectedPackage: String, expectedVersion: Int, installedSigners: Set<String>,
) = pkg == expectedPackage && version == expectedVersion.toLong() &&
    installedSigners.isNotEmpty() && signers == installedSigners
