package com.example.multiclone

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** root: "ext" (Android/data), "int" (dahili veri), "obb". rel: kökten göreli yol. */
data class ShareEntry(val root: String, val rel: String, val sha: String)

/** Hangi oyun dosyasının ortak depodaki hangi blob'a karşılık geldiği. Tüm süreçlerce okunur. */
class ShareManifest(private val file: File) {
    @Synchronized
    fun load(): MutableMap<String, MutableList<ShareEntry>> {
        val out = HashMap<String, MutableList<ShareEntry>>()
        if (!file.exists()) return out
        try {
            val o = JSONObject(file.readText())
            for (pkg in o.keys()) {
                val a = o.getJSONArray(pkg)
                val l = ArrayList<ShareEntry>()
                for (i in 0 until a.length()) {
                    val e = a.getJSONObject(i)
                    l.add(ShareEntry(e.getString("root"), e.getString("rel"), e.getString("sha")))
                }
                out[pkg] = l
            }
        } catch (_: Exception) { }
        return out
    }

    @Synchronized
    fun add(pkg: String, e: ShareEntry) {
        val m = load()
        val l = m.getOrPut(pkg) { ArrayList() }
        l.removeAll { it.root == e.root && it.rel == e.rel }
        l.add(e)
        val o = JSONObject()
        for ((k, v) in m) {
            val a = JSONArray()
            for (x in v) a.put(JSONObject().put("root", x.root).put("rel", x.rel).put("sha", x.sha))
            o.put(k, a)
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(file)
    }
    @Synchronized
    fun replacePackage(pkg: String, entries: List<ShareEntry>) {
        val current = load()
        if (entries.isEmpty()) current.remove(pkg) else current[pkg] = entries.toMutableList()
        val out = JSONObject()
        for ((key, value) in current) {
            val array = JSONArray()
            for (entry in value) {
                array.put(JSONObject().put("root", entry.root).put("rel", entry.rel).put("sha", entry.sha))
            }
            out.put(key, array)
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(out.toString())
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            if (!tmp.renameTo(file)) {
                tmp.delete()
                throw IllegalStateException("Paylaşım listesi kaydedilemedi")
            }
        }
    }

}
