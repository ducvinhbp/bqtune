package io.github.xeno_hf.rex.ui
object AcrUiBridge {
    var activeCalFileName: String? = null
    var autoDownloadOnline: Boolean = false
    var onAutoDownloadChanged: ((Boolean) -> Unit)? = null
    var onImportAcrApk: (suspend (ByteArray) -> String)? = null
    var onClearAcrApk: (() -> String)? = null
    var onGetApkStatus: (() -> String)? = null
    var onImportManualMap: (suspend (ByteArray) -> String)? = null
    var onGetSavedMaps: (() -> List<Pair<String, String>>)? = null
    var onDeleteSavedMap: ((String) -> Unit)? = null
    var onListOnlineVersions: (suspend () -> List<OnlineMapEntry>)? = null
    var onDownloadOnlineEntry: (suspend (OnlineMapEntry) -> String)? = null
    var selectedCalFile: String? = null; var onGetCalInfo: ((String?, String?) -> CalInfoSnapshot)? = null
}
data class CalInfoSnapshot(
    val ecuProduct: String = "—", val ecuTabId: String = "—", val ecuVsca: String = "—",
    val fileProduct: String = "—", val fileTabId: String = "—", val fileVsca: String = "—",
    val vehicleInfo: String = "—", val styleCal: String = "—", val hasFile: Boolean = false
)
data class OnlineMapEntry(val file: String, val vehicle: String, val vCode: Int?, val cCode: Int?, val matched: Boolean)



