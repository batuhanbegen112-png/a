package com.example.multiclone

import top.niunaijun.blackbox.core.env.BEnvironment
import java.io.File
import java.nio.file.Files

/**
 * Finds large, stable game assets in any clone. A path is shared only when every
 * clone that already has that path contains the same SHA-256 content. Missing
 * copies are allowed, so one clone can seed a common asset for the other three.
 * Originals are never deleted or changed.
 */
object ResourceCapture {
    private val SKIP_SEGMENTS = setOf("cache", "shared_prefs", "databases", "no_backup", "code_cache")

    private fun root(pkg: String, user: Int, rootName: String): File = when (rootName) {
        "ext" -> BEnvironment.getExternalDataDir(pkg, user)
        "obb" -> BEnvironment.getExternalObbDir(pkg, user)
        else -> throw IllegalArgumentException("Bilinmeyen kaynak klasörü")
    }

    fun run(
        store: SharedResourceStore,
        manifest: ShareManifest,
        pkg: String,
        users: Int,
        minAgeMs: Long = 30_000L
    ): Int {
        require(users > 0) { "Klon sayısı geçersiz" }
        val now = System.currentTimeMillis()
        val sharedEntries = ArrayList<ShareEntry>()

        for (rootName in listOf("ext", "obb")) {
            val perUser = (0 until users).map { user -> root(pkg, user, rootName) }
            val candidates = LinkedHashMap<String, File>()

            // Use the first available copy as the source; it need not be clone 1.
            for (sourceRoot in perUser) {
                if (!sourceRoot.isDirectory) continue
                for ((relativePath, file) in collect(sourceRoot, now, minAgeMs)) {
                    if (!candidates.containsKey(relativePath)) candidates[relativePath] = file
                }
            }

            for ((relativePath, sourceFile) in candidates) {
                val sourceHash = SharedResourceStore.sha256(sourceFile)
                var valid = true

                // If another clone already has this path, require an exact content match.
                for (cloneRoot in perUser) {
                    val candidate = File(cloneRoot, relativePath)
                    if (candidate.absoluteFile == sourceFile.absoluteFile || !candidate.exists()) continue
                    val rootPath = try { cloneRoot.canonicalFile.path + File.separator } catch (_: Exception) { "" }
                    val candidatePath = try { candidate.canonicalFile.path } catch (_: Exception) { "" }
                    if (!candidate.isFile || Files.isSymbolicLink(candidate.toPath()) ||
                        rootPath.isEmpty() || !candidatePath.startsWith(rootPath) ||
                        now - candidate.lastModified() < minAgeMs ||
                        candidate.length() != sourceFile.length() ||
                        SharedResourceStore.sha256(candidate) != sourceHash) {
                        valid = false
                        break
                    }
                }
                if (!valid) continue

                val entry = store.importFile(sourceFile, sourceFile.name) ?: continue
                if (entry.sha256 != sourceHash) continue
                sharedEntries.add(ShareEntry(rootName, relativePath, entry.sha256))
            }
        }

        manifest.replacePackage(pkg, sharedEntries)
        return sharedEntries.size
    }

    private fun collect(root: File, now: Long, minAgeMs: Long): Map<String, File> {
        val result = LinkedHashMap<String, File>()
        val rootPath = try { root.canonicalFile.path + File.separator } catch (_: Exception) { return result }
        root.walkTopDown().forEach { file ->
            if (!file.isFile || Files.isSymbolicLink(file.toPath())) return@forEach
            val filePath = try { file.canonicalFile.path } catch (_: Exception) { return@forEach }
            if (!filePath.startsWith(rootPath)) return@forEach
            val relative = file.relativeTo(root).path.replace(File.separatorChar, '/')
            if (relative.split('/').any { it.lowercase() in SKIP_SEGMENTS }) return@forEach
            if (now - file.lastModified() < minAgeMs) return@forEach
            if (SharedResourceStore.tierOf(file.length()) == null) return@forEach
            if (!SharedResourceStore.eligible(file, file.name)) return@forEach
            result[relative] = file
        }
        return result
    }
}
