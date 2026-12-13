package com.example.multiclone

import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.graphics.Matrix
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView

/** A low-resolution, app-owned virtual display for one BlackBox user. */
class PaneView(ctx: Context, val userId: Int) : SurfaceView(ctx), SurfaceHolder.Callback {
    var displayId = -1
        private set
    var onTouched: (() -> Unit)? = null
    var onDisplayReady: ((Int) -> Unit)? = null
    var onDisplayError: ((Throwable) -> Unit)? = null

    // Each pane is half its cell width/height (about one quarter of its pixels).
    var scale = 0.5f

    private var vd: VirtualDisplay? = null
    private var vdW = 0
    private var vdH = 0
    private var displayRequested = false

    init { holder.addCallback(this) }

    /** Request a non-mirroring, app-owned display; no screen-capture permission is needed. */
    fun requestDisplay() {
        displayRequested = true
        createDisplayIfReady()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        val newW = maxOf(240, (w * scale).toInt())
        val newH = maxOf(180, (h * scale).toInt())
        if (newW != vdW || newH != vdH) {
            vdW = newW
            vdH = newH
            holder.setFixedSize(vdW, vdH)
            try {
                vd?.resize(vdW, vdH, densityDpi())
            } catch (t: Throwable) {
                onDisplayError?.invoke(t)
            }
        }
        createDisplayIfReady()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        createDisplayIfReady()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        val current = vd
        if (current != null && holder.surface.isValid) {
            try {
                current.setSurface(holder.surface)
            } catch (t: Throwable) {
                onDisplayError?.invoke(t)
            }
        } else {
            createDisplayIfReady()
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        try { vd?.setSurface(null) } catch (_: Throwable) { }
    }

    private fun densityDpi(): Int =
        (resources.displayMetrics.densityDpi * scale).toInt().coerceAtLeast(100)

    private fun createDisplayIfReady() {
        if (!displayRequested || vd != null || vdW <= 0 || vdH <= 0 || !holder.surface.isValid) return
        try {
            val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            // PUBLIC lets the guest activity open a window; OWN_CONTENT_ONLY prevents mirroring
            // the phone's real screen into the pane. Do not add AUTO_MIRROR.
            val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
            val created = dm.createVirtualDisplay(
                "multiclone_${userId + 1}", vdW, vdH, densityDpi(), holder.surface, flags
            ) ?: throw IllegalStateException("Android sanal ekran oluşturamadı")

            val id = created.display?.displayId ?: -1
            if (id <= 0) {
                created.release()
                throw IllegalStateException("Android geçerli bir ekran kimliği döndürmedi")
            }
            vd = created
            displayId = id
            onDisplayReady?.invoke(id)
        } catch (t: Throwable) {
            displayRequested = false
            displayId = -1
            onDisplayError?.invoke(t)
        }
    }

    fun releaseDisplay() {
        displayRequested = false
        try { vd?.release() } catch (_: Throwable) { }
        vd = null
        displayId = -1
    }

    fun release() = releaseDisplay()

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) onTouched?.invoke()
        if (vdW == 0 || width == 0 || height == 0) return true

        val matrix = Matrix().apply { setScale(vdW.toFloat() / width, vdH.toFloat() / height) }
        val copy = MotionEvent.obtain(ev)
        copy.transform(matrix)
        try {
            context.sendBroadcast(
                Intent(TouchBridge.touchAction(context.packageName, userId))
                    .setPackage(context.packageName)
                    .putExtra("ev", copy),
                TouchBridge.permission(context.packageName)
            )
        } finally {
            copy.recycle()
        }
        return true
    }
}
