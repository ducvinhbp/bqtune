package io.github.xeno_hf.rex

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import rx.session.SessionState

class RxApp : Application() {
    lateinit var repo: Repo; private set
    lateinit var platform: AndroidPlatform; private set

    override fun onCreate() {
        super.onCreate()
        platform = AndroidPlatform(this)
        repo = Repo(platform)
        repo.loadRegistry()
                AcrPackageBridge.init(filesDir, this)
        runCatching {
            java.io.File(filesDir, "tunepacks").listFiles()?.filter { it.extension == "zip" }?.forEach { zf ->
                val curManifest = java.util.zip.ZipFile(zf).use { z -> z.getEntry("manifest")?.let { z.getInputStream(it).bufferedReader().readText() } ?: "" }
                if (!curManifest.contains("serial=") || !curManifest.contains("format=${xb.tune.TunePack.FORMAT}")) {
                    val tmp = java.io.File(zf.parentFile, zf.name + ".tmp")
                    java.util.zip.ZipFile(zf).use { zin ->
                        val ctrlXml = zin.getEntry("control.xml")?.let { zin.getInputStream(it).bufferedReader().readText() } ?: ""
                        val tplXml = zin.getEntry("template.xml")?.let { zin.getInputStream(it).bufferedReader().readText() } ?: ""
                        val tf = xb.tune.TuneFile.parse(tplXml)
                        val sn = xb.tune.Definitions.parse(ctrlXml).serial
                        val plat = when (tf.mapType.uppercase()) { "AMX2", "ASX2" -> "X2"; else -> "S3" }
                        java.util.zip.ZipOutputStream(tmp.outputStream()).use { zout ->
                            for (e in zin.entries()) {
                                zout.putNextEntry(java.util.zip.ZipEntry(e.name))
                                if (e.name == "manifest") {
                                    zout.write("format=${xb.tune.TunePack.FORMAT}\nplatform=$plat\nmap_type=${tf.mapType.uppercase()}\nv=${tf.vCode}\nc=${tf.cCode}\ntable_id=${tf.tableId}\nserial=$sn\napp=BatQuaiTune\n".toByteArray())
                                } else {
                                    zin.getInputStream(e).copyTo(zout)
                                }
                                zout.closeEntry()
                            }
                        }
                    }
                    zf.delete(); tmp.renameTo(zf)
                }
            }
        }
        io.github.xeno_hf.rex.ui.AcrUiBridge.autoDownloadOnline = AcrPackageBridge.autoDownloadEnabled
        io.github.xeno_hf.rex.ui.AcrUiBridge.onAutoDownloadChanged = { AcrPackageBridge.autoDownloadEnabled = it }
        io.github.xeno_hf.rex.ui.AcrUiBridge.onGetApkStatus = { AcrPackageBridge.apkStatus() }
                                io.github.xeno_hf.rex.ui.AcrUiBridge.onGetCalInfo = { ecuMt, ecuTid ->
            val live = repo.tuning.liveEcu.value
            val realMt = live?.mapType ?: ecuMt
            val realTid = live?.tableId ?: ecuTid
            val dir = java.io.File(filesDir, "tunepacks")
            val allZips = dir.listFiles()?.filter { it.extension == "zip" }?.sortedByDescending { it.lastModified() } ?: emptyList()
            val picked = io.github.xeno_hf.rex.ui.AcrUiBridge.selectedCalFile?.let { fn -> allZips.firstOrNull { it.name == fn } }
            val targetZip = if (!realMt.isNullOrBlank() && !realTid.isNullOrBlank()) allZips.firstOrNull { it.name.equals("${realMt.uppercase()}_${realTid.trim()}.zip", true) } ?: picked ?: allZips.firstOrNull() else picked ?: allZips.firstOrNull()
            fun prodName(mt: String?) = when (mt?.uppercase()) { "AMX", "MX" -> "Mini X"; "ASX", "SX" -> "Super X"; "AMX2", "MX2" -> "Mini XX"; "ASX2", "SX2" -> "Super XX"; else -> mt ?: "—" }
            var fProd = "—"; var fTid = "—"; var fVsca = "—"; var veh = "—"; var sty = "—"
            if (targetZip != null && targetZip.exists()) {
                runCatching {
                    java.util.zip.ZipFile(targetZip).use { z ->
                        val xml = z.getEntry("template.xml")?.let { z.getInputStream(it).bufferedReader().readText() } ?: ""
                        val tf = xb.tune.TuneFile.parse(xml)
                                                fProd = prodName(tf.mapType)
                        fTid = tf.tableId
                        fVsca = "${tf.vCode.toString().padStart(2,'0')}.xx.${tf.cCode.toString().padStart(2,'0')}.${tf.aCode.toString().padStart(2,'0')}"
                        val rawLines = tf.carNote.lines()
                            .map { it.replace(Regex("[\\u4E00-\\u9FFF\\u3000-\\u303F\\uFF00-\\uFFEF]+"), " ").replace(Regex("\\s+"), " ").trim() }
                            .filter { it.isNotEmpty() && !it.startsWith("From ", ignoreCase = true) }
                        val mIdx = rawLines.indexOfFirst { it.startsWith("Model:", ignoreCase = true) }
                        if (mIdx >= 0) {
                            val mVal = rawLines[mIdx].substringAfter(":").trim()
                            val nextVal = rawLines.getOrNull(mIdx + 1)?.takeIf { !it.matches(Regex("^\\d+\\..*")) }
                            veh = listOfNotNull(mVal.takeIf { it.isNotEmpty() }, nextVal).joinToString("\n").ifEmpty { "—" }
                            val styleLines = rawLines.drop(mIdx + (if (nextVal != null) 2 else 1))
                            if (styleLines.isNotEmpty()) sty = styleLines.joinToString("\n")
                        } else if (rawLines.isNotEmpty()) {
                            sty = rawLines.joinToString("\n")
                        }
                    }
                }
            }
            val lid = live?.id
            val ecuVscaStr = if (lid != null && lid.v != null && lid.c != null) "${lid.v.toString().padStart(2,'0')}.${lid.s?.toString()?.padStart(2,'0') ?: "xx"}.${lid.c.toString().padStart(2,'0')}.${lid.a?.toString()?.padStart(2,'0') ?: "01"}" else if (!realTid.isNullOrBlank()) "Đang đọc chip..." else "—"
            io.github.xeno_hf.rex.ui.CalInfoSnapshot(
                ecuProduct = prodName(realMt),
                ecuTabId = realTid ?: "—",
                ecuVsca = ecuVscaStr,
                fileProduct = fProd, fileTabId = fTid, fileVsca = fVsca,
                vehicleInfo = veh, styleCal = sty, hasFile = targetZip != null && targetZip.exists()
            )
        }
        io.github.xeno_hf.rex.ui.AcrUiBridge.onImportAcrApk = { b -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AcrPackageBridge.importAcrApk(b) ?: AcrPackageBridge.apkStatus() } }
        io.github.xeno_hf.rex.ui.AcrUiBridge.onGetSavedMaps = { java.io.File(filesDir, "tunepacks").listFiles()?.filter { it.extension == "zip" }?.map { f -> val desc = runCatching { java.util.zip.ZipFile(f).use { z -> val m = (z.getEntry("manifest") ?: z.getEntry("manifest.json"))?.let { z.getInputStream(it).bufferedReader().readText() } ?: ""; val v = Regex("(?:^|\\n|\"v\":)v?=?(\\d+)").find(m)?.groupValues?.get(1); val c = Regex("(?:^|\\n|\"c\":)c?=?(\\d+)").find(m)?.groupValues?.get(1); if (v != null && c != null) "${f.nameWithoutExtension} (V$v C$c)" else f.nameWithoutExtension } }.getOrDefault(f.nameWithoutExtension); f.name to desc } ?: emptyList() }
        io.github.xeno_hf.rex.ui.AcrUiBridge.onDeleteSavedMap = { fname -> java.io.File(java.io.File(filesDir, "tunepacks"), fname).delete() }
        io.github.xeno_hf.rex.ui.AcrUiBridge.onImportManualMap = { b -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { AcrPackageBridge.importManualMap(b).fold({ (k, z) -> java.io.File(filesDir, "tunepacks").apply { mkdirs() }.let { java.io.File(it, "$k.zip").writeBytes(z) }; "Đã lưu vĩnh viễn: $k" }, { "Lỗi: ${it.message}" }) } }
        io.github.xeno_hf.rex.ui.AcrUiBridge.onListOnlineVersions = { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { val live = repo.tuning.liveEcu.value ?: return@withContext emptyList(); val mt = live.mapType ?: return@withContext emptyList(); val tid = live.tableId?.trim() ?: return@withContext emptyList(); val ev = live.id?.v; val ec = live.id?.c; AcrPackageBridge.listOnlineVersions(mt, tid).map { e -> io.github.xeno_hf.rex.ui.OnlineMapEntry(e.file, e.vehicle, e.vCode, e.cCode, ev != null && ec != null && e.vCode == ev && e.cCode == ec) } } }
        io.github.xeno_hf.rex.ui.AcrUiBridge.onDownloadOnlineEntry = { entry -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { val live = repo.tuning.liveEcu.value; val fallbackZip = java.io.File(filesDir, "tunepacks").listFiles()?.firstOrNull { it.extension == "zip" }; val mt = live?.mapType ?: fallbackZip?.nameWithoutExtension?.substringBefore("_") ?: "AMX"; val tid = live?.tableId?.trim() ?: fallbackZip?.nameWithoutExtension?.substringAfter("_", "") ?: ""; val onlineEntry = AcrPackageBridge.listOnlineVersions(mt, tid).firstOrNull { it.file == entry.file }; val z = if (onlineEntry != null) AcrPackageBridge.buildPackForEntry(onlineEntry, mt, tid) else null; if (z != null) { java.io.File(filesDir, "tunepacks").apply { mkdirs() }.let { java.io.File(it, "${mt.uppercase()}_$tid.zip").writeBytes(z) }; "Đã tải đúng bản & lưu vĩnh viễn: ${entry.file}" } else "Lỗi tải đúng phiên bản từ máy chủ" } }
        Tuning.onImportExternalPackage = { bytes -> AcrPackageBridge.importAcrApk(bytes) }
        Tuning.onAutoBuildPack = { mapType, tableId -> AcrPackageBridge.buildPackForEcu(mapType, tableId) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(RxService.CHANNEL, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
        )
    }
}

/**
 * 前景服務：連線期間保持程序與 CPU 存活（螢幕關掉照樣錄）。
 * Session 本身由 Repo 持有，服務只負責「活著」與通知列狀態。
 */
class RxService : Service() {
    private var wake: PowerManager.WakeLock? = null
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            repo().disconnect()
            stopSelf()
            return START_NOT_STICKY
        }
        // GPS 開著且有權限才加 location 類型（螢幕關掉也繼續定位）；沒權限就加會被系統拒
        val r = repo()
        val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
            (if (r.gpsEnabled.value && r.gps.hasPermission()) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        startForeground(1, build(getString(R.string.notif_connecting)), type)
        // 程序被系統殺掉後重建時沒有連線，不要留一個空轉的通知
        if (repo().session == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (wake == null) {
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RX:session").apply {
                setReferenceCounted(false); acquire(WAKE_HOLD_MS)
            }
        }
        if (job == null) {
            val repo = repo()
            job = repo.scope.launch {
                // 喚醒鎖定期續約：連線多久就保多久（原本固定 6 小時，長途會斷錄）。每次只保 WAKE_HOLD_MS，
                // 服務萬一沒被正常收掉，最多再佔這麼久就自動放開。不計數的鎖重新 acquire 會把到期時間往後推。
                launch { while (true) { delay(WAKE_RENEW_MS); wake?.acquire(WAKE_HOLD_MS) } }
                combine(repo.state, repo.recording) { s, r -> s to r }.collect { (s, r) ->
                    val text = when (s) {
                        SessionState.Streaming -> getString(R.string.st_connected)
                        is SessionState.Arming, is SessionState.Connecting -> getString(R.string.notif_connecting)
                        is SessionState.NoBroadcast -> getString(R.string.notif_waiting)
                        is SessionState.Reconnecting -> getString(R.string.notif_reconnecting)
                        else -> getString(R.string.not_connected)
                    } + if (r != null) getString(R.string.notif_recording) else ""
                    getSystemService(NotificationManager::class.java).notify(1, build(text))
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun build(text: String): Notification {
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, RxService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rex)
            .setContentTitle("Bát Quái Tune")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .addAction(0, getString(R.string.notif_stop), stop)
            .build()
    }

    /** 使用者從最近使用清單滑掉 App：沒開「關閉後繼續連線」就整個停掉。 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val repo = repo()
        if (!repo.runAfterClose) {
            repo.disconnect()
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        job?.cancel(); job = null
        wake?.takeIf { it.isHeld }?.release(); wake = null
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "rx_session"
        const val ACTION_STOP = "io.github.xeno_hf.rex.STOP"
        private const val WAKE_RENEW_MS = 30 * 60 * 1000L
        private const val WAKE_HOLD_MS = 2 * WAKE_RENEW_MS
        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, RxService::class.java))
        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, RxService::class.java))
    }
}

fun Context.repo(): Repo = (applicationContext as RxApp).repo



















