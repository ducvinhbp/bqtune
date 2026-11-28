package io.github.xeno_hf.rex
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.util.zip.ZipFile
import xb.container.*
object AcrPackageBridge {
    private lateinit var baseDir: File
    private var appCtx: Context? = null
    var autoDownloadEnabled: Boolean = true
    fun init(filesDir: File, ctx: Context? = null) { baseDir = File(filesDir, "acr_extracted").apply { mkdirs() }; if (ctx != null) appCtx = ctx; OfficialStock.overrideCacheDir = File(baseDir, "official-stock").apply { mkdirs() } }
    fun clearAcrApk(): String {
        File(baseDir, "definitions").deleteRecursively()
        File(baseDir, "profiles").deleteRecursively()
        File(baseDir, "keys.properties").delete()
        File(baseDir, "apk_info.txt").delete()
        File(baseDir, "active_profile.txt").delete()
        return apkStatus()
    }
    fun apkStatus(): String {
        val info = File(baseDir, "apk_info.txt")
        if (info.exists()) return info.readText()
        val cnt = File(baseDir, "definitions").let { if (it.exists()) it.walkTopDown().count { f -> f.isFile } else 0 }
        return if (cnt > 0) "Đã nạp sẵn APK aRacer ($cnt tệp định nghĩa)" else "Chưa nạp file APK aRacer"
    }
    private fun extractVersion(file: File): String? {
        val pm = appCtx?.packageManager
        val direct = runCatching { if (Build.VERSION.SDK_INT >= 33) pm?.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(0))?.versionName else @Suppress("DEPRECATION") pm?.getPackageArchiveInfo(file.absolutePath, 0)?.versionName }.getOrNull()
        if (!direct.isNullOrBlank()) return direct
        return runCatching { ZipFile(file).use { z -> z.getEntry("manifest.json")?.let { z.getInputStream(it).bufferedReader().readText() }?.let { Regex("\"version_name\"\\s*:\\s*\"([^\"]+)\"").find(it)?.groupValues?.get(1) } } }.getOrNull()
    }
    fun importAcrApk(bytes: ByteArray): String? = try {
        val tmp = File(baseDir, "import_temp.apk").apply { writeBytes(bytes) }
        val pkgVer = extractVersion(tmp)
        val res = XTunePackage.read(tmp)
        clearAcrApk()
        XTunePackage.installDefinitions(res, File(baseDir, "definitions"))
        KeyStore.save(res.keys, File(baseDir, "keys.properties"))
        val verLabel = if (!pkgVer.isNullOrBlank()) "Đã nạp sẵn APK aRacer $pkgVer" else "Đã nạp sẵn APK aRacer (${res.definitions.size} tệp định nghĩa)"
        File(baseDir, "apk_info.txt").writeText(verLabel)
        tmp.delete()

        // Auto-build common stock TunePacks after importing APK
        runCatching {
            val defsDir = File(baseDir, "definitions")
            val c = res.keys.container
            val packDef = DefinitionPack(defsDir, c)
            listOf("AMX" to "01_31_10_01", "ASX" to "01_31_10_01", "AMX2" to "01_31_10_01", "ASX2" to "01_31_10_01").forEach { (mType, tId) ->
                runCatching {
                    val packZip = TunePackZip.build(packDef, c, mType, tId, "BatQuaiTune")
                    (appCtx?.applicationContext as? RxApp)?.repo?.tuning?.savePack(packZip)
                }
            }
        }
        null
    } catch (e: Exception) { e.message ?: "Lỗi giải nén APK" }

    fun importManualMap(bytes: ByteArray): Result<Pair<String, ByteArray>> = runCatching {
        val defsDir = File(baseDir, "definitions")
        val keysFile = File(baseDir, "keys.properties")
        val c = if (keysFile.exists()) KeyStore.load(keysFile)?.container else null
        val result = TunePackZip.buildFromLocalBytes(DefinitionPack(defsDir, c), c, bytes, "BatQuaiTune")
        // Save to local packs storage
        (appCtx?.applicationContext as? RxApp)?.repo?.tuning?.savePack(result.second)
        result
    }

    fun listOnlineVersions(mapType: String, tableId: String): List<OfficialStock.Entry> = try {
        val c = KeyStore.load(File(baseDir, "keys.properties"))?.container ?: return emptyList()
        val src = OfficialStock.Source.ofMapType(mapType) ?: return emptyList()
        OfficialStock.fetchList(src, c).findAll(tableId)
    } catch (e: Exception) { emptyList() }

    fun buildPackForEntry(entry: OfficialStock.Entry, mapType: String, tableId: String): ByteArray? = try { val defsDir = File(baseDir, "definitions"); val c = KeyStore.load(File(baseDir, "keys.properties"))?.container!!; TunePackZip.buildForEntry(DefinitionPack(defsDir, c), c, entry, mapType, tableId, "BatQuaiTune") } catch (e: Exception) { null }

    fun buildPackForEcu(mapType: String, tableId: String): ByteArray? = try {
        val defsDir = File(baseDir, "definitions")
        val c = KeyStore.load(File(baseDir, "keys.properties"))?.container
        val packZip = TunePackZip.build(DefinitionPack(defsDir, c), c, mapType, tableId, "BatQuaiTune")
        (appCtx?.applicationContext as? RxApp)?.repo?.tuning?.savePack(packZip)
        packZip
    } catch (e: Exception) { null }
}

