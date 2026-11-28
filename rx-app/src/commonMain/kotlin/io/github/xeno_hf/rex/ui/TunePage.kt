package io.github.xeno_hf.rex.ui
import androidx.compose.animation.core.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput

import io.github.xeno_hf.rex.res.R

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import rx.session.SessionState
import io.github.xeno_hf.rex.Tuning
import xb.link.LiveTuning
import xb.tune.AdjustOp
import xb.tune.AxisLookup
import xb.tune.CalItems
import xb.tune.CalStep
import xb.tune.Cell
import xb.tune.Convert
import xb.tune.EditResult
import xb.tune.Scope
import xb.tune.TableDef
import xb.tune.TableKind
import xb.tune.TableList
import xb.tune.Tune
import xb.calui.usable

/**
 * 調校頁（ReX 1.0 即時調校）。表、操作、寫入時機都照 XTune 3.7.2 的油圖頁，程式跟 XB 桌面版共用：
 * ＋步進／−步進（步進每張表各自記住）、×倍數、＝設定、平滑、線性、全讀、全寫、復原、準星。
 * 改完停手 1.2 秒把改過的列寫進 ECU 並讀回。開始時整份讀回並備份，可以一鍵寫回。
 *
 * 還沒有這台車的調校包時，照舊可以只看油圖（[MapScreen]，XB 給的 41 張有準星的表）。
 */
@Composable
fun TuneScreen() {
    val repo = LocalRepo.current
    val st by repo.tuning.state.collectAsState()
    val conn by repo.state.collectAsState()
    var viewOnly by remember { mutableStateOf(false) }
    val target by repo.target.collectAsState()
    var isDemoWork by remember { mutableStateOf(false) }
    LaunchedEffect(conn, target) {
        if (conn == SessionState.Streaming && target is io.github.xeno_hf.rex.Target.Ecu) {
            if (viewOnly || isDemoWork || st is Tuning.State.Idle) {
                viewOnly = false
                isDemoWork = false
                repo.tuning.start()
            }
        }
    }
    val s = st
    if (s is Tuning.State.Ready) { TuneEditor(s.work); return }
    if (viewOnly) {
        Column(Modifier.fillMaxSize()) {
            TextButton(onClick = { viewOnly = false }, modifier = Modifier.padding(horizontal = 6.dp)) { Text("‹ " + stringResource(R.string.tune_title), fontSize = 13.sp) }
            Box(Modifier.weight(1f)) { MapScreen() }
        }
        return
    }
    val connected = conn == SessionState.Streaming || conn is SessionState.NoBroadcast || conn is SessionState.Arming
    var importMsg by remember { mutableStateOf<String?>(null) }
    val pickPack = rememberFilePicker { _, bytes ->
        val err = repo.tuning.savePack(bytes)
        if (err == null) {
            importMsg = "Import TunePack OK!"
            if (connected) { isDemoWork = false; repo.tuning.start() }
        } else {
            importMsg = "Import error: $err"
        }
    }
    LaunchedEffect(conn) {
        if (conn == SessionState.Streaming && s is Tuning.State.Idle) {
            isDemoWork = false
            repo.tuning.start()
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Text(stringResource(R.string.tune_title), fontWeight = FontWeight.SemiBold, fontSize = 18.sp, modifier = Modifier.weight(1f)); if (!connected) Text(stringResource(R.string.tune_connect_first), color = RxColors.muted, fontSize = 11.5.sp); if (s != Tuning.State.Opening && s !is Tuning.State.Reading) OutlinedButton(onClick = { isDemoWork = true; repo.tuning.startDemo() }, border = androidx.compose.foundation.BorderStroke(1.8.dp, Color(0xFFEF4444)), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 0.dp), modifier = Modifier.height(32.dp)) { Text((if (Strings.lang == Strings.Lang.VI) "Dùng thử Tune" else "Demo Tune"), fontSize = 12.sp) } }
        Text(stringResource(R.string.tune_intro), color = RxColors.muted, fontSize = 13.sp, lineHeight = 19.sp)
        when (s) {
            Tuning.State.Opening -> { Text(stringResource(R.string.tune_opening), fontSize = 13.sp); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            is Tuning.State.Reading -> {
                Text(stringResource(R.string.tune_reading, s.done, s.total), fontSize = 13.sp)
                LinearProgressIndicator(progress = { if (s.total > 0) s.done.toFloat() / s.total else 0f }, modifier = Modifier.fillMaxWidth())
            }
            is Tuning.State.NoPack -> {
                Text(stringResource(R.string.tune_no_pack, s.mapType ?: "?", s.tableId ?: "?"), color = RxColors.warn, fontSize = 13.sp, lineHeight = 19.sp)
                val pc by repo.syncComputer.collectAsState()
                val sync by repo.syncStatus.collectAsState()
                if (pc != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = sync !is io.github.xeno_hf.rex.Repo.SyncStatus.Running, onClick = { repo.syncNow() }) { Text(stringResource(R.string.sync_now)) }
                    when (val x = sync) {
                        is io.github.xeno_hf.rex.Repo.SyncStatus.Running -> Text(stringResource(R.string.sync_running, x.done, x.total), color = RxColors.muted, fontSize = 12.sp)
                        is io.github.xeno_hf.rex.Repo.SyncStatus.Done -> Text(if (x.tunePackSaved) stringResource(R.string.sync_tunepack_ok) else stringResource(R.string.sync_tunepack_none, x.outcome.tunePackError ?: "—"), color = RxColors.muted, fontSize = 12.sp)
                        is io.github.xeno_hf.rex.Repo.SyncStatus.Failed -> Text(x.reason, color = RxColors.danger, fontSize = 12.sp)
                        else -> Unit
                    }
                }
            }
            is Tuning.State.Failed -> Text(stringResource(R.string.tune_failed, s.reason), color = RxColors.danger, fontSize = 13.sp, lineHeight = 19.sp)
            else -> Unit
        }
        val busy = s == Tuning.State.Opening || s is Tuning.State.Reading
        val noPackSt = s as? Tuning.State.NoPack
        val liveEcu by repo.tuning.liveEcu.collectAsState(); var calTick by remember { mutableStateOf(0) }; LaunchedEffect(Unit) { calTick++ }; val calInfo = remember(s, connected, liveEcu, calTick) { AcrUiBridge.onGetCalInfo?.invoke(noPackSt?.mapType, noPackSt?.tableId) ?: CalInfoSnapshot() }
        val eParts = calInfo.ecuVsca.split("."); val fParts = calInfo.fileVsca.split("."); val verOk = eParts.size >= 3 && fParts.size >= 3 && eParts.getOrNull(0) == fParts.getOrNull(0) && eParts.getOrNull(2) == fParts.getOrNull(2); val fullMatch = connected && calInfo.hasFile && calInfo.ecuProduct == calInfo.fileProduct && calInfo.ecuTabId == calInfo.fileTabId && verOk; val hasMismatch = connected && calInfo.hasFile && calInfo.ecuTabId != "—" && !fullMatch
        Column(Modifier.fillMaxWidth().background(RxColors.card, RoundedCornerShape(12.dp)).border(1.dp, RxColors.line, RoundedCornerShape(12.dp)).padding(12.dp)) {
            Text((if (Strings.lang == Strings.Lang.VI) "Thông tin Hiệu chỉnh (Calibration Informations)" else "Calibration Info"), fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = RxColors.brandInk)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().background(RxColors.bg2, RoundedCornerShape(6.dp)).padding(vertical = 6.dp, horizontal = 8.dp)) {
                Text((if (Strings.lang == Strings.Lang.VI) "Mục thông tin" else "Info Item"), Modifier.weight(1.1f), fontWeight = FontWeight.Bold, fontSize = 11.5.sp, color = RxColors.muted)
                Text((if (Strings.lang == Strings.Lang.VI) "Bên trong ECU" else "Inside ECU"), Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 11.5.sp, color = RxColors.text)
                Text((if (Strings.lang == Strings.Lang.VI) "Tệp Map (Cal. File)" else "Map File (Cal. File)"), Modifier.weight(1.2f), fontWeight = FontWeight.Bold, fontSize = 11.5.sp, color = RxColors.brandInk)
            }
            val rows = listOf(
                Triple("Product", if (connected) calInfo.ecuProduct else "—", calInfo.fileProduct),
                Triple("TabID", if (connected) calInfo.ecuTabId else "—", calInfo.fileTabId),
                Triple("V.S.C.A", if (connected) calInfo.ecuVsca else "—", calInfo.fileVsca),
                Triple("Vehicle Info.", if (connected) (if (calInfo.hasFile && calInfo.ecuTabId == calInfo.fileTabId) calInfo.vehicleInfo else "—") else "—", calInfo.vehicleInfo),
                Triple("Style of ECU", if (connected) "${calInfo.ecuProduct} (${calInfo.ecuTabId})" else "—", if (calInfo.hasFile) "${calInfo.fileProduct} (${calInfo.fileTabId})" else "—"),
                Triple("Style of Cal. File", if (connected) (if (calInfo.hasFile && calInfo.ecuTabId == calInfo.fileTabId) calInfo.styleCal else "—") else "—", calInfo.styleCal)
            )
            rows.forEach { (k, vEcu, vFile) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(k, Modifier.weight(1.1f).background(if (k == "TabID" && connected && calInfo.hasFile && calInfo.ecuTabId != calInfo.fileTabId) Color(0xFFB48A1E).copy(alpha = 0.45f) else Color.Transparent, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 2.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (k == "TabID" && connected && calInfo.hasFile && calInfo.ecuTabId != calInfo.fileTabId) Color.White else RxColors.muted)
                    Text(vEcu, Modifier.weight(1f), fontSize = 12.sp, color = RxColors.text)
                    Text(vFile, Modifier.weight(1.2f), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RxColors.text)
                }
            }
            val stampColor = when {
                fullMatch -> Color(0xFF16A34A)
                hasMismatch -> Color(0xFFDC2626)
                else -> RxColors.muted
            }
            val stampTitle = when {
                fullMatch -> if (Strings.lang == Strings.Lang.VI) "✓ ĐÃ XÁC THỰC · KHỚP ECU" else "✓ VERIFIED · ECU MATCH"
                hasMismatch -> if (Strings.lang == Strings.Lang.VI) "✕ CẢNH BÁO · LỆCH ECU" else "✕ WARNING · ECU MISMATCH"
                else -> (if (Strings.lang == Strings.Lang.VI) "Chờ đối chiếu ECU" else "Waiting for ECU match")
            }
            val stampSub = when {
                fullMatch -> (if (Strings.lang == Strings.Lang.VI) "An toàn đọc & ghi" else "Safe to read & write")
                hasMismatch -> "KIỂM TRA LẠI PHIÊN BẢN"
                else -> (if (Strings.lang == Strings.Lang.VI) "Sẵn sàng kết nối" else "Ready to connect")
            }
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .border(1.5.dp, stampColor, RoundedCornerShape(6.dp))
                        .padding(2.dp)
                        .border(1.dp, stampColor.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                        .background(stampColor.copy(alpha = 0.08f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stampTitle, color = stampColor, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)
                        Text(stampSub, color = stampColor.copy(alpha = 0.85f), fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        val packs = remember(s) { repo.tuning.packs() }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { isDemoWork = false; repo.tuning.start() }, enabled = connected && !busy && !hasMismatch) { Text((if (Strings.lang == Strings.Lang.VI) "Đọc dữ liệu ECU (Read ECU)" else "Read ECU Data")) }
            Text(if (packs.isEmpty()) "Available Packages: None" else "Available Packages: ${packs.joinToString("、")}", color = RxColors.muted, fontSize = 12.sp, maxLines = 2, modifier = Modifier.weight(1f))
        }
        importMsg?.let { Text(it, color = RxColors.accent, fontSize = 12.sp) }
        Spacer(Modifier.height(80.dp))
    }
}

/** 選取：左上到右下（含）。 */
internal data class Sel(val r0: Int, val c0: Int, val r1: Int, val c1: Int) {
    val top get() = minOf(r0, r1); val bottom get() = maxOf(r0, r1)
    val left get() = minOf(c0, c1); val right get() = maxOf(c0, c1)
    fun has(r: Int, c: Int) = r in top..bottom && c in left..right
    fun cells() = (top..bottom).flatMap { r -> (left..right).map { c -> Cell(r, c) } }
    val count get() = (bottom - top + 1) * (right - left + 1)
}

private fun langTag() = when (Strings.lang) { Strings.Lang.VI -> "vi-VN"; Strings.Lang.ZH_HANT -> "zh-TW"; Strings.Lang.ZH_HANS -> "zh-CN"; Strings.Lang.JA -> "ja-JP"; else -> "en-US" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TuneEditor(work: Tuning.Work) {
    var mode by remember { mutableStateOf(1) }; var basicGroupIdx by remember { mutableStateOf(0) } // 1 = Lite, 2 = Nâng Cao, 3 = Tất Cả, 4 = AI Auto-Tune
    var item by remember { mutableStateOf<CalItems.Item?>(null) }; val navKey by AiNavBridge.targetItemKey; LaunchedEffect(navKey) { val k = navKey; if (k != null) { val found = (CalItems.items(0) + CalItems.items(1) + CalItems.items(2)).find { it.key == k }; if (found != null) { mode = 1; item = found }; AiNavBridge.targetItemKey.value = null } }
    val host = rememberRxCalHost(work)
    val isVi = Strings.lang == Strings.Lang.VI
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Tool("Basic", true, on = mode == 1) { mode = 1; item = null }
            Tool("Pro", true, on = mode == 2) { mode = 2; item = null }
            Tool("Master", true, on = mode == 3) { mode = 3; item = null }; val inf = rememberInfiniteTransition(); val shift by inf.animateFloat(-150f, 350f, infiniteRepeatable(tween(2000, easing = LinearEasing))); Box(Modifier.background(Brush.linearGradient(listOf(Color(0xFF00F5D4), Color(0xFF3B82F6), Color(0xFFA855F7), Color(0xFFF43F5E), Color(0xFFFACC15), Color(0xFF00F5D4)), start = Offset(shift, 0f), end = Offset(shift + 180f, 60f)), RoundedCornerShape(10.dp)).padding(2.dp)) { Tool("AI Tune", true, on = mode == 4) { mode = 4; item = null } }
        }
        Box(Modifier.weight(1f)) {
            val it = item
            when {
                mode == 4 -> AiSmartAutoTuneScreen(work); mode == 3 -> TablesEditor(work, null, null)
                it != null -> xb.calui.CalPage(host, it, rxCalColors()) { item = null }
                mode == 1 -> LiteCalMenu(work, host, selIdx = basicGroupIdx, onSelIdx = { basicGroupIdx = it }, onOpenAiTune = { mode = 4; item = null }) { picked -> item = picked }
                else -> FeatureMenu(work, host) { picked -> item = picked }
            }
        }
    }
}
/** 一個功能專頁可以用的表：調校包裡有、ECU 上讀得到。 */
private fun itemTables(work: Tuning.Work, item: CalItems.Item): List<Int> =
    item.tables.filter { work.tune.definition(it) != null && work.tune.rows(it) != null && it !in work.unreadable }

/** 功能選單（XTune 的調校選單：群組 → 項目）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun FeatureMenu(work: Tuning.Work, host: xb.calui.CalHost, onPick: (CalItems.Item) -> Unit) { FeatureTreeMenu(work, langTag(), onPick) }

/**
 * 表編輯器。[item]＝null 是「全部表」（依群組列出全部、可以選表）；有值就只在這個功能專頁的幾張表之間切換（XTune 的分頁）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TablesEditor(work: Tuning.Work, item: CalItems.Item?, onBack: (() -> Unit)?, ids: List<Int>? = null, topExtra: (@Composable () -> Unit)? = null) {
    val repo = LocalRepo.current
    val tuning = repo.tuning
    val tune = work.tune
    val rev by tuning.revision.collectAsState()
    val states by work.live.states.collectAsState()
    // 鎖著等重讀的表（清除學習值之後）：復原可能動到它們，先不給按
    val held by work.live.held.collectAsState()
    val scope = rememberCoroutineScope()
    val lang = langTag()
    var showAll by remember { mutableStateOf(repo.platform.kv.getBoolean("tuneShowAll", false)) }
    val groups = remember(rev, showAll, lang) { TableList.groups(tune, work.opened.labels, lang, showAll, "") { it.absId !in work.unreadable } }
    val order = remember(groups, item, ids) { ids ?: item?.let { itemTables(work, it) } ?: groups.flatMap { g -> g.tables.map { it.def.absId } } }
    var selTable by remember(item, ids) { mutableStateOf(order.firstOrNull() ?: 1) }
    val def = tune.definition(selTable) ?: tune.definition(order.firstOrNull() ?: -1)
    var sel by remember(selTable) { mutableStateOf(Sel(0, 0, 0, 0)) }
    var range by remember { mutableStateOf(false) }
    var msg by remember(selTable) { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var touchSeq by remember(selTable) { mutableStateOf(0) }
    var dialog by remember { mutableStateOf<String?>(null) }   // "set" "mul" "step" "restore" "stop"
    val isVi = Strings.lang == Strings.Lang.VI
    if (def == null) { Text(stringResource(R.string.tune_no_tables), modifier = Modifier.padding(16.dp)); return }
    val title = work.opened.labels.shortName(def.absId, lang) ?: def.name
    val writable = work.live.writable(def.absId)
    val rows = tune.rows(def.absId)!!

    fun done(r: EditResult, what: String) {
        when (r) {
            is EditResult.Done -> { touchSeq++; if (r.changed > 0) tuning.edited(def.absId); msg = Strings.get(R.string.tune_edit_done, what, r.changed) }
            is EditResult.Refused -> msg = Strings.get(R.string.tune_edit_refused, what, r.reason)
        }
    }
    val stepKey = CalStep.key(def)
    val step = repo.platform.kv.getString(stepKey, null)?.toDoubleOrNull()?.takeIf { it > 0 } ?: CalStep.default(def.absId)

    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp)) {
        val at = order.indexOf(def.absId); var showCross by remember { mutableStateOf(repo.platform.kv.getString("show_crosshair", "1") != "0") }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (onBack != null) TextButton(onClick = onBack, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) { Text("←", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            if (order.size > 1) TextButton(enabled = at > 0, onClick = { selTable = order[at - 1] }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) { Text("‹", fontSize = 20.sp) }
            Row(Modifier.weight(1f).clickable(enabled = item == null && ids == null) { picking = true }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)); if (def.unit.isNotBlank() && def.unit != "NA") Text("(${def.unit})", color = RxColors.muted, fontSize = 11.5.sp, maxLines = 1); LiveBadge(states[def.absId], writable, rows.indices.any { r -> rows[r].indices.any { c -> tune.isCellModified(def.absId, r, c) } }) }
            if (order.size > 1) TextButton(enabled = at in 0 until order.size - 1, onClick = { selTable = order[at + 1] }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) { Text("›", fontSize = 20.sp) }
        }
        topExtra?.invoke()
        // 格子（或開關、位元選項）
        val raw0 = rows[0][0]
        Box(Modifier.weight(1f, fill = false).heightIn(min = if (onBack == null && ids != null) 250.dp else 120.dp).fillMaxWidth().padding(vertical = 4.dp)) {
            when {
                def.mark == "Option" && def.kind == TableKind.D1 -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    def.optionBits.split('-').forEachIndexed { bit, name ->
                        if (name.isBlank() || name == "_") return@forEachIndexed
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = (raw0 shr bit) and 1L == 1L, enabled = writable, onCheckedChange = { on ->
                                done(tune.setRaw(def.absId, Cell(0, 0), if (on) raw0 or (1L shl bit) else raw0 and (1L shl bit).inv()), name)
                            })
                            Text(name, fontSize = 13.sp)
                        }
                    }
                }
                def.adjustDisabled && def.kind == TableKind.D1 -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = raw0 != 0L, enabled = writable, onCheckedChange = { on -> done(tune.setRaw(def.absId, Cell(0, 0), if (on) 1 else 0), title) })
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(if (raw0 != 0L) R.string.tune_on else R.string.tune_off), fontSize = 14.sp)
                }
              else -> TuneGrid(
                  tune = tune, def = def, rev = rev, sel = sel,
                  touchSeq = touchSeq, dialogOpen = dialog != null || picking,
                  onManualSelect = { sel = it; touchSeq++ },
                  onAutoCursor = { sel = it },
                  onLongPress = { r, c -> touchSeq++; if (!sel.has(r, c)) sel = Sel(r, c, r, c); dialog = "set" }
              ) { r, c ->
                  touchSeq++
                  sel = if (range) Sel(sel.r0, sel.c0, r, c) else Sel(r, c, r, c)
              }
            }
        }
        // 選取資訊與訊息
        val selText = remember(rev, sel, def.absId) {
            if (sel.bottom >= rows.size || sel.right >= rows[0].size) "" else {
                val raw = rows[sel.r1][sel.c1]
                (if (sel.count > 1) Strings.get(R.string.tune_sel_count, sel.count) + " · " else "") + cellText(def, raw) + " (raw $raw)"
            }
        }
        

        // 工具列（照 XTune 油圖頁）
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!(def.adjustDisabled && def.kind == TableKind.D1) && def.gain != 0f) {
                Tool("−", writable, big = true) { done(tune.adjust(def.absId, sel.cells(), AdjustOp.Add, -step), "−" + fmtNum(step)) }
                StepField(stepKey, fmtNum(step)) { v -> repo.platform.kv.putString(stepKey, v.toString()); tuning.revision.value++ }
                Tool("＋", writable, big = true) { done(tune.adjust(def.absId, sel.cells(), AdjustOp.Add, step), "＋" + fmtNum(step)) }
                Tool("Set", writable) { dialog = "set" }
            }
            Tool(stringResource(R.string.tune_read_all), work.live.writable(def.absId) || def.absId in held) { scope.launch { msg = runCatching { tuning.readTable(def.absId) }.fold({ ch -> Strings.get(if (ch) R.string.tune_read_changed else R.string.tune_read_same) }, { Strings.get(R.string.tune_read_failed, it.message ?: "") }) } }; Tool(stringResource(R.string.tune_write_all), writable) { scope.launch { tuning.writeTable(def.absId); msg = Strings.get(R.string.tune_write_sent) } }
            Tool("Crosshairs", true, on = showCross) { showCross = !showCross; repo.platform.kv.putString("show_crosshair", if (showCross) "1" else "0") }
        }
    }

    if (picking) TunePicker(groups, { selTable = it; picking = false }) { picking = false }
    when (dialog) {
        "mul" -> NumberDialog(stringResource(R.string.tune_mul_title), repo.platform.kv.getString("tuneMul", "1.05") ?: "1.05", { v ->
            repo.platform.kv.putString("tuneMul", fmtNum(v)); done(tune.adjust(def.absId, sel.cells(), AdjustOp.Multiply, v), "×" + fmtNum(v)); dialog = null
        }) { dialog = null }
        "set" -> NumberDialog(stringResource(R.string.tune_set_title), if (sel.bottom < rows.size && sel.right < rows[0].size) cellText(def, rows[sel.r1][sel.c1]) else "", { v ->
            done(tune.adjust(def.absId, sel.cells(), AdjustOp.Set, v), "＝" + fmtNum(v)); dialog = null
        }) { dialog = null }
        "restore" -> Confirm(stringResource(R.string.tune_restore), stringResource(R.string.tune_restore_confirm, work.backup?.name ?: "—"), {
            dialog = null; scope.launch {
                val r = tuning.restore()
                msg = when {
                    r == null -> ""
                    r.ok -> Strings.get(R.string.tune_restored, r.restored.size)
                    else -> Strings.get(R.string.tune_restore_failed, r.restored.size, r.failed.size, r.failed.entries.take(3).joinToString { "#${it.key} ${it.value}" })
                }
            }
        }) { dialog = null }
        "stop" -> Confirm(stringResource(R.string.tune_stop), stringResource(R.string.tune_stop_confirm), { dialog = null; tuning.stop() }) { dialog = null }
    }
}

@Composable
private fun LiveBadge(st: LiveTuning.TableState?, writable: Boolean, modified: Boolean) {
    val (icon, color) = when {
        st is LiveTuning.TableState.Refused || st is LiveTuning.TableState.Mismatch || st is LiveTuning.TableState.OutOfRange || st is LiveTuning.TableState.Failed -> "✕" to Color(0xFFE74C3C)
        st == LiveTuning.TableState.Pending || st == LiveTuning.TableState.Writing -> "●" to Color(0xFFF1C40F)
        !writable -> return
        else -> "✓" to Color(0xFF2ECC71)
    }
    Text(icon, color = color, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
}

/** 格子：XTune 那種熱度色、軸、準星。點格子選取；開「範圍」再點就拉出一片。 */
@Composable
private fun TuneGrid(
    tune: Tune, def: TableDef, rev: Int, sel: Sel,
    touchSeq: Int = 0, dialogOpen: Boolean = false,
    onManualSelect: (Sel) -> Unit, onAutoCursor: (Sel) -> Unit = onManualSelect,
    onLongPress: (Int, Int) -> Unit = { _, _ -> }, onTap: (Int, Int) -> Unit
) {
    val repo = LocalRepo.current
    val rows = tune.rows(def.absId)!!
    val ax = (tune.axisX(def) as? AxisLookup.Found)?.axis
    val ay = (tune.axisY(def) as? AxisLookup.Found)?.axis
    val nx = minOf(tune.effectiveColumns(def), def.storedColumns)
    val ny = minOf(tune.effectiveRows(def), def.storedRows)
    val phys = remember(rev, def.absId) { Array(ny) { r -> DoubleArray(nx) { c -> Convert.rawToPhysical(def, rows[r][c]) } } }
    val lo = phys.minOf { it.min() }; val hi = phys.maxOf { it.max() }

    val live by repo.live.collectAsState()
    val vars = Scope.vars(def)
    val px = vars?.first?.let { v -> live?.v(v) }?.let { v -> ax?.let { Scope.locate(v, it.values.copyOf(nx)) } }
    val py = vars?.second?.let { v -> live?.v(v) }?.let { v -> ay?.let { Scope.locate(v, it.values.copyOf(ny)) } }

    val curCol = (px?.nearest ?: 0).coerceIn(0, (nx - 1).coerceAtLeast(0))
    val curRow = (py?.nearest ?: 0).coerceIn(0, (ny - 1).coerceAtLeast(0))
    var followCursor by remember(def.absId) { mutableStateOf(true) }

    LaunchedEffect(touchSeq, dialogOpen, def.absId) {
        if (dialogOpen) {
            followCursor = false
        } else if (touchSeq > 0) {
            followCursor = false
            delay(2000L)
            followCursor = true
            onAutoCursor(Sel(curRow, curCol, curRow, curCol))
        }
    }
    LaunchedEffect(followCursor, curRow, curCol, dialogOpen) {
        if (followCursor && !dialogOpen) {
            if (sel.r0 != curRow || sel.c0 != curCol || sel.r1 != curRow || sel.c1 != curCol) {
                onAutoCursor(Sel(curRow, curCol, curRow, curCol))
            }
        }
    }

    val cw = 50.dp; val ch = 28.dp; val head = 48.dp; var lockScroll by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = !lockScroll, overscrollEffect = null).horizontalScroll(rememberScrollState(), enabled = !lockScroll, overscrollEffect = null)) {
        Box {
            Column {
                if (ax != null || nx > 1) Row {
                    val xTag = (ax?.name ?: def.scaleX).substringBefore('_').takeIf { it.isNotBlank() && it != "NA" } ?: ""
                    val yTag = if (ay != null || ny > 1) ((ay?.name ?: def.scaleY).substringBefore('_').takeIf { it.isNotBlank() && it != "NA" } ?: "") else ""
                    val cornerLabel = when { yTag.isNotEmpty() && xTag.isNotEmpty() -> "$yTag/$xTag"; yTag.isNotEmpty() -> yTag; else -> xTag }
                    Box(Modifier.size(head, ch).background(RxColors.card).border(0.5.dp, RxColors.line), contentAlignment = Alignment.Center) {
                        if (cornerLabel.isNotEmpty()) Text(cornerLabel, fontSize = 9.5.sp, color = RxColors.brand, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    for (x in 0 until nx) GridCell(ax?.values?.getOrNull(x)?.let(::fmtAxis) ?: "${x + 1}", cw, ch, RxColors.card, RxColors.muted, bold = px?.nearest == x) { onManualSelect(Sel(0, x, ny - 1, x)) }
                }
                for (y in 0 until ny) Row {
                    if (ay != null || ny > 1) GridCell(ay?.values?.getOrNull(y)?.let(::fmtAxis) ?: "${y + 1}", head, ch, RxColors.card, RxColors.muted, bold = py?.nearest == y) { onManualSelect(Sel(y, 0, y, nx - 1)) }
                    else if (ax != null || nx > 1) GridCell(def.unit.takeIf { it.isNotBlank() && it != "NA" } ?: "-", head, ch, RxColors.card, RxColors.muted) { onManualSelect(Sel(y, 0, y, nx - 1)) }
                    for (x in 0 until nx) {
                        val f = if (hi > lo) ((phys[y][x] - lo) / (hi - lo)).toFloat() else 0.5f
                        val mod = tune.isCellModified(def.absId, y, x)
                        val selected = sel.has(y, x)
                        val liveHit = (px != null || py != null) && (px == null || px.nearest == x) && (py == null || py.nearest == y)
                        val isFuelPct = def.unit.trim() == "%" && !def.name.contains("AP", true) && !def.name.contains("MAP", true) && !def.name.contains("Spark", true) && !def.name.contains("SA", true); val baseBg = if (isFuelPct) fuelPercentHeat(phys[y][x]) else heat(f); val modFg = RxColors.brandInk; val baseFg = when { mod -> modFg; isFuelPct -> contrastText(baseBg); else -> RxColors.text }; DataCell(cellText(def, rows[y][x]), cw, ch, if (selected) RxColors.brand else baseBg, if (selected) Color.White else baseFg, bold = mod, outline = liveHit, onTap = { onTap(y, x) }, onLongPress = { onLongPress(y, x) }, onLockScroll = { lockScroll = it }, onDragSelect = { dr, dc -> onManualSelect(Sel(y, x, (y + dr).coerceIn(0, ny - 1), (x + dc).coerceIn(0, nx - 1))) })
                    }
                }
            }
            if ((repo.platform.kv.getString("show_crosshair", "1") != "0") && (px != null || py != null)) {
                val animX by androidx.compose.animation.core.animateFloatAsState(px?.pos?.toFloat() ?: 0f, androidx.compose.animation.core.tween(90))
                val animY by androidx.compose.animation.core.animateFloatAsState(py?.pos?.toFloat() ?: 0f, androidx.compose.animation.core.tween(90))
                Canvas(Modifier.matchParentSize()) {
                    val cwPx = cw.toPx(); val chPx = ch.toPx(); val headPx = if (ay != null || ny > 1 || ax != null || nx > 1) head.toPx() else 0f
                    val top = if (ax != null || nx > 1) chPx else 0f
                    val cx = if (px != null) (headPx + animX * cwPx).coerceIn(headPx, size.width) else null
                    val cy = if (py != null) (top + animY * chPx).coerceIn(top, size.height) else null
                    val c = Color(0xFFFF3B30).copy(alpha = 0.45f)
                    if (cx != null) drawLine(c, Offset(cx, top), Offset(cx, size.height), strokeWidth = 1.8.dp.toPx())
                    if (cy != null) drawLine(c, Offset(headPx, cy), Offset(size.width, cy), strokeWidth = 1.8.dp.toPx())
                }
            }
        }
    }
}

@Composable
private fun DataCell(text: String, w: Dp, h: Dp, bg: Color, fg: Color, bold: Boolean, outline: Boolean, onTap: () -> Unit, onLongPress: () -> Unit, onLockScroll: (Boolean) -> Unit = {}, onDragSelect: (Int, Int) -> Unit) {
    val curTap by rememberUpdatedState(onTap); val curLong by rememberUpdatedState(onLongPress); val curDrag by rememberUpdatedState(onDragSelect); val curLock by rememberUpdatedState(onLockScroll)
    Box(
        Modifier.size(w, h).background(bg).border(if (outline) 2.dp else 0.5.dp, if (outline) Color(0xFFFF3B30) else RxColors.line).pointerInput(w, h) {
            val cwPx = w.toPx().coerceAtLeast(1f); val chPx = h.toPx().coerceAtLeast(1f); val slop = viewConfiguration.touchSlop * 1.15f
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false); var moved = false; var draggingSel = false; var firedLong = false; val startMs = rx.session.WallClock.nowMs()
                while (true) {
                    val ev = withTimeoutOrNull(45L) { awaitPointerEvent() }
                    if (ev == null) { if (!moved && !firedLong && rx.session.WallClock.nowMs() - startMs >= 520L) { firedLong = true; curLong() }; continue }
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) { if (!moved && !firedLong) curTap(); if (draggingSel) curLock(false); break }
                    val dx = c.position.x - down.position.x; val dy = c.position.y - down.position.y
                    if (!moved && kotlin.math.hypot(dx, dy) > slop) { moved = true; if (firedLong || rx.session.WallClock.nowMs() - startMs >= 85L) { draggingSel = true; curLock(true); curDrag(0, 0) } }
                    if (draggingSel) { c.consume(); curDrag(kotlin.math.round(dy / chPx).toInt(), kotlin.math.round(dx / cwPx).toInt()) }
                }
            }
        }, contentAlignment = Alignment.Center
    ) { Text(text, fontSize = 11.sp, fontFamily = Digits, color = fg, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, maxLines = 1) }
}

@Composable
private fun GridCell(text: String, w: Dp, h: Dp, bg: Color, fg: Color, bold: Boolean = false, outline: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(w, h).background(bg).border(if (outline) 2.dp else 0.5.dp, if (outline) Color(0xFFFF3B30) else RxColors.line).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 11.sp, fontFamily = Digits, color = fg, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
    }
}

@Composable
private fun Tool(label: String, enabled: Boolean, on: Boolean = false, big: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    Box(Modifier.background(if (on) RxColors.brand.copy(alpha = 0.90f) else RxColors.card, shape).border(if (on) 1.5.dp else 1.dp, if (on) RxColors.brandInk else RxColors.line, shape).clickable(enabled = enabled, onClick = onClick).padding(horizontal = if (big) 28.dp else 11.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
        Text(label, fontSize = if (big) 17.sp else 12.5.sp, fontFamily = Digits, fontWeight = if (on || big) FontWeight.Bold else FontWeight.Medium, color = if (!enabled) RxColors.muted.copy(alpha = 0.5f) else if (on) Color.White else RxColors.text, maxLines = 1)
    }
}

/** 步進欄：可以直接打數字；正數才記下來。 */
@Composable
private fun StepField(key: String, value: String, onValue: (Double) -> Unit) {
    // 換表才重設文字；打字中（例如「1.」）不被格式化後的值蓋掉
    var text by remember(key) { mutableStateOf(value) }
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.background(RxColors.card, shape).border(1.dp, RxColors.brand, shape).padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        androidx.compose.foundation.text.BasicTextField(
            value = text,
            onValueChange = { t -> text = t.filter { it.isDigit() || it == '.' }.take(8); text.toDoubleOrNull()?.takeIf { it > 0 }?.let(onValue) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            textStyle = androidx.compose.ui.text.TextStyle(color = RxColors.text, fontSize = 14.sp, fontFamily = Digits),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(RxColors.brand),
            modifier = Modifier.width(56.dp),
        )
    }
}

@Composable
private fun NumberDialog(title: String, initial: String, onOk: (Double) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val v = text.trim().toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it.filter { ch -> ch.isDigit() || ch == '.' || ch == '-' }.take(14) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)) },
        confirmButton = { TextButton(enabled = v != null && v.isFinite(), onClick = { onOk(v!!) }) { Text(stringResource(R.string.tune_ok)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.map_close)) } },
    )
}

@Composable
private fun Confirm(title: String, text: String, onGo: () -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { Text(text, fontSize = 13.sp, lineHeight = 19.sp) },
        confirmButton = { TextButton(onClick = onGo) { Text(stringResource(R.string.tune_ok)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.map_close)) } },
    )
}

@Composable
private fun TunePicker(groups: List<xb.tune.GroupEntry>, onPick: (Int) -> Unit, onClose: () -> Unit) {
    var q by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.map_close)) } },
        title = { Text(stringResource(R.string.map_pick)) },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, singleLine = true, label = { Text(stringResource(R.string.map_search)) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                val needle = q.trim().lowercase()
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (g in groups) {
                        val hits = g.tables.filter { t -> needle.isEmpty() || t.title.lowercase().contains(needle) || t.def.name.lowercase().contains(needle) || t.def.absId.toString() == needle }
                        if (hits.isEmpty()) continue
                        Text(g.title, color = RxColors.brand, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                        for (t in hits) Row(Modifier.fillMaxWidth().clickable { onPick(t.def.absId) }.background(RxColors.card, RoundedCornerShape(6.dp)).padding(8.dp)) {
                            Text("#${t.def.absId}", color = RxColors.muted, fontSize = 11.sp, modifier = Modifier.width(52.dp))
                            Text(t.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (t.level > 1) Text("Lv${t.level}", color = RxColors.warn, fontSize = 10.sp)
                        }
                    }
                }
            }
        },
    )
}

private fun cellText(def: TableDef, raw: Long): String =
    if (def.gain == 0f) raw.toString()
    else rx.protocol.Fmt.fixed(if (Convert.isOutOfRange(def, raw)) Convert.rawToPhysicalExact(def, raw) else Convert.rawToPhysical(def, raw), def.decimals.coerceIn(0, 6))
        .let { t -> if (t.startsWith("-") && t.drop(1).all { it == '0' || it == '.' }) t.drop(1) else t }  // 不顯示 -0

private fun fmtNum(v: Double): String = rx.protocol.Fmt.fixed(v, 4).trimEnd('0').trimEnd('.').ifEmpty { "0" }
private fun fmtAxis(v: Float): String = if (v == kotlin.math.floor(v)) v.toLong().toString() else rx.protocol.Fmt.fixed(v.toDouble(), 2).trimEnd('0').trimEnd('.')

private fun fuelPercentHeat(v: Double): Color {
    val stops = listOf(0.0 to Color(0xFFFFFFFF), 25.0 to Color(0xFFE0F2FE), 50.0 to Color(0xFF06B6D4), 75.0 to Color(0xFF2DD4BF), 100.0 to Color(0xFF16A34A), 125.0 to Color(0xFF84CC16), 150.0 to Color(0xFFEAB308), 175.0 to Color(0xFFEA580C), 200.0 to Color(0xFFDC2626))
    val raw = when {
        v <= stops.first().first -> stops.first().second
        v >= stops.last().first -> stops.last().second
        else -> {
            var res = stops.last().second
            for (i in 0 until stops.size - 1) {
                val (v0, c0) = stops[i]; val (v1, c1) = stops[i + 1]
                if (v in v0..v1) { res = lerp(c0, c1, ((v - v0) / (v1 - v0)).toFloat()); break }
            }
            res
        }
    }
    return lerp(RxColors.card, raw, 0.56f)
}

private fun contrastText(bg: Color): Color {
    val lum = bg.red * 0.299f + bg.green * 0.587f + bg.blue * 0.114f
    return if (lum > 0.52f) Color(0xFF0F172A) else Color.White
}

private fun heat(f: Float): Color {
    val c = when {
        f < 0.5f -> lerp(Color(0xFF2F6BFF), Color(0xFF2BB673), f * 2)
        else -> lerp(Color(0xFF2BB673), Color(0xFFE5484D), (f - 0.5f) * 2)
    }
    return lerp(RxColors.card, c, 0.42f)
}


























@Composable
internal fun TuneVisualChart(tune: Tune, def: TableDef, rev: Int, sel: Sel, onTap: (Int, Int) -> Unit) {
    val rows = tune.rows(def.absId) ?: return
    val rCnt = rows.size
    val cCnt = rows.firstOrNull()?.size ?: return
    fun phys(v: Long) = v.toDouble() * def.gain + def.offset
    var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
    for (r in rows) { for (v in r) { val p = phys(v); if (p < lo) lo = p; if (p > hi) hi = p } }
    val sp = (hi - lo).takeIf { it > 1e-9 } ?: 1.0
    val aR = sel.r1.coerceIn(0, rCnt - 1)
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize().clickable { onTap(aR, (sel.c1 + 1) % cCnt) }) {
        for (r in 0 until rCnt) {
            val p = androidx.compose.ui.graphics.Path()
            for (c in 0 until cCnt) {
                val x = if (cCnt > 1) c.toFloat() / (cCnt - 1) * size.width else size.width * 0.5f
                val y = size.height * (1f - ((phys(rows[r][c]) - lo) / sp).toFloat().coerceIn(0f, 1f))
                if (c == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            drawPath(p, if (r == aR) RxColors.brandInk else RxColors.muted.copy(0.35f), style = Stroke(if (r == aR) 2.5.dp.toPx() else 1.dp.toPx()))
        }
    }
}






































































