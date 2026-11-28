package io.github.xeno_hf.rex.ui

import io.github.xeno_hf.rex.Fs
import io.github.xeno_hf.rex.SessionDir
import io.github.xeno_hf.rex.res.R
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path as IoPath
import rx.defs.Loga
import rx.session.Recorder
import rx.session.ShareExport
import rx.session.XblPack
import rx.session.ZipStore

private val CORE_EXACT = listOf("Ign_Charge_Time", "RPM", "TPS", "TPS_Percent", "Tps_Percen", "TPS%", "AFR", "WBO2", "Lambda", "AFR_Target", "TargetAFR", "SA", "Spark", "SA_Final", "Ign_Charge_Time", "Ign_Charge_Time", "Ign_Charge_Time", "Inj_PW", "Inj_Time", "Inj_Duty", "Inj_Angle", "T_Eng", "Temp_Eng", "ECT", "T_Air", "IAT", "MAP", "P_Atm", "V_Bat", "Batt", "Speed", "GPS_Speed", "GPSSpeed", "Phone_GPS_Speed", "Gear", "GearNum", "Gear_Num", "Knock", "ISC", "ISC_Step", "Idle_RPM", "Fuel_Trim", "Fuel_Adj", "Closed_Loop", "O2_Volt", "QS", "TCS", "Wheelie", "EGT", "Boost")
private val BAD_PREF = listOf("MGU", "BMS", "Malf", "NOS", "Mode", "Fuel5", "Fuel6", "Fuel7", "Fuel8", "Flag", "Err", "Raw", "Dbg", "Test")
private fun isCoreChannel(n: String): Boolean = BAD_PREF.none { n.contains(it, true) } && CORE_EXACT.any { n.equals(it, true) || n.startsWith(it + "_", true) }
private fun rankChannel(n: String): Int = CORE_EXACT.indexOfFirst { n.equals(it, true) || n.startsWith(it + "_", true) }.let { if (it < 0) 999 else it }

@Composable
private fun CompactActionBtn(label: String, color: Color = RxColors.brandInk, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick, enabled = enabled,
        shape = RoundedCornerShape(6.dp),
        color = if (enabled) color.copy(alpha = 0.10f) else RxColors.line.copy(alpha = 0.25f)
    ) {
        Text(
            label, fontSize = 11.sp, fontWeight = FontWeight.Medium,
            color = if (enabled) color else RxColors.muted.copy(alpha = 0.5f),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun ScopeScreen() {
    val repo = LocalRepo.current; val isVi = Strings.lang == Strings.Lang.VI
    val rec by repo.recording.collectAsState()
    val liveMarks by repo.liveMarks.collectAsState()
    val demoLogs by repo.demoLogs.collectAsState()
    var refresh by remember { mutableIntStateOf(0) }
    var list by remember { mutableStateOf<List<SessionDir>>(emptyList()) }
    var confirmDelete by remember { mutableStateOf<SessionDir?>(null) }
    var confirmShare by remember { mutableStateOf<SessionDir?>(null) }
    var confirmPack by remember { mutableStateOf<SessionDir?>(null) }

    var chans by remember { mutableStateOf(repo.scopeChannels.take(5).ifEmpty { listOf(26, 34, 55, 33, 18) }) }
    var staticLog by remember { mutableStateOf<Pair<String, Loga>?>(null) }
    var loadingLog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(refresh, rec) { list = withContext(Dispatchers.Default) { SessionDir.list(repo.sessionsRoot) } }
    val listState = rememberLazyListState()
    LaunchedEffect(list.firstOrNull()?.dir?.name) { if (rec != null) listState.scrollToItem(0) }

    fun openLogFile(title: String, path: IoPath) {
        if (loadingLog) return
        loadingLog = true
        scope.launch {
            val parsed = withContext(Dispatchers.Default) { runCatching { repo.readLoga(path) }.getOrNull() }
            loadingLog = false
            if (parsed == null) {
                Toasts.show(if (isVi) "Không đọc được file .loga này" else "Unable to read this .loga file")
            } else {
                fun findCh(exact: List<String>, sub: List<String>): Int? {
                    val i1 = (1 until parsed.names.size).firstOrNull { i -> exact.any { e -> parsed.names[i].equals(e, true) } }
                    val i2 = i1 ?: (1 until parsed.names.size).firstOrNull { i -> sub.any { s -> parsed.names[i].contains(s, true) } }
                    return i2?.let { parsed.varIds.getOrElse(it) { it } }
                }
                val pIds = listOfNotNull(findCh(listOf("RPM"), listOf("RPM")), findCh(listOf("TPS_Percent", "Tps_Percen", "TPS%"), listOf("TPS_Per", "TPS")), findCh(listOf("SA", "Spark", "SA_Final"), listOf("SA", "Spark")), findCh(listOf("T_Eng", "Temp_Eng"), listOf("T_Eng", "Temp")), findCh(listOf("GPS_Speed", "GPSSpeed"), listOf("GPS_Speed", "GPS", "Speed")))
                if (pIds.isNotEmpty()) { val rest = (1 until parsed.names.size).map { parsed.varIds.getOrElse(it) { it } }.filter { it !in pIds }; chans = (pIds + rest).take(5) }
                staticLog = title to parsed
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp)) {
        rec?.let {
            Surface(shape = RoundedCornerShape(10.dp), color = RxColors.card, border = BorderStroke(1.dp, RxColors.danger.copy(alpha = 0.5f)), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.rec_recording), color = RxColors.danger, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    CompactActionBtn(stringResource(R.string.rec_mark), RxColors.brandInk) { addMark(repo) }
                    CompactActionBtn(stringResource(R.string.rec_stop_recording), RxColors.danger) { repo.stopRecording(); refresh++ }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (isVi) "Danh sách Log (${list.size + demoLogs.size}) • Chạm để mở biểu đồ & AI"
                else "Log Files (${list.size + demoLogs.size}) • Tap to open Scope & AI",
                fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = RxColors.muted, modifier = Modifier.weight(1f)
            )
            if (loadingLog) CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp)
        }
        Spacer(Modifier.height(5.dp))

        if (list.isEmpty() && demoLogs.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(if (isVi) "Chưa có file log nào trong máy" else "No log files available", color = RxColors.muted, fontSize = 13.sp)
            }
        } else {
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 80.dp), verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f)) {
                items(list, key = { "rec_" + it.dir.name }) { s ->
                    val live = rec?.dir == s.dir
                    val logaPath = IoPath(s.dir, "decoded.loga")
                    val canOpen = !live && Fs.exists(logaPath) && Fs.size(logaPath) > 0
                    val sizeStr = "${rx.protocol.Fmt.fixed(s.sizeBytes / 1e6, 2)} MB"
                    val statusText = when {
                        live -> stringResource(R.string.rec_in_progress)
                        s.rounds != null -> sizeStr
                        canOpen -> if (isVi) "$sizeStr • Đã khôi phục tự động" else "$sizeStr • Auto-recovered"
                        else -> if (isVi) "$sizeStr • Chưa có dữ liệu" else "$sizeStr • Empty data"
                    }
                    val statusColor = when {
                        live -> RxColors.danger
                        s.rounds != null || canOpen -> RxColors.muted
                        else -> RxColors.warn
                    }
                    Surface(
                        shape = RoundedCornerShape(9.dp), color = RxColors.card,
                        border = BorderStroke(0.8.dp, RxColors.line.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth().clickable(enabled = canOpen) { openLogFile(s.dir.name, logaPath) }
                    ) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(s.dir.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = RxColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(statusText, color = statusColor, fontSize = 11.sp, maxLines = 1)
                            }
                            val marks = if (live) liveMarks else s.marks
                            if (marks.isNotEmpty()) {
                                Text(marks.joinToString(" · ") { "#${it.n} ${it.clock}" }, color = RxColors.muted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                CompactActionBtn(stringResource(R.string.rec_share_all)) { confirmShare = s }
                                CompactActionBtn(stringResource(R.string.rec_pack_xbl), enabled = !live) { confirmPack = s }
                                CompactActionBtn(stringResource(R.string.rec_share_loga), enabled = canOpen) {
                                    scope.launch {
                                        val out = IoPath(repo.shareDir, "${s.dir.name}.loga")
                                        runCatching { withContext(Dispatchers.Default) { ShareExport.copyLoga(logaPath, out, ShareExport.Mode.PUBLIC) }; repo.platform.share(out, "text/plain", "loga") }.onFailure { Toasts.show(it.message ?: "Share failed") }
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                CompactActionBtn(stringResource(R.string.delete), color = RxColors.danger, enabled = !live) { confirmDelete = s }
                            }
                        }
                    }
                }
                items(demoLogs, key = { "demo_" + it.name }) { f ->
                    Surface(
                        shape = RoundedCornerShape(9.dp), color = RxColors.card,
                        border = BorderStroke(0.8.dp, RxColors.line.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth().clickable { openLogFile(f.name, f) }
                    ) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(f.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = RxColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(if (isVi) "Đã nhập" else "Imported", fontSize = 11.sp, color = RxColors.muted)
                            CompactActionBtn(stringResource(R.string.delete), color = RxColors.danger) { repo.deleteDemoLog(f) }
                        }
                    }
                }
            }
        }
    }
    confirmShare?.let { s ->
        fun share(mode: ShareExport.Mode) {
            confirmShare = null
            scope.launch {
                val tag = if (mode == ShareExport.Mode.PUBLIC) "" else "_full"
                val staging = IoPath(repo.shareDir, "staging", s.dir.name + tag); val zip = IoPath(repo.shareDir, "${s.dir.name}$tag.zip")
                runCatching { withContext(Dispatchers.Default) { try { Fs.delete(staging); ShareExport.copySession(s.dir, staging, mode); ZipStore.zipDir(staging, zip) } finally { Fs.delete(staging) } }; repo.platform.share(zip, "application/zip", s.dir.name) }.onFailure { Toasts.show(it.message ?: "Share failed") }
            }
        }
        AlertDialog(onDismissRequest = { confirmShare = null }, containerColor = RxColors.card, title = { Text(stringResource(R.string.rec_share_title)) }, text = { Text(stringResource(R.string.rec_share_text)) }, confirmButton = { TextButton(onClick = { share(ShareExport.Mode.PUBLIC) }) { Text(stringResource(R.string.rec_share_public)) } }, dismissButton = { TextButton(onClick = { share(ShareExport.Mode.DIAGNOSTIC) }) { Text(stringResource(R.string.rec_share_full), color = RxColors.warn) } })
    }
    confirmPack?.let { s ->
        fun pack(mode: ShareExport.Mode) {
            confirmPack = null
            scope.launch {
                val tag = if (mode == ShareExport.Mode.PUBLIC) "" else "_full"; val out = IoPath(repo.shareDir, "${s.dir.name}$tag.xbl")
                runCatching { withContext(Dispatchers.Default) { XblPack.pack(s.dir, out, IoPath(repo.shareDir, "staging", s.dir.name + tag + "_xbl"), mode, "ReX ${repo.platform.appVersion}") }; repo.platform.share(out, XblPack.MIME, s.dir.name) }.onFailure { Toasts.show(it.message ?: "Pack failed") }
            }
        }
        AlertDialog(onDismissRequest = { confirmPack = null }, containerColor = RxColors.card, title = { Text(stringResource(R.string.rec_pack_title)) }, text = { Text(stringResource(R.string.rec_pack_text)) }, confirmButton = { TextButton(onClick = { pack(ShareExport.Mode.PUBLIC) }) { Text(stringResource(R.string.rec_share_public)) } }, dismissButton = { TextButton(onClick = { pack(ShareExport.Mode.DIAGNOSTIC) }) { Text(stringResource(R.string.rec_share_full), color = RxColors.warn) } })
    }
    confirmDelete?.let { s ->
        AlertDialog(onDismissRequest = { confirmDelete = null }, containerColor = RxColors.card, title = { Text(stringResource(R.string.rec_delete_title, s.dir.name)) }, text = { Text(stringResource(R.string.rec_delete_text)) }, confirmButton = { TextButton(onClick = { Fs.delete(s.dir); confirmDelete = null; refresh++ }) { Text(stringResource(R.string.delete), color = RxColors.danger) } }, dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.cancel)) } })
    }

    staticLog?.let { (logTitle, loga) ->
        FullScreenLogWaveDialog(
            title = logTitle, loga = loga, chans = chans, onChansChange = { chans = it; repo.scopeChannels = it },
            isVi = isVi, onClose = { staticLog = null }
        )
    }
}

@Composable
private fun FullScreenLogWaveDialog(title: String, loga: Loga, chans: List<Int>, onChansChange: (List<Int>) -> Unit, isVi: Boolean, onClose: () -> Unit) {
    val repo = LocalRepo.current; val scope = rememberCoroutineScope()
    var zoom by remember { mutableStateOf(1f) }; var pan by remember { mutableStateOf(0f) }; var scrubRatio by remember { mutableStateOf<Float?>(0.5f) }
    var pickSlot by remember { mutableStateOf<Int?>(null) }
    var bikeSpec by remember { mutableStateOf(if (isVi) "Pô xăng lửa / Touring" else "Bolt-on / Touring") }
    var customSpec by remember { mutableStateOf(repo.platform.kv.getString("ai_bike_spec", "") ?: "") }
    var showAi by remember { mutableStateOf(false) }; var aiLoading by remember { mutableStateOf(false) }; var aiText by remember { mutableStateOf("") }
    val apiKey = remember { repo.platform.kv.getString("gemini_api_key", "") ?: "" }
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }

    fun runAi() {
        aiLoading = true
        val sp = customSpec.split("|")
        fun durStr(a: String?, b: String?): String {
            val va = a?.trim()?.replace(',', '.')?.toDoubleOrNull(); val vb = b?.trim()?.replace(',', '.')?.toDoubleOrNull()
            return if (va != null && vb != null) "${Recorder.fmt(va + vb + 180.0, 1)} deg" else ""
        }
        val camType = if (sp.getOrNull(6) == "1") "Cam Do (Racing Cam)" else "Cam Zin (Stock Cam)"
        val camEx = listOfNotNull(sp.getOrNull(7)?.takeIf { it.isNotBlank() }?.let { "EVO=$it" }, sp.getOrNull(8)?.takeIf { it.isNotBlank() }?.let { "EVC=$it" }, sp.getOrNull(9)?.takeIf { it.isNotBlank() }?.let { "LiftEx=$it" }, durStr(sp.getOrNull(7), sp.getOrNull(8)).takeIf { it.isNotEmpty() }?.let { "DurEx=$it" }).joinToString(", ")
        val camLow = listOfNotNull(sp.getOrNull(10)?.takeIf { it.isNotBlank() }?.let { "IVO_Low=$it" }, sp.getOrNull(11)?.takeIf { it.isNotBlank() }?.let { "IVC_Low=$it" }, sp.getOrNull(12)?.takeIf { it.isNotBlank() }?.let { "LiftLow=$it" }, durStr(sp.getOrNull(10), sp.getOrNull(11)).takeIf { it.isNotEmpty() }?.let { "DurLow=$it" }).joinToString(", ")
        val camVva = listOfNotNull(sp.getOrNull(13)?.takeIf { it.isNotBlank() }?.let { "IVO_Vva=$it" }, sp.getOrNull(14)?.takeIf { it.isNotBlank() }?.let { "IVC_Vva=$it" }, sp.getOrNull(15)?.takeIf { it.isNotBlank() }?.let { "LiftVva=$it" }, durStr(sp.getOrNull(13), sp.getOrNull(14)).takeIf { it.isNotEmpty() }?.let { "DurVva=$it" }).joinToString(", ")
        val specDetails = listOfNotNull(
            sp.getOrNull(0)?.takeIf { it.isNotBlank() }?.let { "Xe: $it" },
            sp.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { "Trai: $it" },
            sp.getOrNull(2)?.takeIf { it.isNotBlank() }?.let { "TSN: $it" },
            sp.getOrNull(3)?.takeIf { it.isNotBlank() }?.let { "Hong xang: $it" },
            sp.getOrNull(4)?.takeIf { it.isNotBlank() }?.let { "Kim phun: $it" },
            sp.getOrNull(5)?.takeIf { it.isNotBlank() }?.let { "Po: $it" },
            "Loai cam: $camType",
            camEx.takeIf { it.isNotEmpty() }?.let { "Cam Xa [$it]" },
            camLow.takeIf { it.isNotEmpty() }?.let { "Cam Nap Low [$it]" },
            camVva.takeIf { it.isNotEmpty() }?.let { "Cam Nap VVA [$it]" }
        ).joinToString(" | ")
        val specText = "$bikeSpec ($specDetails)"
        val sum = summarizeLogForAi(title, loga, specText, repo.tuning.previewTune())

        val prompt = "B\u1ea1n l\u00e0 k\u1ef9 s\u01b0 Dyno chuy\u00ean ECU aRacer. B\u1eaeT BU\u1ed8C TR\u1ea2 L\u1edcI HO\u00c0N TO\u00c0N B\u1eb0NG TI\u1ebeNG VI\u1ec6T C\u00d3 D\u1ea4U CHU\u1ea8N X\u00c1C (tuy\u1ec7t \u0111\u1ed1i kh\u00f4ng vi\u1ebft ti\u1ebfng Vi\u1ec7t kh\u00f4ng d\u1ea5u). B\u1eaft bu\u1ed9c nh\u1eafc r\u00f5 v\u00e0 ph\u00e2n t\u00edch d\u1ef1a tr\u00ean \u0111\u00fang c\u1ea5u h\u00ecnh xe (d\u00f2ng xe, tr\u00e1i, TSN, h\u1ecdng, kim, p\u00f4) v\u00e0 th\u00f4ng s\u1ed1 g\u00f3c m\u1edf/\u0111\u00f3ng/lift/Duration c\u1ee7a tr\u1ee5c cam m\u00e0 ng\u01b0\u1eddi d\u00f9ng \u0111\u00e3 nh\u1eadp. B\u1eaft bu\u1ed9c nh\u1eafc r\u00f5 v\u00e0 ph\u00e2n t\u00edch d\u1ef1a tr\u00ean \u0111\u00fang c\u1ea5u h\u00ecnh xe (d\u00f2ng xe, tr\u00e1i, t\u1ef7 s\u1ed1 n\u00e9n t\u0129nh, h\u1ecdng, kim, p\u00f4) v\u00e0 th\u00f4ng s\u1ed1 g\u00f3c m\u1edf/\u0111\u00f3ng/lift/Duration c\u1ee7a tr\u1ee5c cam m\u00e0 ng\u01b0\u1eddi d\u00f9ng \u0111\u00e3 nh\u1eadp. Ph\u00e2n t\u00edch chi ti\u1ebft \u0111\u1ea7y \u0111\u1ee7 5 m\u1ee5c \u0111\u00e1nh s\u1ed1 t\u1eeb 1. \u0111\u1ebfn 5. t\u01b0\u01a1ng \u1ee9ng v\u1edbi 5 b\u1ea3ng hi\u1ec7u ch\u1ec9nh (m\u1ed7i m\u1ee5c xu\u1ed1ng d\u00f2ng ri\u00eang, kh\u00f4ng d\u00f9ng d\u1ea5u #): 1. B\u1ea3ng x\u0103ng ch\u00ednh TPS (so s\u00e1nh AFR th\u1ef1c t\u1ebf v\u1edbi AFR m\u1ee5c ti\u00eau ng\u01b0\u1eddi d\u00f9ng \u0111\u00e3 \u0111\u1eb7t), 2. B\u1ea3ng l\u1eeda (Spark Angle), 3. G\u00f3c phun nhi\u00ean li\u1ec7u, 4. B\u00f9 x\u0103ng khi t\u0103ng t\u1ed1c, 5. B\u00f9 x\u0103ng theo nhi\u1ec7t \u0111\u1ed9. D\u00f2ng cu\u1ed1i c\u00f9ng b\u1eaft bu\u1ed9c ghi \u0111\u00fang \u0111\u1ecbnh d\u1ea1ng: [AI_DATA] FUEL=+4.0; SPARK=+1.5; INJ=+10.0; ACC=+4.0; COLD=+3.0\nD\u1eef li\u1ec7u:\n$sum"



        scope.launch { aiText = queryOnlineAi(apiKey, prompt); aiLoading = false }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = RxColors.bg) {
            if (showAi) {
                AiDiagnosisFullScreen(title, loga, isVi, aiLoading, aiText, bikeSpec, { bikeSpec = it }, customSpec, { customSpec = it; repo.platform.kv.putString("ai_bike_spec", it) }, { runAi() }, { showAi = false })
            } else {
                Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalButton(onClick = onClose, shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.height(34.dp)) {
                            Text(if (isVi) "← Danh sách" else "← Log List", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RxColors.brandInk)
                        }
                        Text(title, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = RxColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Button(onClick = { showAi = true }, shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), modifier = Modifier.height(34.dp)) {
                            Text(if (isVi) "AI Phân tích" else "AI Analyze", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        FilledTonalButton(onClick = { val r = (scrubRatio ?: 0.5f).coerceIn(0f, 1f); val anc = (pan + r * (1f / zoom)).coerceIn(0f, 1f); val nz = (zoom / 1.5f).coerceAtLeast(1f); val np = (anc - r * (1f / nz)).coerceIn(0f, (1f - 1f / nz).coerceAtLeast(0f)); zoom = nz; pan = np; scrubRatio = ((anc - np) * nz).coerceIn(0f, 1f) }, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.height(30.dp)) { Text("−", fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                        Text("${Recorder.fmt(zoom.toDouble(), 1)}x", fontSize = 11.sp, color = RxColors.muted)
                        FilledTonalButton(onClick = { val r = (scrubRatio ?: 0.5f).coerceIn(0f, 1f); val anc = (pan + r * (1f / zoom)).coerceIn(0f, 1f); val nz = (zoom * 1.5f).coerceAtMost(16f); val np = (anc - r * (1f / nz)).coerceIn(0f, (1f - 1f / nz).coerceAtLeast(0f)); zoom = nz; pan = np; scrubRatio = ((anc - np) * nz).coerceIn(0f, 1f) }, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.height(30.dp)) { Text("+", fontSize = 14.sp, fontWeight = FontWeight.Bold) }
                    }
                    Spacer(Modifier.height(4.dp))
                    StaticLogScopeBoard(loga, chans, zoom, pan, { pan = it }, scrubRatio, { scrubRatio = it }, { pickSlot = it }, dash, isVi, Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }

    pickSlot?.let { slot ->
        var q by remember { mutableStateOf("") }; var tabAll by remember { mutableStateOf(false) }
        val regVals = repo.registry.collectAsState().value?.values
        val fullList = remember(loga, regVals) {
            val map = LinkedHashMap<Int, String>()
            for (k in 1 until loga.names.size) {
                val vid = loga.varIds.getOrElse(k) { k }
                map[vid] = loga.names[k]
            }
            regVals?.values?.filter { !it.isBitContainer }?.sortedBy { it.name.lowercase() }?.forEach { d ->
                if (!map.containsKey(d.absid) && map.values.none { it.equals(d.name, true) }) map[d.absid] = d.name
            }
            map.entries.map { it.key to it.value }
        }
        val filtered = remember(fullList, q, tabAll) {
            val m = fullList.filter { (_, nm) -> nm.contains(q, true) }
            if (tabAll || q.isNotBlank()) m.sortedBy { it.second.lowercase() }
            else m.filter { isCoreChannel(it.second) }.sortedBy { rankChannel(it.second) }.take(38).ifEmpty { m.take(38) }
        }
        AlertDialog(onDismissRequest = { pickSlot = null }, containerColor = RxColors.card, title = { Text(stringResource(R.string.scope_pick_title)) }, text = {
            Column {
                OutlinedTextField(q, { q = it }, label = { Text(stringResource(R.string.search)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !tabAll, onClick = { tabAll = false }, label = { Text("Basic", fontSize = 12.sp) })
                    FilterChip(selected = tabAll, onClick = { tabAll = true }, label = { Text("All (${fullList.size})", fontSize = 12.sp) })
                }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(filtered.chunked(2)) { pair ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            pair.forEach { (vid, cName) ->
                                OutlinedButton(
                                    onClick = { val next = chans.toMutableList(); if (slot in next.indices) next[slot] = vid; onChansChange(next); pickSlot = null },
                                    modifier = Modifier.weight(1f).height(40.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) { Text(cName, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f)) }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { pickSlot = null }) { Text(stringResource(R.string.ok)) } })
    }
}

@Composable
private fun StaticLogScopeBoard(loga: Loga, chans: List<Int>, zoom: Float, pan: Float, onPanChange: (Float) -> Unit, scrubRatio: Float?, onScrubChange: (Float?) -> Unit, onPickSlot: (Int) -> Unit, dash: PathEffect, isVi: Boolean, modifier: Modifier = Modifier) {
    val repo = LocalRepo.current
    val regVals = repo.registry.collectAsState().value?.values
    val slotItems = remember(loga, chans, regVals) {
        val availCols = (1 until loga.names.size).toList()
        (0 until 5).map { slot ->
            val wantedId = chans.getOrNull(slot)
            if (wantedId != null) {
                val colIdx = loga.varIds.indexOf(wantedId).takeIf { it >= 1 }
                val chName = if (colIdx != null) loga.names[colIdx] else (regVals?.get(wantedId)?.name ?: "#$wantedId")
                Triple(slot, colIdx, chName)
            } else {
                val fallbackCol = availCols.getOrNull(slot)
                Triple(slot, fallbackCol, fallbackCol?.let { loga.names[it] } ?: "—")
            }
        }
    }
    val total = loga.rows.size
    if (total < 2 || loga.names.size <= 1) { Box(modifier, contentAlignment = Alignment.Center) { Text(if (isVi) "File log trống" else "Empty log file", color = RxColors.muted) }; return }
    val viewSpan = (1f / zoom).coerceIn(0.02f, 1f); val sIdx = (pan * (total - 1)).toInt().coerceIn(0, (total - 2).coerceAtLeast(0)); val eIdx = ((pan + viewSpan) * (total - 1)).toInt().coerceIn(sIdx + 1, total - 1)
    val subCount = eIdx - sIdx + 1; val curOffset = ((scrubRatio ?: 0.5f) * (subCount - 1)).toInt().coerceIn(0, subCount - 1); val tSec = (loga.rows[sIdx + curOffset].getOrElse(0) { 0.0 }) / 1000.0
    Column(modifier) {
        Text(if (isVi) "Con trỏ: ${Recorder.fmt(tSec, 2)}s (kéo trên biểu đồ để soi giá trị)" else "Cursor: ${Recorder.fmt(tSec, 2)}s (drag on chart to inspect)", fontSize = 10.5.sp, color = RxColors.muted)
        Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            slotItems.forEach { (slotIdx, colIdx, chName) ->
                val traceColor = RxColors.traces[slotIdx % RxColors.traces.size]
                Column(Modifier.fillMaxWidth().weight(1f).background(RxColors.card, RoundedCornerShape(8.dp)).border(1.dp, RxColors.line.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                    if (colIdx == null) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onPickSlot(slotIdx) }) {
                            Box(Modifier.size(8.dp).background(traceColor, CircleShape)); Spacer(Modifier.width(5.dp))
                            Text(chName, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = RxColors.text, maxLines = 1, modifier = Modifier.weight(1f))
                            Text(if (isVi) "(Chưa có trong log)" else "(No data in log)", fontSize = 10.5.sp, color = RxColors.warn)
                        }
                        Box(Modifier.fillMaxWidth().weight(1f).clickable { onPickSlot(slotIdx) }, contentAlignment = Alignment.Center) {
                            Text(if (isVi) "Bấm để đổi kênh khác" else "Tap to choose another channel", fontSize = 10.sp, color = RxColors.muted)
                        }
                    } else {
                        val stats = remember(loga, sIdx, eIdx, colIdx) { var lo = Double.POSITIVE_INFINITY; var hi = Double.NEGATIVE_INFINITY; val vals = DoubleArray(subCount); for (i in 0 until subCount) { val v = loga.rows[sIdx + i].getOrElse(colIdx) { 0.0 }; vals[i] = v; if (v < lo) lo = v; if (v > hi) hi = v }; if (!lo.isFinite()) lo = 0.0; if (!hi.isFinite()) hi = 1.0; Triple(vals, lo, hi) }
                        val ys = stats.first; val lo = stats.second; val hi = stats.third; val span = (hi - lo).takeIf { it > 1e-9 } ?: 1.0; val curVal = ys[curOffset]; val path = remember { Path() }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { onPickSlot(slotIdx) }) {
                            Box(Modifier.size(8.dp).background(traceColor, CircleShape)); Spacer(Modifier.width(5.dp))
                            Text(chName, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = RxColors.text, maxLines = 1, modifier = Modifier.weight(1f))
                            Text("[${Recorder.fmt(lo, 1)}~${Recorder.fmt(hi, 1)}]", fontSize = 10.sp, color = RxColors.muted); Spacer(Modifier.width(6.dp))
                            Text(Recorder.fmt(curVal, 2), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = traceColor)
                        }
                        Canvas(Modifier.fillMaxWidth().weight(1f).pointerInput(subCount) { detectTapGestures { o -> onScrubChange((o.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)) } }.pointerInput(subCount) { detectDragGestures { c, _ -> onScrubChange((c.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)) } }) {
                            val w = size.width; val h = size.height; val plotH = h * 0.84f; val padY = h * 0.08f; val denom = (subCount - 1).coerceAtLeast(1).toFloat()
                            drawLine(RxColors.line.copy(alpha = 0.45f), Offset(0f, h * 0.5f), Offset(w, h * 0.5f), 1f, pathEffect = dash)
                            path.rewind(); val step = (subCount / 360).coerceAtLeast(1); var first = true; var i = 0
                            while (i < subCount) { val x = (i.toFloat() / denom) * w; val y = h - ((ys[i] - lo) / span).toFloat() * plotH - padY; if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y); i += step }
                            if (step > 1 && subCount > 1) path.lineTo(w, h - ((ys[subCount - 1] - lo) / span).toFloat() * plotH - padY)
                            drawPath(path, traceColor, style = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                            val cx = (curOffset.toFloat() / denom) * w; val cy = h - ((curVal - lo) / span).toFloat() * plotH - padY
                            drawLine(RxColors.brandInk.copy(alpha = 0.85f), Offset(cx, 0f), Offset(cx, h), strokeWidth = 1.4.dp.toPx())
                            drawCircle(Color.White, radius = 4.2.dp.toPx(), center = Offset(cx, cy)); drawCircle(traceColor, radius = 2.8.dp.toPx(), center = Offset(cx, cy))
                        }
                    }
                }
            }
        }
        if (zoom > 1.01f) Slider(value = pan, onValueChange = { onPanChange(it.coerceIn(0f, (1f - 1f / zoom).coerceAtLeast(0f))) }, valueRange = 0f..(1f - 1f / zoom).coerceAtLeast(0.001f), modifier = Modifier.fillMaxWidth().height(26.dp))
    }
}
