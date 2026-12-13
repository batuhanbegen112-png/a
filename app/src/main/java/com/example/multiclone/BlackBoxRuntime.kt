package com.example.multiclone

import android.content.Intent
import top.niunaijun.blackbox.BlackBoxCore
import java.util.concurrent.ConcurrentHashMap

/** Gerçek çekirdek: BlackBox sanal motoru. Her klon = bir BlackBox kullanıcısı (userId 0..3). */
class BlackBoxRuntime(
    private val panes: List<PaneView>,
    private val pkg: () -> String?
) : CloneRuntime {
    override val available = true
    val pids = ConcurrentHashMap<Int, Int>()

    override fun start(cloneId: Int): Result<Unit> {
        try {
            val p = pkg() ?: return Result.failure(IllegalStateException("Önce oyun ekleyin"))
            val did = panes[cloneId].displayId
            if (did <= 0) return Result.failure(IllegalStateException("Bölme yüzeyi hazır değil"))
            val core = BlackBoxCore.get()
            if (!core.isInstalled(p, cloneId)) return Result.failure(IllegalStateException("Oyun bu klona kurulu değil"))
            val intent = BlackBoxCore.getBPackageManager().getLaunchIntentForPackage(p, cloneId)
                ?: return Result.failure(IllegalStateException("Başlatma intent'i bulunamadı"))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.putExtra("mc_display_id", did) // çekirdek yamasıyla doğru VirtualDisplay'e yönlendirilir
            BlackBoxCore.getBActivityManager().startActivity(intent, cloneId)
            return Result.success(Unit)
        } catch (e: Throwable) {
            return Result.failure(e)
        }
    }

    override fun stop(cloneId: Int) {
        val p = pkg() ?: return
        try { BlackBoxCore.get().stopPackage(p, cloneId) } catch (_: Throwable) { }
        pids.remove(cloneId)
    }

    override fun pid(cloneId: Int): Int? = pids[cloneId]

    fun wipeData(cloneId: Int) {
        val p = pkg() ?: return
        stop(cloneId)
        try { BlackBoxCore.get().clearPackage(p, cloneId) } catch (_: Throwable) { }
    }
}
