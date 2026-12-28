package tech.davshn.narsilwatch.data

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tech.davshn.narsilwatch.domain.NarsilState
import tech.davshn.narsilwatch.domain.artVariant
import tech.davshn.narsilwatch.domain.isStale

// Where the watch keeps the topic, the key, and the last state it read, so
// the tile and the complication draw at once, offline too.
class StatusRepository(context: Context) {
    val appContext: Context = context.applicationContext
    private val prefs = appContext.getSharedPreferences("narsil", Context.MODE_PRIVATE)
    private fun artFile(day: Boolean) = File(appContext.filesDir, if (day) "art-claro.png" else "art-oscuro.png")

    // Another topic is another PC's state: what was read from the old one goes.
    var topic: String
        get() = prefs.getString(TOPIC, "").orEmpty()
        set(value) = synchronized(LOCK) {
            val before = statusTopic
            val edit = prefs.edit().putString(TOPIC, value.trim())
            if (statusTopicOf(value.trim()) != before) edit.remove(RAW).remove(CHECKED_AT)
            edit.apply()
        }

    // Kept wrapped by the watch's keystore (KeyVault); a key an older version
    // left in the clear is wrapped the first time it is read. Empty when
    // there is none, or when the keystore no longer opens it.
    var key: String
        get() = synchronized(LOCK) {
            val stored = prefs.getString(KEY, "").orEmpty()
            when {
                stored.isEmpty() -> ""
                !stored.startsWith(KeyVault.PREFIX) -> {
                    KeyVault.wrap(stored)?.let { store(it, stored) }
                    stored
                }
                opened?.first == stored -> opened?.second.orEmpty()
                else -> KeyVault.unwrap(stored)?.also { opened = stored to it }.orEmpty()
            }
        }
        set(value) = synchronized(LOCK) {
            val plain = value.trim()
            if (plain.isEmpty()) {
                prefs.edit().remove(KEY).apply()
            } else {
                // a key the keystore refuses to wrap is kept as a bare
                // prefix: unreadable, so the watch still asks for it
                store(KeyVault.wrap(plain) ?: KeyVault.PREFIX, plain)
            }
        }

    private fun store(wrapped: String, plain: String) {
        if (wrapped != KeyVault.PREFIX) opened = wrapped to plain
        prefs.edit().putString(KEY, wrapped).apply()
    }

    // What the parser opens the state with: null only when the watch has no
    // key at all. A key it cannot read stays a key, one that opens nothing,
    // so a state in the clear is still refused.
    private val sealKey: String?
        get() = if (prefs.getString(KEY, "").orEmpty().isEmpty()) null else key

    // There is a key, but the keystore no longer opens it.
    val isKeyLost: Boolean get() = sealKey?.isEmpty() == true

    val isConfigured: Boolean get() = topic.isNotEmpty()

    // The topic the PC publishes its state on: the alerts' topic + "-estado".
    val statusTopic: String
        get() = statusTopicOf(topic)

    private fun statusTopicOf(topic: String) = topic.removeSuffix(STATUS_SUFFIX) + STATUS_SUFFIX

    // The last state read, and when the watch last asked (ms), whatever came
    // back: the tile asks again only once this is old, so it must move on a
    // failure too, or each redraw would ask again at once.
    fun cached(): NarsilState? = (StatusParser.parse(prefs.getString(RAW, "").orEmpty(), sealKey) as? StatusResult.Ok)?.state

    private val checkedAt: Long get() = prefs.getLong(CHECKED_AT, 0)

    // Whether it is time to ask again. Never before the watch is set up.
    fun needsRefresh(nowMs: Long): Boolean = isConfigured && isStale(checkedAt, nowMs)

    // Narsil's drawing for the time of day; the other one until it arrives.
    fun art(day: Boolean): ByteArray? =
        (artFile(day).takeIf { it.exists() } ?: artFile(!day).takeIf { it.exists() })?.readBytes()

    // Asks ntfy.sh for the latest state; keeps it when there is one. One at a
    // time: the worker and the app can ask at once.
    suspend fun refresh(): StatusResult = withContext(Dispatchers.IO) { REFRESHING.withLock { read() } }

    private fun read(): StatusResult {
        if (!isConfigured) return StatusResult.Empty
        val asked = statusTopic
        keepFor(asked) { putLong(CHECKED_AT, System.currentTimeMillis()) }
        val url = "$NTFY/${URLEncoder.encode(asked, "UTF-8")}/json?poll=1&since=latest"
        val lines = try {
            get(url, MAX_STATE)?.toString(Charsets.UTF_8)
        } catch (_: IOException) {
            null
        } ?: return StatusResult.Unreachable
        val result = StatusParser.parse(lines, sealKey)
        if (result is StatusResult.Ok) {
            keepFor(asked) { putString(RAW, lines) }
            result.state.art?.let { fetchArt(it) }
        }
        return result
    }

    // Writes only while the watch is still on the topic that was asked: it can
    // change in the seconds an answer takes.
    private fun keepFor(asked: String, write: SharedPreferences.Editor.() -> Unit) = synchronized(LOCK) {
        if (statusTopic == asked) prefs.edit().apply(write).apply()
    }

    // Narsil's art, only the drawings her repository publishes: whoever knows
    // an unsealed topic could write to it. Both drawings, dark and light, so
    // the watch turns at 6 and 18 with no network.
    private fun fetchArt(url: String) {
        if (!Art.isNarsilUrl(url)) return
        for (day in listOf(false, true)) {
            val variant = artVariant(url, day)
            val urlKey = if (day) ART_URL_DAY else ART_URL_NIGHT
            if (variant == prefs.getString(urlKey, null)) continue
            val bytes = try {
                get(variant, MAX_ART)
            } catch (_: IOException) {
                null
            } ?: continue
            if (!Art.isDrawing(bytes)) continue
            if (!keepArt(artFile(day), bytes)) continue
            prefs.edit().putString(urlKey, variant).apply()
        }
        // The single drawing older versions kept.
        File(appContext.filesDir, "art.png").delete()
        prefs.edit().remove("artUrl").apply()
    }

    // Whole or not at all: the tile can read the drawing at any moment.
    private fun keepArt(file: File, bytes: ByteArray): Boolean {
        val next = File(file.path + ".new")
        return try {
            next.writeBytes(bytes)
            next.renameTo(file)
        } catch (_: IOException) {
            false
        }
    }

    private fun get(url: String, limit: Int): ByteArray? {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = TIMEOUT
        conn.readTimeout = TIMEOUT
        conn.instanceFollowRedirects = false
        return try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            conn.inputStream.use { input ->
                val bytes = input.readNBytesCompat(limit + 1)
                if (bytes.size > limit) null else bytes
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < n) {
            val read = read(buf, 0, minOf(buf.size, n - out.size()))
            if (read < 0) break
            out.write(buf, 0, read)
        }
        return out.toByteArray()
    }

    private companion object {
        const val NTFY = "https://ntfy.sh"
        const val STATUS_SUFFIX = "-estado"

        val LOCK = Any()
        val REFRESHING = Mutex()

        // the stored key and what it opens to, so the keystore is asked once
        @Volatile
        var opened: Pair<String, String>? = null
        const val TIMEOUT = 10_000
        const val MAX_STATE = 64 * 1024
        const val MAX_ART = 256 * 1024
        const val TOPIC = "topic"
        const val KEY = "key"
        const val RAW = "raw"
        const val CHECKED_AT = "checkedAt"
        const val ART_URL_NIGHT = "artUrlNight"
        const val ART_URL_DAY = "artUrlDay"
    }
}
