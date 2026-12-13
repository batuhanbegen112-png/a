package com.example.multiclone

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import top.niunaijun.blackbox.BlackBoxCore
import java.io.File

class MultiCloneActivity : Activity() {
    private val N = 4
    private lateinit var store: SharedResourceStore
    private lateinit var manifest: ShareManifest
    private lateinit var monitor: ResourceMonitor
    private lateinit var runtime: BlackBoxRuntime
    private val ui = Handler(Looper.getMainLooper())
    private val panes = ArrayList<PaneView>()
    private val cells = ArrayList<FrameLayout>()
    private val rows = ArrayList<LinearLayout>()
    private val statuses = ArrayList<TextView>()
    private val running = BooleanArray(N)
    private val launching = BooleanArray(N)
    private val launchTimeouts = arrayOfNulls<Runnable>(N)
    private var active = 0
    private var full = -1
    private lateinit var info: TextView
    private lateinit var warn: TextView
    private val REQ_GAME = 1
    private val pendingStarts = linkedSetOf<Int>()
    private val prefs by lazy { getSharedPreferences("mc", MODE_PRIVATE) }
    private var pkg: String?
        get() = prefs.getString("pkg", null)
        set(v) { prefs.edit().putString("pkg", v).apply() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val ready = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val u = i.getIntExtra("userId", -1)
            val pid = i.getIntExtra("pid", 0)
            if (u in 0 until N && pid > 0) {
                runtime.pids[u] = pid
                monitor.register(u, pid)
                running[u] = true
                launching[u] = false
                launchTimeouts[u]?.let { ui.removeCallbacks(it) }
                launchTimeouts[u] = null
                statuses[u].text = "Çalışıyor (pid $pid)"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = File(filesDir, "shared")
        store = SharedResourceStore(shared)
        manifest = ShareManifest(File(shared, "manifest.json"))
        monitor = ResourceMonitor(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF101010.toInt())
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        info = TextView(this).apply { setTextColor(0xFFE0E0E0.toInt()); textSize = 12f }
        warn = TextView(this).apply { setTextColor(0xFFFFB74D.toInt()); textSize = 11f }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun tb(t: String, f: () -> Unit) = Button(this).apply {
            text = t; textSize = 10f; minHeight = 0; minimumHeight = 0; setPadding(dp(6), dp(4), dp(6), dp(4))
            setOnClickListener { f() }
        }
        bar.addView(tb("Oyun ekle") { pickGame() })
        bar.addView(tb("Kaynak paylaş") { shareResources() })
        bar.addView(tb("Dört'ü başlat") { startAll() })
        bar.addView(tb("BlackBox") { startActivity(Intent(this, top.niunaijun.blackboxa.view.main.WelcomeActivity::class.java)) })
        root.addView(info); root.addView(bar); root.addView(warn)

        for (r in 0..1) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0..1) {
                val id = r * 2 + c
                val cell = makeCell(id)
                row.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
            }
            rows.add(row)
            root.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(root)

        runtime = BlackBoxRuntime(panes) { pkg }
        panes.forEachIndexed { index, pane ->
            pane.onDisplayReady = {
                if (pendingStarts.remove(index)) launchClone(index)
            }
            pane.onDisplayError = { error ->
                pendingStarts.remove(index)
                launching[index] = false
                statuses[index].text = "Ekran hatası"
                warn.text = "Klon ${index + 1}: ${error.message ?: error.javaClass.simpleName}"
            }
        }
        val host = packageName
        registerReceiver(ready, IntentFilter(TouchBridge.readyAction(host)), TouchBridge.permission(host), null)
        select(0)
        refreshInfo()
        tick.run()
    }

    private fun makeCell(id: Int): FrameLayout {
        val cell = FrameLayout(this)
        val pane = PaneView(this, id).apply { onTouched = { select(id) } }
        panes.add(pane)
        cell.addView(pane, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0x99000000.toInt())
        }
        val st = TextView(this).apply { text = "Klon ${id + 1}: durdu"; setTextColor(Color.WHITE); textSize = 10f; setPadding(dp(4), 0, 0, 0) }
        statuses.add(st)
        head.addView(st, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fun b(t: String, f: () -> Unit) = Button(this).apply {
            text = t; textSize = 11f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(8), dp(2), dp(8), dp(2)); setOnClickListener { f() }
        }
        head.addView(b("▶") { start(id) })
        head.addView(b("■") { stop(id) })
        head.addView(b("↻") { stop(id); ui.postDelayed({ start(id) }, 1500) })
        head.addView(b("⌫") { wipe(id) })
        head.addView(b("⛶") { toggleFull(id) })
        cell.addView(head, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        cells.add(cell)
        return cell
    }

    private fun select(id: Int) {
        active = id
        cells.forEachIndexed { i, c ->
            c.foreground = GradientDrawable().apply {
                setStroke(dp(2), if (i == id) 0xFF4DB6AC.toInt() else 0xFF2A2A2A.toInt()); setColor(Color.TRANSPARENT)
            }
        }
    }

    private fun toggleFull(id: Int) {
        full = if (full == id) -1 else id
        for (i in 0 until N) cells[i].visibility = if (full == -1 || full == i) View.VISIBLE else View.GONE
        for (r in 0..1) rows[r].visibility = if (cells[r * 2].visibility == View.GONE && cells[r * 2 + 1].visibility == View.GONE) View.GONE else View.VISIBLE
        select(id)
    }

    private fun startAll() {
        if (!ensureFileAccess()) return
        for (id in 0 until N) {
            if (!running[id] && !launching[id]) pendingStarts.add(id)
        }
        ensureDisplays()
    }

    private fun start(id: Int) {
        if (!ensureFileAccess() || running[id] || launching[id]) return
        pendingStarts.add(id)
        ensureDisplays()
    }

    private fun ensureFileAccess(): Boolean {
        if (BlackBoxCore.get().hasAllFilesAccess()) return true
        BlackBoxCore.get().requestAllFilesAccess(this)
        warn.text = "Tüm dosya erişimini verin; sonra yeniden başlatın"
        return false
    }

    private fun ensureDisplays() {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS)) {
            pendingStarts.clear()
            warn.text = "Bu telefon sanal ekranlarda uygulama çalıştırmayı desteklemiyor. Android sistem desteği gerekiyor."
            return
        }

        for (id in pendingStarts.toList()) {
            if (panes[id].displayId > 0) {
                pendingStarts.remove(id)
                launchClone(id)
            } else {
                statuses[id].text = "Sanal ekran hazırlanıyor…"
                panes[id].requestDisplay()
            }
        }
    }

    private fun launchClone(id: Int) {
        if (id !in 0 until N || running[id] || launching[id]) return
        launching[id] = true
        runtime.start(id)
            .onSuccess {
                statuses[id].text = "Başlatılıyor…"
                val timeout = Runnable {
                    if (launching[id] && !running[id]) {
                        launching[id] = false
                        statuses[id].text = "Başlatma yanıtı yok"
                        warn.text = "Klon ${id + 1} 15 saniyede başlamadı. Cihazın ikincil ekran desteğini ve oyun uyumluluğunu kontrol edin."
                    }
                    launchTimeouts[id] = null
                }
                launchTimeouts[id] = timeout
                ui.postDelayed(timeout, 15_000)
            }
            .onFailure {
                launching[id] = false
                launchTimeouts[id]?.let { timeout -> ui.removeCallbacks(timeout) }
                launchTimeouts[id] = null
                statuses[id].text = "Başlatma hatası"
                warn.text = "Klon ${id + 1}: ${it.message}"
            }
    }

    @Deprecated("Deprecated in Android API; retained for compatibility with the app's min SDK")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req != REQ_GAME || res != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        warn.text = "Kuruluyor (APKS ise birleştirme birkaç dakika sürebilir)…"
        Thread {
            try {
                val r = GameInstaller.install(this, uri, N)
                runOnUiThread { pkg = r.pkg; warn.text = r.note; refreshInfo() }
            } catch (e: Throwable) {
                runOnUiThread { warn.text = "Kurulum hatası: ${e.message}" }
            }
        }.start()
    }

    private fun stop(id: Int) {
        pendingStarts.remove(id)
        launchTimeouts[id]?.let { ui.removeCallbacks(it) }
        launchTimeouts[id] = null
        runtime.stop(id)
        panes[id].releaseDisplay()
        launching[id] = false
        running[id] = false
        monitor.unregister(id)
        statuses[id].text = "Klon ${id + 1}: durdu"
    }

    private fun wipe(id: Int) {
        AlertDialog.Builder(this).setMessage("Klon ${id + 1} hesap/kayıt verisi silinsin mi? Diğer klonlar etkilenmez.")
            .setPositiveButton("Sil") { _, _ -> stop(id); runtime.wipeData(id); statuses[id].text = "Veri silindi" }
            .setNegativeButton("İptal", null).show()
    }

    private fun pickGame() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }, REQ_GAME)
    }


    private fun shareResources() {
        val p = pkg ?: run { warn.text = "Önce oyun ekleyin"; return }
        if (running.any { it }) { warn.text = "Önce tüm klonları durdurun, sonra paylaştırın"; return }
        warn.text = "Kaynaklar taranıyor ve karma hesaplanıyor…"
        Thread {
            try {
                val n = ResourceCapture.run(store, manifest, p, N)
                runOnUiThread {
                    warn.text = if (n == 0) "Paylaşılacak uygun dosya bulunamadı (≥50 MB, 30 sn'dir değişmeyen, hesaba özel olmayan)"
                    else "$n dosya ortak depoya alındı; klonlar bir sonraki başlatmada kullanır"
                    refreshInfo()
                }
            } catch (e: Throwable) { runOnUiThread { warn.text = "Paylaşım hatası: ${e.message}" } }
        }.start()
    }

    private fun refreshInfo() {
        info.text = "Oyun: ${pkg ?: "yok"} | Ortak depo: ${store.list().size} dosya, ${store.totalBytes() / 1048576} MB | Boş: ${filesDir.usableSpace / 1048576} MB"
    }

    private val tick = object : Runnable {
        override fun run() {
            for (i in 0 until N) if (running[i]) {
                val s = monitor.sample(i)
                if (s == null) { running[i] = false; statuses[i].text = "Klon ${i + 1}: süreç yok" }
                else statuses[i].text = "Klon ${i + 1}: RAM ${s.pssMb} MB | CPU %.0f%%".format(s.cpuPercent)
            }
            if (monitor.lowMemory()) warn.text = "Bellek az: bir klonu kapatın"
            ui.postDelayed(this, 10000)
        }
    }

    override fun onDestroy() {
        ui.removeCallbacks(tick)
        launchTimeouts.forEach { timeout -> if (timeout != null) ui.removeCallbacks(timeout) }
        try { unregisterReceiver(ready) } catch (_: Throwable) { }
        panes.forEach { it.release() }
        super.onDestroy()
    }
}
