package com.example.multiclone

import android.app.Activity
import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Process
import android.view.MotionEvent
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.configuration.AppLifecycleCallback
import top.niunaijun.blackbox.core.IOCore
import java.io.File
import java.lang.ref.WeakReference

/**
 * KLON SÜRECİNDE çalışır (sanal uygulamanın süreci).
 *  1) Uygulama başlamadan önce: ortak kaynak dosyalarını tüm klonlar için aynı blob'a yönlendirir.
 *  2) Uygulama başladıktan sonra: dokunma yayınlarını en üstteki Activity'ye iletir ve PID'i ana sürece bildirir.
 */
class ClientHook : AppLifecycleCallback() {
    @Volatile private var top: WeakReference<Activity>? = null

    override fun beforeCreateApplication(packageName: String?, processName: String?, context: Context?, userId: Int) {
        try {
            val pkg = packageName ?: return
            val host = BlackBoxCore.getContext()
            val shared = File(host.filesDir, "shared")
            val entries = ShareManifest(File(shared, "manifest.json")).load()[pkg] ?: return
            for (e in entries) {
                val blob = File(shared, "blobs/${e.sha}")
                if (!blob.exists()) continue
                for (orig in gamePaths(pkg, e)) IOCore.get().addRedirect(orig, blob.absolutePath)
            }
        } catch (_: Throwable) { }
    }

    private fun gamePaths(pkg: String, e: ShareEntry): List<String> = when (e.root) {
        "ext" -> listOf(
            "/storage/emulated/0/Android/data/$pkg/${e.rel}",
            "/sdcard/Android/data/$pkg/${e.rel}",
            "/storage/self/primary/Android/data/$pkg/${e.rel}")
        "int" -> listOf("/data/user/0/$pkg/${e.rel}", "/data/data/$pkg/${e.rel}")
        "obb" -> listOf(
            "/storage/emulated/0/Android/obb/$pkg/${e.rel}",
            "/sdcard/Android/obb/$pkg/${e.rel}")
        else -> emptyList()
    }

    override fun afterApplicationOnCreate(packageName: String?, processName: String?, application: Application?, userId: Int) {
        try {
            val app = application ?: return
            val host = BlackBoxCore.getContext()
            val hostPkg = host.packageName
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(a: Activity) { top = WeakReference(a) }
                override fun onActivityPaused(a: Activity) { if (top?.get() === a) top = null }
                override fun onActivityCreated(a: Activity, b: Bundle?) {}
                override fun onActivityStarted(a: Activity) {}
                override fun onActivityStopped(a: Activity) {}
                override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
                override fun onActivityDestroyed(a: Activity) {}
            })
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    i.setExtrasClassLoader(MotionEvent::class.java.classLoader)
                    val ev = i.getParcelableExtra<MotionEvent>("ev") ?: return
                    top?.get()?.dispatchTouchEvent(ev)
                    ev.recycle()
                }
            }
            host.registerReceiver(receiver,
                IntentFilter(TouchBridge.touchAction(hostPkg, userId)),
                TouchBridge.permission(hostPkg), null)
            host.sendBroadcast(
                Intent(TouchBridge.readyAction(hostPkg)).setPackage(hostPkg)
                    .putExtra("userId", userId).putExtra("pid", Process.myPid()),
                TouchBridge.permission(hostPkg))
        } catch (_: Throwable) { }
    }
}
