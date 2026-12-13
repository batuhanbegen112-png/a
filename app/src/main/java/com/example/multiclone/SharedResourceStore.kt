package com.example.multiclone

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class Tier { FIRST, SECOND }

data class ResourceEntry(val sha256: String, val size: Long, val tier: Tier, val file: File)

/** Ortak, içerik-adresli (SHA-256), salt-okunur kaynak deposu. */
class SharedResourceStore(root: File) {
    private val blobs = File(root, "blobs").apply { mkdirs() }
    private val parts = File(root, "partial").apply { mkdirs() }

    companion object {
        const val FIRST_MIN = 400L * 1024 * 1024
        const val SECOND_MIN = 50L * 1024 * 1024
        private val PRIVATE_EXT = setOf("db", "sqlite", "sqlite3", "xml", "json", "log", "lock", "journal", "wal", "shm", "dat", "sav", "plist")

        fun tierOf(size: Long): Tier? = when {
            size > FIRST_MIN -> Tier.FIRST
            size > SECOND_MIN -> Tier.SECOND
            else -> null
        }

        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { ins ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        /** Boyut + uzantı + SQLite başlığı: hesaba/oturuma özel olabilecek dosyaları ele. */
        fun eligible(file: File, name: String): Boolean {
            if (tierOf(file.length()) == null) return false
            if (name.substringAfterLast('.', "").lowercase() in PRIVATE_EXT) return false
            return try {
                file.inputStream().use { ins ->
                    val h = ByteArray(15); val n = ins.read(h)
                    !(n == 15 && String(h, Charsets.ISO_8859_1) == "SQLite format 3")
                }
            } catch (e: IOException) { false }
        }
    }

    fun blobFile(sha: String) = File(blobs, sha)

    fun list(): List<ResourceEntry> =
        (blobs.listFiles() ?: emptyArray()).mapNotNull { f ->
            tierOf(f.length())?.let { ResourceEntry(f.name, f.length(), it, f) }
        }

    fun totalBytes(): Long = list().sumOf { it.size }

    /** Var olan bir dosyayı depoya TAŞIR (aynı içerik varsa kopyayı siler). Uygun değilse dokunmaz. */
    fun adopt(file: File, name: String): ResourceEntry? {
        if (!eligible(file, name)) return null
        val sha = sha256(file)
        val blob = File(blobs, sha)
        if (blob.exists()) {
            file.delete()
        } else {
            move(file, blob)
            blob.setReadOnly()
        }
        return ResourceEntry(sha, blob.length(), tierOf(blob.length())!!, blob)
    }

    private fun move(src: File, dst: File) {
        if (src.renameTo(dst)) return
        val tmp = File(parts, "move_${System.nanoTime()}.part")
        src.inputStream().use { i -> tmp.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
        if (tmp.length() != src.length() || !tmp.renameTo(dst)) {
            tmp.delete(); throw IOException("Kopya doğrulanamadı: ${src.name}")
        }
        src.delete()
    }

    fun importStream(input: InputStream, name: String): ResourceEntry? {
        val tmp = File(parts, "import_${System.nanoTime()}.part")
        tmp.outputStream().use { out -> input.copyTo(out, 1 shl 16) }
        return finalizePart(tmp, sha256(tmp), name, null)
    }

    /** Range ile devam eden indirme; aynı URL tekrar çağrılırsa kaldığı yerden sürer. */
    fun download(url: String, expectedSha256: String?, onProgress: (Long, Long) -> Unit): ResourceEntry? {
        val key = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(32)
        val part = File(parts, "$key.part")
        val have = if (part.exists()) part.length() else 0L
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
        val code = c.responseCode
        var offset = have
        when (code) {
            206 -> {}
            200 -> { offset = 0; part.delete() }
            416 -> { c.disconnect(); return finalizePart(part, sha256(part), nameOf(url), expectedSha256) }
            else -> { c.disconnect(); throw IOException("HTTP $code") }
        }
        val total = if (code == 206) offset + c.contentLengthLong else c.contentLengthLong
        FileOutputStream(part, offset > 0).use { out ->
            c.inputStream.use { ins ->
                val buf = ByteArray(1 shl 16)
                var done = offset
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    onProgress(done, total)
                }
            }
        }
        c.disconnect()
        return finalizePart(part, sha256(part), nameOf(url), expectedSha256)
    }

    private fun nameOf(url: String) = url.substringBefore('?').substringAfterLast('/')

    private fun finalizePart(part: File, sha: String, name: String, expected: String?): ResourceEntry? {
        if (expected != null && !expected.equals(sha, ignoreCase = true)) {
            part.delete(); throw IOException("SHA-256 uyuşmuyor")
        }
        if (!eligible(part, name)) { part.delete(); return null }
        val blob = File(blobs, sha)
        if (blob.exists()) part.delete()
        else { if (!part.renameTo(blob)) throw IOException("Depoya taşınamadı"); blob.setReadOnly() }
        return ResourceEntry(sha, blob.length(), tierOf(blob.length())!!, blob)
    }
}
