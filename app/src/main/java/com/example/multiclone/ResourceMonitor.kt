package com.example.multiclone

import android.app.ActivityManager
import android.content.Context
import android.system.Os
import android.system.OsConstants
import java.io.File

class ResourceMonitor(ctx: Context) {
    data class Snapshot(val pssMb: Int, val cpuPercent: Double)

    private val pids = HashMap<Int, Int>()
    private val last = HashMap<Int, Pair<Long, Long>>()
    private val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val tick = Os.sysconf(OsConstants._SC_CLK_TCK).toDouble()

    fun register(clone: Int, pid: Int) { pids[clone] = pid; last.remove(clone) }
    fun unregister(clone: Int) { pids.remove(clone); last.remove(clone) }

    fun sample(clone: Int): Snapshot? {
        val pid = pids[clone] ?: return null
        val pss = am.getProcessMemoryInfo(intArrayOf(pid)).firstOrNull()?.totalPss ?: 0
        val jiffies = readJiffies(pid) ?: return null
        val now = System.nanoTime()
        val prev = last.put(clone, jiffies to now)
        val cpu = if (prev == null) 0.0 else {
            val dt = (now - prev.second) / 1e9
            if (dt <= 0) 0.0 else ((jiffies - prev.first) / tick) / dt * 100.0
        }
        return Snapshot(pss / 1024, cpu)
    }

    private fun readJiffies(pid: Int): Long? = try {
        val s = File("/proc/$pid/stat").readText()
        val f = s.substring(s.lastIndexOf(')') + 2).split(' ')
        f[11].toLong() + f[12].toLong()
    } catch (e: Exception) { null }

    fun lowMemory(): Boolean {
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.lowMemory || mi.availMem < mi.totalMem * 0.12
    }
}
