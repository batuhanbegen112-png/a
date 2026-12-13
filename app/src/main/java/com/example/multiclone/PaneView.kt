package com.example.multiclone

import android.content.Context
import android.content.Intent
import android.graphics.Matrix
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView

/**
 * Bir klonun gerçek canlı görüntüsü: uygulamaya ait bir VirtualDisplay'in yüzeyi bu SurfaceView'a bağlanır.
 * Dokunmalar, klon sürecindeki ClientHook'a yayın (broadcast) ile iletilir.
 */
class PaneView(ctx: Context, val userId: Int) : SurfaceView(ctx), SurfaceHolder.Callback {
    var displayId = -1
        private set
    var onTouched: (() -> Unit)? = null
    var scale = 0.6f // düşük çözünürlük: GPU/CPU yükünü azaltır

    private var vd: VirtualDisplay? = null
    private var vdW = 0
    private var vdH = 0

    init { holder.addCallback(this) }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (vdW == 0 && w > 0 && h > 0) {
            vdW = maxOf(320, (w * scale).toInt())
            vdH = maxOf(320, (h * scale).toInt())
            holder.setFixedSize(vdW, vdH) // görüntü sabit boyutlu; ekrana ölçeklenir
        }
    }

    override fun surfaceCreated(h: SurfaceHolder) {
        val existing = vd
        if (existing != null) { existing.surface = h.surface; return }
        if (vdW == 0) return
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val dpi = (resources.displayMetrics.densityDpi * scale).toInt().coerceAtLeast(120)
        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
        val d = dm.createVirtualDisplay("mc_$userId", vdW, vdH, dpi, h.surface, flags)
        vd = d
        displayId = d?.display?.displayId ?: -1
    }

    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}

    override fun surfaceDestroyed(h: SurfaceHolder) { vd?.surface = null }

    fun release() { vd?.release(); vd = null; displayId = -1 }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) onTouched?.invoke()
        if (vdW == 0 || width == 0 || height == 0) return true
        val m = Matrix().apply { setScale(vdW.toFloat() / width, vdH.toFloat() / height) }
        val c = MotionEvent.obtain(ev)
        c.transform(m)
        context.sendBroadcast(
            Intent(TouchBridge.touchAction(context.packageName, userId))
                .setPackage(context.packageName)
                .putExtra("ev", c),
            TouchBridge.permission(context.packageName)
        )
        c.recycle()
        return true
    }
}
