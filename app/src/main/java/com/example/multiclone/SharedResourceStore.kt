package com.example.multiclone

import java.io.File
import java.io.IOException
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

    /** Copies an eligible file into the shared store; the original is never deleted or modified. */
    fun importFile(file: File, name: String): ResourceEntry? {
        if (!eligible(file, name)) return null
        val sha = sha256(file)
        val blob = File(blobs, sha)
        if (!blob.exists()) {
            val tmp = File(parts, "copy_${System.nanoTime()}.part")
            file.inputStream().use { input -> tmp.outputStream().use { output -> input.copyTo(output, 1 shl 16) } }
            if (tmp.length() != file.length() || sha256(tmp) != sha) {
                tmp.delete()
                throw IOException("Ortak kopya doğrulanamadı: ${file.name}")
            }
            if (!tmp.renameTo(blob)) {
                tmp.delete()
                throw IOException("Ortak depoya taşınamadı: ${file.name}")
            }
            blob.setReadOnly()
        }
        return ResourceEntry(sha, blob.length(), tierOf(blob.length())!!, blob)
    }


}
