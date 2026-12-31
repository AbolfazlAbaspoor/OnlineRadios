package com.abolfazl.onlineradios

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The backup file you save and load by hand: one .zip with settings.json and, if you want, the recordings.
 * A plain .json file from an older version can still be loaded.
 */
object BackupFile {

    private const val SETTINGS = "settings.json"
    private const val REC_DIR = "recordings/"

    class Info(val parsed: BackupData.Parsed, val recordings: List<String>)

    fun recordingFiles(context: Context): List<File> =
        Recorder.folder(context).listFiles()?.filter { it.isFile && it.length() > 0 }?.sortedBy { it.name } ?: emptyList()

    /** Writes the backup to [out]. [groups] are the boxes of settings; [withRecordings] adds the recording files. */
    fun write(context: Context, out: OutputStream, groups: Set<String>, withRecordings: Boolean) {
        ZipOutputStream(out).use { zip ->
            if (groups.isNotEmpty()) {
                zip.putNextEntry(ZipEntry(SETTINGS))
                zip.write(BackupData.collect(context, groups).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            if (withRecordings) {
                val buffer = ByteArray(64 * 1024)
                for (file in recordingFiles(context)) {
                    zip.putNextEntry(ZipEntry(REC_DIR + file.name))
                    file.inputStream().use { input ->
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            zip.write(buffer, 0, n)
                        }
                    }
                    zip.closeEntry()
                }
            }
        }
    }

    private fun isZip(context: Context, uri: Uri): Boolean =
        context.contentResolver.openInputStream(uri)?.use {
            val head = ByteArray(2)
            it.read(head) == 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
        } ?: throw IllegalStateException(S.t(R.string.up_empty_file))

    /** Reads what the file holds. Throws when it is not a backup of this app. */
    fun inspect(context: Context, uri: Uri): Info {
        if (!isZip(context, uri)) {
            val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: throw IllegalStateException(S.t(R.string.up_empty_file))
            return Info(BackupData.parse(text), emptyList())
        }
        var parsed: BackupData.Parsed? = null
        val names = mutableListOf<String>()
        context.contentResolver.openInputStream(uri)?.use { raw ->
            ZipInputStream(raw).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    if (entry.name == SETTINGS) {
                        parsed = BackupData.parse(zip.readBytes().toString(Charsets.UTF_8))
                    } else if (entry.name.startsWith(REC_DIR)) {
                        safeName(entry.name)?.let { names.add(it) }
                    }
                }
            }
        }
        val settings = parsed ?: BackupData.Parsed(0L, "", "", org.json.JSONObject())
        if (parsed == null && names.isEmpty()) throw IllegalStateException(S.t(R.string.bk_not_backup))
        return Info(settings, names)
    }

    /** Only the file name counts, so a zip can never write outside the recordings folder. */
    private fun safeName(path: String): String? {
        val name = path.substringAfterLast('/')
        return if (name.isEmpty() || name == "." || name == "..") null else name
    }

    /** Puts the chosen boxes and, if asked, the recordings on this phone. Returns (settings applied, recordings copied). */
    fun restore(context: Context, uri: Uri, info: Info, groups: Set<String>, withRecordings: Boolean): Pair<Int, Int> {
        val applied = if (groups.isNotEmpty()) BackupData.apply(context, info.parsed, groups) else 0
        var copied = 0
        if (withRecordings && info.recordings.isNotEmpty()) {
            val folder = Recorder.folder(context)
            context.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(raw).use { zip ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (entry.isDirectory || !entry.name.startsWith(REC_DIR)) continue
                        val name = safeName(entry.name) ?: continue
                        val target = File(folder, name)
                        if (target.exists()) continue   // a recording you already have is kept
                        val temp = File(folder, "$name.part")
                        try {
                            temp.outputStream().use { out ->
                                while (true) {
                                    val n = zip.read(buffer)
                                    if (n < 0) break
                                    out.write(buffer, 0, n)
                                }
                            }
                            if (temp.renameTo(target)) copied++
                        } finally {
                            if (temp.exists()) temp.delete()
                        }
                    }
                }
            }
        }
        return Pair(applied, copied)
    }
}
