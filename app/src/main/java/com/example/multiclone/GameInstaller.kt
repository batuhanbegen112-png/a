package com.example.multiclone

import android.content.Context
import android.net.Uri
import com.android.apksig.ApkSigner
import com.reandroid.apk.ApkBundle
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.core.env.BEnvironment
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * APK / APKS / XAPK -> BlackBox'a 4 kullanıcı (klon) olarak kurulum.
 *  - Tek APK: orijinal dosya DEĞİŞTİRİLMEDEN kurulur.
 *  - Split paketler: BlackBox split desteklemediği için ARM64 + dil/yoğunluk splitleri tek APK'da
 *    birleştirilir (ARSCLib) ve yerel anahtarla yeniden imzalanır. Bu kopya orijinalden farklıdır.
 */
object GameInstaller {
    data class Installed(val pkg: String, val note: String)

    fun install(ctx: Context, uri: Uri, users: Int): Installed {
        val core = BlackBoxCore.get()
        if (!core.waitForServicesAvailable(20000)) throw IOException("BlackBox servisleri hazır değil")
        val input = File(ctx.cacheDir, "mc_input.bin")
        ctx.contentResolver.openInputStream(uri)!!.use { i -> input.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
        val work = File(ctx.cacheDir, "mc_work").apply { deleteRecursively(); mkdirs() }
        val z = ZipFile(input)
        try {
            var apk: File = input
            var note = "Tek APK: orijinal dosya değiştirilmeden kuruldu."
            var obb: List<String> = emptyList()
            if (z.getEntry("AndroidManifest.xml") == null) {
                val r = prepareSplits(ctx, z, work)
                apk = r.first; obb = r.second; note = r.third
            }
            var pkg: String? = null
            for (u in 0 until users) {
                try { if (core.getUsers().none { it.id == u }) core.createUser(u) } catch (_: Throwable) { }
                val res = core.installPackageAsUser(apk, u)
                if (!res.success) throw IOException("Klon ${u + 1} kurulumu: ${res.msg}")
                pkg = res.packageName
            }
            val p = pkg ?: throw IOException("Paket adı alınamadı")
            if (obb.isNotEmpty()) { extractObb(z, obb, p, users); note += " OBB dosyaları dört klona çıkarıldı." }
            return Installed(p, note)
        } finally {
            z.close(); input.delete(); work.deleteRecursively()
        }
    }

    private fun foreignAbi(name: String): Boolean {
        val n = name.lowercase()
        return n.contains("armeabi") || n.contains("x86") || n.contains("mips")
    }

    private fun prepareSplits(ctx: Context, z: ZipFile, work: File): Triple<File, List<String>, String> {
        val all = z.entries().toList().filter { !it.isDirectory }
        val obb = all.filter { it.name.replace('\\', '/').contains("Android/obb/", ignoreCase = true) }.map { it.name }
        val apks = all.filter { it.name.lowercase().endsWith(".apk") }
        if (apks.isEmpty()) throw IOException("Pakette APK bulunamadı")

        val standalone = apks.filter {
            val n = it.name.lowercase(); n.startsWith("standalones/") || n.endsWith("universal.apk")
        }.maxByOrNull { it.size }
        if (standalone != null) {
            val f = File(work, "standalone.apk"); extract(z, standalone, f)
            return Triple(f, obb, "Evrensel APK kuruldu (birleştirme gerekmedi).")
        }

        val dir = File(work, "splits").apply { mkdirs() }
        val chosen = apks.filter { it.name.lowercase().startsWith("splits/") }.ifEmpty { apks }
            .filterNot { foreignAbi(it.name) }
        if (chosen.isEmpty()) throw IOException("Uygun (ARM64) split bulunamadı")
        chosen.forEachIndexed { idx, e -> extract(z, e, File(dir, "${idx}_${File(e.name).name}")) }

        val unsigned = File(work, "merged_unsigned.apk")
        val bundle = ApkBundle()
        try {
            bundle.loadApkDirectory(dir)
            val merged = bundle.mergeModules()
            merged.writeApk(unsigned)
            merged.close()
        } finally { bundle.close() }

        val signed = File(ctx.cacheDir, "mc_merged_signed.apk")
        sign(ctx, unsigned, signed)
        return Triple(signed, obb, "${chosen.size} split birleştirilip yeniden imzalandı (orijinal imza korunmadı).")
    }

    private fun extract(z: ZipFile, e: ZipEntry, out: File) {
        out.parentFile?.mkdirs()
        z.getInputStream(e).use { i -> out.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
    }

    private fun extractObb(z: ZipFile, names: List<String>, pkg: String, users: Int) {
        for (userId in 0 until users) {
            val dir = BEnvironment.getExternalObbDir(pkg, userId)
            if (!dir.exists() && !dir.mkdirs()) throw IOException("OBB klasörü oluşturulamadı: klon ${userId + 1}")
            val rootPath = dir.canonicalFile.path + File.separator
            for (name in names) {
                val entry = z.getEntry(name) ?: continue
                val normalized = name.replace('\\', '/')
                val marker = normalized.indexOf("Android/obb/", ignoreCase = true)
                if (marker < 0) continue
                val afterRoot = normalized.substring(marker + "Android/obb/".length)
                val relative = afterRoot.substringAfter('/', "")
                if (relative.isBlank()) continue
                val output = File(dir, relative)
                val canonical = output.canonicalFile.path
                if (!canonical.startsWith(rootPath)) continue
                extract(z, entry, output)
            }
        }
    }

    private fun sign(ctx: Context, input: File, out: File) {
        val pw = "multiclone".toCharArray()
        val ks = KeyStore.getInstance("PKCS12")
        ctx.assets.open("mc_sign.p12").use { ks.load(it, pw) }
        val key = ks.getKey("mc", pw) as PrivateKey
        val cert = ks.getCertificate("mc") as X509Certificate
        val cfg = ApkSigner.SignerConfig.Builder("mc", key, listOf(cert)).build()
        if (out.exists()) out.delete()
        ApkSigner.Builder(listOf(cfg))
            .setInputApk(input).setOutputApk(out)
            .setMinSdkVersion(26)
            .setV1SigningEnabled(true).setV2SigningEnabled(true)
            .build().sign()
    }
}
