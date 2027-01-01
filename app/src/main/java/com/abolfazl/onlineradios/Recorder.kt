package com.abolfazl.onlineradios

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Records the radio that is playing. It opens its own connection to the stream and writes what arrives to a
 * file, so no server is needed. A stream of MP3 or AAC is a playable file as it is. Streams made of many small
 * pieces (HLS) cannot be recorded this way.
 */
object Recorder {

    class Session(val file: File, val name: String) {
        @Volatile var bytes = 0L
        @Volatile var stopRequested = false
        @Volatile var done = false
        @Volatile var error = 0          // a string resource id, or 0
        @Volatile var call: Call? = null
        @Volatile var lastFile: File? = null   // the file being written, or the last one when the recording is cut into songs
        val startedAt = System.currentTimeMillis()
    }

    @Volatile private var current: Session? = null
    private val main = Handler(Looper.getMainLooper())

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun folder(context: Context): File =
        File(context.getExternalFilesDir(null), "Recordings").apply { mkdirs() }

    fun session(): Session? = current?.takeIf { !it.done }

    fun isRecording(): Boolean = session() != null

    fun elapsedSeconds(): Long = session()?.let { (System.currentTimeMillis() - it.startedAt) / 1000 } ?: 0L

    fun stop() {
        val s = current ?: return
        s.stopRequested = true
        s.call?.cancel()
    }

    private fun safeName(name: String): String =
        name.replace(Regex("[^\\p{L}\\p{N} ]"), "").trim().replace(' ', '_').take(40).ifEmpty { "radio" }

    private fun extension(type: String): String = when {
        type.contains("mpeg") || type.contains("mp3") -> "mp3"
        type.contains("aac") -> "aac"
        type.contains("ogg") || type.contains("opus") -> "ogg"
        else -> "mp3"
    }

    /**
     * Starts recording [url]. Returns a string resource id with the reason when it cannot start, or 0 when it started.
     * [onFinished] is called on the main thread when the recording ends, for any reason.
     */
    fun start(context: Context, name: String, url: String, maxMinutesOverride: Int? = null, onFinished: (Session) -> Unit): Int {
        val app = context.applicationContext
        val prefs = Prefs.of(app)
        if (isRecording()) return 0
        if (prefs.getBoolean(Prefs.REC_WIFI_ONLY, false)) {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            if (cm.isActiveNetworkMetered) return R.string.r_err_wifi
        }
        val maxMinutes = maxMinutesOverride ?: ((prefs.getString(Prefs.REC_MAX_MINUTES, "120") ?: "120").toIntOrNull() ?: 120)
        val splitMinutes = (prefs.getString(Prefs.REC_SPLIT_MINUTES, "0") ?: "0").toIntOrNull() ?: 0
        val perSong = prefs.getBoolean(Prefs.REC_PER_SONG, false)
        val folder = folder(app)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val session = Session(File(folder, "${safeName(name)}-$stamp.mp3"), name)
        current = session
        Thread {
            var out: FileOutputStream? = null
            var target = session.file
            try {
                val real = StreamResolver.resolve(url)
                if (real.hls) {
                    session.error = R.string.r_err_hls
                    return@Thread
                }
                val request = Request.Builder().url(real.url).header("User-Agent", "OnlineRadios")
                    .apply { if (perSong) header("Icy-MetaData", "1") }.get().build()
                val call = client.newCall(request)
                session.call = call
                if (session.stopRequested) return@Thread
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        session.error = R.string.r_err_connect
                        return@Thread
                    }
                    val ext = extension(response.header("Content-Type").orEmpty().lowercase())
                    target = File(folder, "${safeName(name)}-$stamp.$ext")
                    out = FileOutputStream(target)
                    session.lastFile = target
                    val input = response.body?.byteStream() ?: return@Thread
                    val buffer = ByteArray(16 * 1024)
                    var lastSpaceCheck = 0L
                    var partStart = System.currentTimeMillis()
                    var part = 1
                    // Radios that send song titles inside the stream can be recorded one file for each song.
                    val metaint = if (perSong) response.header("icy-metaint")?.toIntOrNull() ?: 0 else 0
                    if (metaint > 0) {
                        var title = ""
                        val audio = ByteArray(minOf(metaint, 32 * 1024))
                        songs@ while (!session.stopRequested) {
                            var remaining = metaint
                            while (remaining > 0) {
                                val n = input.read(audio, 0, minOf(audio.size, remaining))
                                if (n < 0) break@songs
                                out?.write(audio, 0, n)
                                session.bytes += n
                                remaining -= n
                            }
                            val lengthByte = input.read()
                            if (lengthByte < 0) break
                            val length = lengthByte * 16
                            if (length > 0) {
                                val meta = ByteArray(length)
                                var got = 0
                                while (got < length) {
                                    val r = input.read(meta, got, length - got)
                                    if (r < 0) break@songs
                                    got += r
                                }
                                val text = String(meta, Charsets.UTF_8).trimEnd('\u0000')
                                val next = Regex("StreamTitle='(.*?)';").find(text)?.groupValues?.get(1)?.trim().orEmpty()
                                if (next.isNotEmpty() && next != title) {
                                    title = next
                                    try { out?.close() } catch (e: Exception) { }
                                    // The piece before the first title is only a few seconds, so it is not kept.
                                    if (target.length() < 64 * 1024) try { target.delete() } catch (e: Exception) { }
                                    var file = File(folder, "${safeName(name)}-${safeName(next)}.$ext")
                                    if (file.exists()) file = File(folder, "${safeName(name)}-${safeName(next)}-$stamp.$ext")
                                    target = file
                                    out = FileOutputStream(target)
                                    session.lastFile = target
                                }
                            }
                            val now = System.currentTimeMillis()
                            if (maxMinutes > 0 && now - session.startedAt > maxMinutes * 60_000L) {
                                session.error = R.string.r_limit
                                break
                            }
                            if (now - lastSpaceCheck > 5000) {
                                lastSpaceCheck = now
                                if (folder.usableSpace < 50L * 1024 * 1024) {
                                    session.error = R.string.r_err_space
                                    break
                                }
                            }
                        }
                        return@use
                    }
                    while (!session.stopRequested) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out?.write(buffer, 0, n)
                        session.bytes += n
                        val now = System.currentTimeMillis()
                        if (maxMinutes > 0 && now - session.startedAt > maxMinutes * 60_000L) {
                            session.error = R.string.r_limit
                            break
                        }
                        // A long recording can be cut into parts, so each file stays small and easy to share.
                        if (splitMinutes > 0 && now - partStart > splitMinutes * 60_000L) {
                            try { out?.close() } catch (e: Exception) { }
                            part++
                            partStart = now
                            target = File(folder, "${safeName(name)}-$stamp-p$part.$ext")
                            out = FileOutputStream(target)
                        }
                        if (now - lastSpaceCheck > 5000) {
                            lastSpaceCheck = now
                            if (folder.usableSpace < 50L * 1024 * 1024) {
                                session.error = R.string.r_err_space
                                break
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                // A stop by the user cancels the call, which ends here too. Only a real failure is an error.
                if (!session.stopRequested && session.bytes == 0L) session.error = R.string.r_err_connect
            } finally {
                try { out?.close() } catch (e: Exception) { }
                if (session.bytes < 1024) {
                    try { target.delete() } catch (e: Exception) { }
                    try { session.file.delete() } catch (e: Exception) { }
                }
                session.done = true
                main.post { onFinished(session) }
            }
        }.start()
        return 0
    }

    /** The file a finished session made (its extension may differ from the first guess). */
    fun fileOf(context: Context, session: Session): File? =
        session.lastFile?.takeIf { it.exists() && it.length() > 0 }
            ?: folder(context).listFiles()?.filter {
            val base = session.file.nameWithoutExtension
            (it.name.startsWith("$base.") || it.name.startsWith("$base-p")) && it.length() > 0
        }?.minByOrNull { it.name.length }

    /** Deletes recordings older than the number of days chosen in Settings. Run in the background. */
    fun cleanOld(context: Context) {
        val days = (Prefs.of(context).getString(Prefs.REC_KEEP_DAYS, "0") ?: "0").toIntOrNull() ?: 0
        if (days <= 0) return
        val limit = System.currentTimeMillis() - days * 24L * 60 * 60 * 1000
        folder(context).listFiles()?.forEach { if (it.isFile && it.lastModified() < limit) it.delete() }
    }
}
