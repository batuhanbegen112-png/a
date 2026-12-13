package com.example.multiclone

import top.niunaijun.blackbox.core.env.BEnvironment
import java.io.File
import java.nio.file.Files

/**
 * Klonların sanal veri dizinlerini tarar; 50 MB üstü, kararlı, hesaba özel olmayan dosyaları
 * ortak depoya taşır ve manifest'e yazar. Sonraki başlatmalarda ClientHook bu dosyaları
 * tüm klonlar için aynı blob'a yönlendirir. KLONLAR DURDURULMUŞ OLMALIDIR.
 */
object ResourceCapture {
    private val SKIP = listOf("/cache/", "/shared_prefs/", "/databases/", "/no_backup/", "/code_cache/")

    fun roots(pkg: String, user: Int): List<Pair<String, File>> = listOf(
        "ext" to BEnvironment.getExternalDataDir(pkg, user),
        "int" to BEnvironment.getDataDir(pkg, user),
        "obb" to BEnvironment.getExternalObbDir(pkg, user)
    )

    fun run(store: SharedResourceStore, manifest: ShareManifest, pkg: String, users: Int, minAgeMs: Long = 30_000L): Int {
        var n = 0
        val now = System.currentTimeMillis()
        for (u in 0 until users) for ((rootName, dir) in roots(pkg, u)) {
            if (!dir.exists()) continue
            for (f in dir.walkTopDown()) {
                if (!f.isFile || Files.isSymbolicLink(f.toPath())) continue
                val rel = f.relativeTo(dir).path.replace(File.separatorChar, '/')
                if (SKIP.any { "/$rel".contains(it) }) continue
                if (now - f.lastModified() < minAgeMs) continue
                val e = store.adopt(f, f.name) ?: continue
                manifest.add(pkg, ShareEntry(rootName, rel, e.sha256))
                n++
            }
        }
        return n
    }
}
