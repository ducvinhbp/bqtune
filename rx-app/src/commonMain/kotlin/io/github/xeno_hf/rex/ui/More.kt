package io.github.xeno_hf.rex.ui
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.ui.graphics.Color

import io.github.xeno_hf.rex.res.R
import io.github.xeno_hf.rex.Repo
import rx.protocol.hex

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import rx.protocol.RxRaw
import rx.protocol.toHex

private enum class Sub(val label: Int) { Malf(R.string.more_malf), Diag(R.string.more_diag), Settings(R.string.more_settings) }

@Composable
fun MoreScreen() { val repo = LocalRepo.current; var aiKey by remember { mutableStateOf(repo.platform.kv.getString("gemini_api_key", "") ?: "") }; Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) { Spacer(Modifier.height(6.dp)); Text("AI Log API Key", fontWeight = FontWeight.SemiBold, fontSize = 14.sp); OutlinedTextField(value = aiKey, onValueChange = { aiKey = it; repo.platform.kv.putString("gemini_api_key", it) }, placeholder = { Text("Paste API Key...") }, singleLine = true, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp)); Box(Modifier.weight(1f)) { SettingsPane() } } }
@Composable
internal fun MalfPane() {
    val repo = LocalRepo.current
    val live by repo.live.collectAsState()
    val seen by repo.malfSeen.collectAsState()
    val l = live
    val active = l?.layout?.activeMalfunctions(l.raw).orEmpty()
    val flags = l?.layout?.activeMalfFlags(l.raw).orEmpty()
    Column(Modifier.verticalScroll(rememberScrollState())) {
        SectionTitle(stringResource(R.string.malf_now))
        if (l == null) Text(stringResource(R.string.not_connected), color = RxColors.muted)
        else if (active.isEmpty()) Text(stringResource(R.string.malf_none), color = RxColors.accent)
        else active.forEach { d -> MalfRow(d.name, RxColors.danger) }
        Spacer(Modifier.height(12.dp))
        SectionTitle(stringResource(R.string.malf_seen, seen.size))
        if (seen.isEmpty()) Text(if (Strings.lang == Strings.Lang.VI) "Chưa ghi nhận mã lỗi nào trong phiên" else "No faults recorded in session", color = RxColors.muted, fontSize = 13.sp)
        seen.entries.sortedBy { it.value }.forEach { (n, t) -> MalfRow(stringResource(R.string.malf_first, n, rx.session.WallClock.format(t, "HH:mm:ss")), RxColors.warn) }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.malf_hint), color = RxColors.muted, fontSize = 12.sp)
        // åå­—è£¡æœ‰ Malf ä½†ä¸æ˜¯æ•…éšœç¢¼çš„ä½å…ƒï¼ˆMalf_Onã€MILReqã€â€¦KeyOn_oldã€æ²’åå­—çš„ bitNï¼‰ï¼šç…§å¯¦åˆ—å‡ºï¼Œä¸ç•¶æ•…éšœ
        if (flags.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            SectionTitle(stringResource(R.string.malf_flags, flags.size))
            flags.forEach { d -> Text(d.name, color = RxColors.muted, modifier = Modifier.padding(vertical = 2.dp)) }
            Text(stringResource(R.string.malf_flags_hint), color = RxColors.muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun MalfRow(text: String, color: androidx.compose.ui.graphics.Color) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Badge("\u25CF", color); Spacer(Modifier.padding(4.dp)); Text(text)
    }
}

@Composable
internal fun DiagPane() {
    val repo = LocalRepo.current
    val tick by repo.tick.collectAsState()
    val state by repo.state.collectAsState()
    val events by repo.events.collectAsState()
    val s = repo.session
    val frames = remember(tick) { repo.recentFrames() }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        SectionTitle(stringResource(R.string.diag_connection))
        Mono("State  $state")
        if (s != null) {
            val st = s.stats
            val plat by s.platform.collectAsState()
            Mono("ECU  ${plat?.label ?: "unknown"} (node 0x${s.node.hex(2)})")
            Mono("Frames  RX ${st.rxFrames} / TX ${st.txFrames}")
            Mono("Parser  ${st.parser}")
            Mono("Rounds  ok ${st.rounds} / partial ${st.incompleteRounds} | ${rx.protocol.Fmt.fixed(st.roundHz, 2)} Hz")
            Mono("Table  ${s.table.entries.size} ch ${s.table.payloadLength} B ${s.table.fragmentsPerRound} frag/round")
            Mono("Rearm ${st.rearms} | Reconnect ${st.reconnects} | No ACK ${st.ackMisses}")
            Mono("Login  ${st.lastLogin ?: "-"}")
            Mono("Write gate refused  ${s.gate.refusals}", if (s.gate.refusals > 0) RxColors.danger else RxColors.text)
        }
        if (s != null) OdReadPanel(s)
        val uplink by repo.uplink.collectAsState()
        uplink?.let { u ->
            SectionTitle(stringResource(R.string.set_sync))
            Mono("${stringResource(if (u.connected) R.string.diag_sync_on else R.string.diag_sync_off)}  ${repo.uplinkAddr}", if (u.connected) RxColors.accent else RxColors.warn)
            Mono("Sent ${u.sent} | Dropped ${u.dropped} | Reconnect ${u.reconnects}", if (u.dropped > 0) RxColors.warn else RxColors.text)
            u.lastError?.let { Mono("Error  $it", RxColors.muted, 11) }
        }
        SectionTitle(stringResource(R.string.diag_frames))
        frames.takeLast(30).reversed().forEach { (_, dir, f) ->
            Mono("${if (dir == RxRaw.DIR_TX) "\u2192" else "\u2190"} ${f.canId.hex(3)}  ${f.data.toHex()}", if (dir == RxRaw.DIR_TX) RxColors.warn else RxColors.muted, 11)
        }
        SectionTitle(stringResource(R.string.diag_events))
        events.takeLast(80).reversed().forEach { Mono(it, RxColors.muted, 11) }
        Spacer(Modifier.height(16.dp))
    }
}

/** ECU ç‰©ä»¶å­—å…¸è®€å–ï¼ˆSDO uploadï¼Œå”¯è®€ï¼›åªåœ¨æŒ‰ä¸‹æ™‚é€ï¼‰ã€‚ */
@Composable
private fun OdReadPanel(s: rx.session.Session) {
    val scope = rememberCoroutineScope()
    var idx by rememberSaveable { mutableStateOf("1008") }
    var sub by rememberSaveable { mutableStateOf("0") }
    var block by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    val results = remember { mutableStateListOf<Pair<String, androidx.compose.ui.graphics.Color>>() }
    fun read(i: Int, sb: Int, blk: Boolean = block) {
        if (busy) return
        busy = true
        scope.launch {
            val r = s.readObject(i, sb, blk)
            val head = "0x${i.hex(4)}/$sb"
            results.add(0, r.fold(
                { (d, note) ->
                    val ascii = CharArray(d.size) { k -> d[k].toInt().let { c -> if (c in 32..126) c.toChar() else '.' } }.concatToString()
                    "$head  ${d.size}B $note\n${d.take(64).toByteArray().toHex()}${if (d.size > 64) "..." else ""}\n> ${ascii.take(64)}" to RxColors.accent
                },
                { e -> "$head  ${e.message}" to RxColors.warn },
            ))
            busy = false
        }
    }
    SectionTitle(stringResource(R.string.diag_od_read))
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(idx, { idx = it.trim() }, label = { Text("index (hex)") }, singleLine = true, modifier = Modifier.weight(1f))
        Spacer(Modifier.padding(3.dp))
        OutlinedTextField(sub, { sub = it.trim() }, label = { Text("sub") }, singleLine = true, modifier = Modifier.weight(0.5f))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilterChip(selected = block, onClick = { block = !block }, label = { Text(stringResource(if (block) R.string.diag_block else R.string.diag_normal)) })
        Spacer(Modifier.padding(4.dp))
        OutlinedButton(enabled = !busy, onClick = {
            val i = idx.removePrefix("0x").toIntOrNull(16); val sb = sub.toIntOrNull()
            if (i != null && sb != null && i in 0..0xFFFF && sb in 0..255) read(i, sb)
        }) { Text(stringResource(if (busy) R.string.diag_reading else R.string.diag_read)) }
    }
    androidx.compose.foundation.layout.FlowRow {
        listOf(stringResource(R.string.diag_dev_name) to 0x1008, stringResource(R.string.diag_hw) to 0x1009, stringResource(R.string.diag_sw) to 0x100A).forEach { (n, i) ->
            OutlinedButton(enabled = !busy, onClick = { read(i, 0) }, modifier = Modifier.padding(end = 4.dp)) { Text(n, fontSize = 12.sp) }
        }
    }
    results.take(12).forEach { (t, c) -> Mono(t, c, 11) }
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(text, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SettingsPane() {
    val repo = LocalRepo.current
    val reg by repo.registry.collectAsState()
    var keep by remember { mutableStateOf(repo.keepScreenOn) }
    val theme by repo.theme.collectAsState()
    Column(Modifier.verticalScroll(rememberScrollState())) {
        SectionTitle("Language"); androidx.compose.foundation.layout.FlowRow { FilterChip(selected = Strings.lang == Strings.Lang.EN, onClick = { Strings.setVi(false) }, label = { Text("English") }, modifier = Modifier.padding(end = 6.dp)); FilterChip(selected = Strings.lang == Strings.Lang.VI, onClick = { Strings.setVi(true) }, label = { Text("Ti\u1EBFng Vi\u1EC7t") }) }; SectionTitle(stringResource(R.string.set_look))
        androidx.compose.foundation.layout.FlowRow {
            ThemeChoice.entries.forEach { t ->
                FilterChip(selected = theme == t, onClick = { repo.setTheme(t) }, label = { Text(stringResource(t.label)) }, modifier = Modifier.padding(end = 6.dp))
            }
        }
        Text(stringResource(R.string.set_look_hint), color = RxColors.muted, fontSize = 12.sp)
        SectionTitle(stringResource(R.string.set_dash))
        val rpmMax by repo.rpmMax.collectAsState()
        val showGear by repo.showGear.collectAsState()
        Text(stringResource(R.string.set_rpm_max))
        androidx.compose.foundation.layout.FlowRow {
            io.github.xeno_hf.rex.Repo.RPM_MAXES.forEach { k ->
                FilterChip(selected = rpmMax == k, onClick = { repo.setRpmMax(k) }, label = { Text("${k}K") }, modifier = Modifier.padding(end = 6.dp))
            }
        }
        SwitchRow(stringResource(R.string.set_show_gear), showGear) { repo.setShowGear(it) }
        SwitchRow(stringResource(R.string.set_keep_screen), keep) { keep = it; repo.keepScreenOn = it }
        SectionTitle(stringResource(R.string.set_gps))
        val gpsOn by repo.gpsEnabled.collectAsState()
        val gpsSpeed by repo.speedFromGps.collectAsState()
        val askLoc = rememberLocationPermission { repo.setGpsEnabled(repo.gps.hasPermission()) }
        SwitchRow(stringResource(R.string.set_gps_enable), gpsOn) { on ->
            if (on && !repo.gps.hasPermission()) askLoc() else repo.setGpsEnabled(on)
        }
        Text(stringResource(R.string.set_gps_hint), color = RxColors.muted, fontSize = 12.sp)
        if (gpsOn) SwitchRow(stringResource(R.string.set_gps_speed), gpsSpeed) { repo.setSpeedFromGps(it) }
        SectionTitle(stringResource(R.string.set_background))
        val autoRec by repo.autoRecord.collectAsState()
        SwitchRow(stringResource(R.string.set_auto_record), autoRec) { repo.setAutoRecord(it) }
        var afterClose by remember { mutableStateOf(repo.runAfterClose) }
        var idle by remember { mutableStateOf(repo.idleStopMinutes) }
        if (repo.platform.supportsRunAfterClose) {
            SwitchRow(stringResource(R.string.set_run_after_close), afterClose) { afterClose = it; repo.runAfterClose = it }
            Text(stringResource(R.string.set_run_after_close_hint), color = RxColors.muted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.set_idle_stop))
        androidx.compose.foundation.layout.FlowRow {
            listOf(5, 10, 30, 0).map { it to if (it == 0) stringResource(R.string.set_never) else stringResource(R.string.set_minutes, it) }.forEach { (m, l) ->
                FilterChip(selected = idle == m, onClick = { idle = m; repo.idleStopMinutes = m }, label = { Text(l) }, modifier = Modifier.padding(end = 6.dp))
            }
        }
        /* SyncSettings hidden */
        SectionTitle(if (Strings.lang == Strings.Lang.VI) "Dữ liệu định nghĩa & Gói Map (TunePack)" else "Definitions & TunePack")
        val scope = rememberCoroutineScope()
        val isVi = (Strings.lang == Strings.Lang.VI); var apkInfo by remember { mutableStateOf(AcrUiBridge.onGetApkStatus?.invoke() ?: repo.apkStatusText()) }
        var savedMaps by remember { mutableStateOf(AcrUiBridge.onGetSavedMaps?.invoke() ?: repo.tuning.packs().map { it to it }) }
        var autoDl by remember { mutableStateOf(AcrUiBridge.autoDownloadOnline) }
        var apkMsg by remember { mutableStateOf<String?>(null) }; var mapMsg by remember { mutableStateOf<String?>(null) }
        var onlineList by remember { mutableStateOf<List<OnlineMapEntry>>(emptyList()) }
        var loadingOnline by remember { mutableStateOf(false) }

        val pickApk = rememberFilePicker { _, bytes ->
            scope.launch {
                apkMsg = (if (isVi) "Đang giải nén dữ liệu từ tệp..." else "Extracting data from package...")
                val res = AcrUiBridge.onImportAcrApk?.invoke(bytes) ?: run {
                    val ok = runCatching { repo.importControlFile(bytes) }.isSuccess
                    if (ok) (if (isVi) "Đã nạp bộ định nghĩa xe thành công!" else "Vehicle definitions loaded successfully!")
                    else (if (isVi) "Không đọc được bộ định nghĩa trong tệp này" else "No vehicle definitions found in this file")
                }
                apkInfo = AcrUiBridge.onGetApkStatus?.invoke() ?: res
                apkMsg = if (res != apkInfo) res else null
            }
        }
        val pickMap = rememberFilePicker { _, bytes ->
            scope.launch {
                val res = AcrUiBridge.onImportManualMap?.invoke(bytes) ?: run {
                    val ok = runCatching { repo.importControlFile(bytes) }.isSuccess
                    if (ok) (if (isVi) "Đã nạp tệp Cấu hình AMX/ASX thành công!" else "AMX/ASX configuration map loaded successfully!")
                    else (if (isVi) "Không nạp được tệp Cấu hình này" else "Failed to load configuration map")
                }
                mapMsg = res
                savedMaps = AcrUiBridge.onGetSavedMaps?.invoke() ?: repo.tuning.packs().map { it to it }
            }
        }

        // Khung 1: Thông tin phiên bản APK aRacer đã nạp
        Column(Modifier.fillMaxWidth().background(RxColors.card, RoundedCornerShape(10.dp)).padding(10.dp)) {
            Text((if (isVi) "1. Bộ định nghĩa & Khóa giải mã (aRacer APK)" else "1. Definitions & Decryption Keys (aRacer APK)"), fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text((if (isVi) "Khuyến nghị: Sử dụng phiên bản 3.7.2 để tương thích ổn định và an toàn nhất." else "Recommended: Use version 3.7.2 for best compatibility and safety."), color = Color(0xFFD97706), fontSize = 11.5.sp, modifier = Modifier.padding(top = 2.dp))
            Text(if (Strings.lang == Strings.Lang.VI) apkInfo else apkInfo.replace("Đã nạp sẵn APK aRacer", "Built-in aRacer APK loaded").replace("Chưa nạp file APK aRacer", "No aRacer APK loaded"), color = RxColors.accent, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickApk() }) { Text((if (isVi) "Nhập APK / XAPK" else "Import APK / XAPK")) }
                if (!apkInfo.startsWith("Chưa")) {
                    OutlinedButton(onClick = {
                        apkInfo = AcrUiBridge.onClearAcrApk?.invoke() ?: (if (isVi) "Chưa nạp file APK aRacer" else "No aRacer APK loaded")
                        apkMsg = (if (isVi) "Đã xóa sạch toàn bộ bộ định nghĩa cũ." else "Cleared all old definitions.")
                    }) { Text((if (isVi) "Xóa bộ định nghĩa" else "Clear Definitions"), color = RxColors.danger) }
                }
            }
            apkMsg?.let { Text(it, color = if (it.startsWith("Đã xóa")) RxColors.muted else RxColors.danger, fontSize = 11.5.sp, modifier = Modifier.padding(top = 4.dp)) }
        }
        Spacer(Modifier.height(10.dp))

        // Khung 2: Quản lý Map thủ công, Tải Online & Phiên bản đã có trong máy
        Column(Modifier.fillMaxWidth().background(RxColors.card, RoundedCornerShape(10.dp)).padding(10.dp)) {
            Text((if (isVi) "2. Gói Map hiệu chỉnh (Lưu vĩnh viễn trong máy)" else "2. Calibration Map Packs (Saved locally)"), fontWeight = FontWeight.Bold, fontSize = 13.sp)
            SwitchRow((if (isVi) "Tự động tải cấu hình từ aRacer Online" else "Auto-download configs from aRacer Online"), autoDl) {
                autoDl = it; AcrUiBridge.autoDownloadOnline = it
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickMap() }) { Text((if (isVi) "Nhập Map thủ công" else "Import Map Manually")) }
                OutlinedButton(enabled = !loadingOnline, onClick = {
                    scope.launch {
                        loadingOnline = true
                        mapMsg = (if (isVi) "Đang kiểm tra máy chủ aRacer..." else "Checking aRacer server...")
                        onlineList = AcrUiBridge.onListOnlineVersions?.invoke() ?: emptyList()
                        mapMsg = if (onlineList.isEmpty()) (if (isVi) "Không tìm thấy phiên bản nào (hãy cắm ECU hoặc nhập APK trước)." else "No versions found (connect ECU or import APK first).") else null
                        loadingOnline = false
                    }
                }) { Text((if (isVi) "Tải Map Online (5 bản)" else "Fetch Online Maps (Top 5)")) }
                if (savedMaps.isNotEmpty()) { OutlinedButton(onClick = { savedMaps.forEach { (fn, _) -> AcrUiBridge.onDeleteSavedMap?.invoke(fn) }; AcrUiBridge.selectedCalFile = null; AcrUiBridge.activeCalFileName = null; savedMaps = emptyList(); mapMsg = (if (isVi) "Đã xóa sạch toàn bộ gói Map đã lưu." else "Cleared all saved Map packs.") }) { Text((if (isVi) "Xóa Map" else "Clear Maps"), color = RxColors.danger) } }
            }
            mapMsg?.let { Text(it, color = RxColors.accent, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }

            if (savedMaps.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text((if (isVi) "Các gói Map đã có sẵn trong máy:" else "Locally available Map packs:"), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = RxColors.muted)
                savedMaps.forEach { m ->
                    Text("• $m", fontSize = 12.sp, color = RxColors.text, modifier = Modifier.padding(start = 6.dp, top = 2.dp))
                }
            }

            onlineList.forEach { item ->
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp).background(RxColors.bg.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.file, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        if (item.matched) {
                            Box(Modifier.padding(top = 4.dp).background(Color(0xFF16A34A).copy(alpha = 0.18f), RoundedCornerShape(4.dp)).border(1.5.dp, Color(0xFF16A34A), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                Text((if (isVi) "✓ KHỚP ECU · AN TOÀN" else "✓ ECU MATCH · SAFE"), color = Color(0xFF16A34A), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        } else {
                            Box(Modifier.padding(top = 4.dp).background(Color(0xFFDC2626).copy(alpha = 0.15f), RoundedCornerShape(4.dp)).border(1.5.dp, Color(0xFFDC2626), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                Text((if (isVi) "✕ LỆCH PHIÊN BẢN" else "✕ VERSION MISMATCH"), color = Color(0xFFDC2626), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                    Button(enabled = item.matched, onClick = {
                        scope.launch {
                            mapMsg = "Đang tải ${item.file}..."
                            mapMsg = AcrUiBridge.onDownloadOnlineEntry?.invoke(item) ?: (if (isVi) "Hoàn tất" else "Completed")
                            savedMaps = AcrUiBridge.onGetSavedMaps?.invoke() ?: savedMaps
                        }
                    }) { Text((if (isVi) "Tải về" else "Download"), fontSize = 11.sp) }
                }
            }
        }
        SectionTitle(stringResource(R.string.set_about))
        Text("B\u00E1t Qu\u00E1i Tune ${repo.platform.appVersion}", fontWeight = FontWeight.Bold, color = RxColors.brand)
        Text(stringResource(R.string.set_about_readonly), color = RxColors.muted, fontSize = 12.sp)
        Spacer(Modifier.height(80.dp))
    }
}

/** ã€ŒåŒæ­¥åˆ°é›»è…¦ã€ï¼šè·Ÿ XenoBrex é…å°ã€é€£ç·šæ™‚é€å³æ™‚è³‡æ–™ã€åŒæ­¥éŒ„è£½èˆ‡æ²¹åœ–å®šç¾©ã€‚ */
@Composable
private fun SyncSettings() {
    val repo = LocalRepo.current
    val scope = rememberCoroutineScope()
    SectionTitle(stringResource(R.string.set_sync))
    var addr by remember { mutableStateOf(repo.uplinkAddr) }
    OutlinedTextField(
        addr, { addr = it; repo.uplinkAddr = it }, label = { Text(stringResource(R.string.set_sync_addr)) },
        singleLine = true, modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(6.dp))
    val pc by repo.syncComputer.collectAsState()
    var pairErr by remember { mutableStateOf<String?>(null) }
    var pairing by remember { mutableStateOf(false) }
    val computer = pc
    if (computer == null) {
        Text(stringResource(R.string.sync_unpaired), color = RxColors.muted, fontSize = 12.sp)
        var code by remember { mutableStateOf("") }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // é›»è…¦é¡¯ç¤º XXXX-XXXX-XXXX-XXXXï¼šé€£å­—è™Ÿã€ç©ºç™½å¯æ‰“å¯ä¸æ‰“ï¼Œä¹Ÿå¯ä»¥æ•´æ®µè²¼ä¸Š
            OutlinedTextField(code, { code = it.uppercase().take(rx.session.SyncCode.LENGTH + 8) }, label = { Text(stringResource(R.string.sync_code)) }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedButton(enabled = !pairing && rx.session.SyncCode.complete(code), onClick = {
                scope.launch { pairing = true; pairErr = repo.pairWithComputer(rx.session.SyncCode.normalize(code)); pairing = false; if (pairErr == null) code = "" }
            }) { Text(stringResource(if (pairing) R.string.sync_pairing else R.string.sync_pair)) }
        }
        pairErr?.let { Text(syncReason(it), color = RxColors.danger, fontSize = 12.sp) }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.sync_paired, computer.name), color = RxColors.accent, fontSize = 13.sp, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { repo.unpairComputer() }) { Text(stringResource(R.string.sync_unpair)) }
        }
    }
    var link by remember { mutableStateOf(repo.uplinkEnabled) }
    SwitchRow(stringResource(R.string.set_sync_enable), link) { link = it; repo.uplinkEnabled = it }
    if (computer != null) {
        val st by repo.syncStatus.collectAsState()
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = st !is Repo.SyncStatus.Running, onClick = { repo.syncNow() }) { Text(stringResource(R.string.sync_now)) }
            Text(
                when (val x = st) {
                    is Repo.SyncStatus.Running -> stringResource(R.string.sync_running, x.done, x.total)
                    is Repo.SyncStatus.Done -> stringResource(R.string.sync_done, x.outcome.uploaded.size, x.outcome.alreadyThere) +
                        (if (x.outcome.failed.isNotEmpty()) "  " + stringResource(R.string.sync_failed_n, x.outcome.failed.size) else "") +
                        (if (x.defsSaved) "  " + stringResource(R.string.sync_defs_ok) else x.outcome.defsError?.let { "  " + stringResource(R.string.sync_defs_none, it) } ?: "") +
                        (if (x.tunePackSaved) "  " + stringResource(R.string.sync_tunepack_ok) else x.outcome.tunePackError?.let { "  " + stringResource(R.string.sync_tunepack_none, it) } ?: "")
                    is Repo.SyncStatus.Failed -> syncReason(x.reason)
                    else -> stringResource(R.string.sync_hint)
                },
                color = if (st is Repo.SyncStatus.Failed) RxColors.danger else RxColors.muted, fontSize = 12.sp, modifier = Modifier.weight(1f),
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    Text("AI Log API Key", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    var aiKey by remember { mutableStateOf(repo.platform.kv.getString("gemini_api_key", "") ?: "") }
    OutlinedTextField(value = aiKey, onValueChange = { aiKey = it; repo.platform.kv.putString("gemini_api_key", it) }, singleLine = true, modifier = Modifier.fillMaxWidth())
}
@Composable
private fun syncReason(reason: String): String = when (reason) {
    "no-pairing" -> stringResource(R.string.sync_err_no_pairing)
    "bad-code" -> stringResource(R.string.sync_err_bad_code)
    "unknown-device", "auth" -> stringResource(R.string.sync_err_forgotten)
    "different-computer" -> stringResource(R.string.sync_err_other_pc)
    else -> stringResource(R.string.sync_err_other, reason)
}











