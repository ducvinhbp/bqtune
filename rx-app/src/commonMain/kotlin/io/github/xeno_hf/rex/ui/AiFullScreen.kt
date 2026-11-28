package io.github.xeno_hf.rex.ui
import androidx.compose.foundation.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color; import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.*; import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch
import rx.defs.Loga
import rx.session.Recorder
import kotlin.math.abs

@Composable
fun AiDiagnosisFullScreen(logName: String, loga: Loga, isVi: Boolean, aiLoading: Boolean, aiText: String, bikeSpec: String, onBikeSpec: (String) -> Unit, customSpec: String, onCustomSpec: (String) -> Unit, onReanalyze: () -> Unit, onClose: () -> Unit) {
    val repo = LocalRepo.current; val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val rev by repo.tuning.revision.collectAsState()
    var step2 by remember { mutableStateOf(false) }
    var appliedKeys by remember(aiText) { mutableStateOf(setOf<String>()) }; val tables = remember(loga, rev, aiText, appliedKeys) { buildAllTableProposals(loga, repo.tuning.previewTune(), aiText) }
    val valColor = if (RxColors.bg.luminance() > 0.5f) Color(0xFF111827) else Color.White; val isLight = RxColors.bg.luminance() > 0.5f; val axisBg = RxColors.brand.copy(alpha = 0.16f); var confirmProp by remember { mutableStateOf<TableGridProposal?>(null) }

    Column(Modifier.fillMaxSize().background(RxColors.bg).pointerInput(Unit) { detectTapGestures { focusManager.clearFocus(); keyboard?.hide() } }.padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { focusManager.clearFocus(); keyboard?.hide(); if (step2) step2 = false else { appliedKeys = emptySet(); onClose() } }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), modifier = Modifier.height(36.dp)) { Text(if (isVi) "‹ Quay lại" else "‹ Back", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
            Text(if (isVi) "AI Chẩn Đoán · $logName" else "AI Diagnosis · $logName", fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Button(onClick = { focusManager.clearFocus(); keyboard?.hide(); appliedKeys = emptySet(); step2 = true; onReanalyze() }, enabled = !aiLoading, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp), modifier = Modifier.height(36.dp)) { Text(if (aiLoading) (if (isVi) "Đang gửi..." else "Sending...") else "Send", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!step2) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Stock / Xe Zin", "Exhaust+Fuel / Pô xăng lửa", "Big Bore / Trái lớn").forEach { sp -> FilterChip(selected = bikeSpec == sp, onClick = { focusManager.clearFocus(); keyboard?.hide(); onBikeSpec(sp) }, label = { Text(sp, fontSize = 11.5.sp) }) } }
                        val specParts = remember(customSpec) { val p = customSpec.split("|"); List(16) { idx -> p.getOrElse(idx) { "" } } }
                        fun spAt(idx: Int): String = specParts.getOrElse(idx) { "" }
                        fun updateSpec(idx: Int, v: String) { val next = specParts.toMutableList(); next[idx] = v.replace("|", " "); onCustomSpec(next.joinToString("|")) }
                        fun calcDur(a: String, b: String): String { val va = a.trim().replace(',', '.').toDoubleOrNull(); val vb = b.trim().replace(',', '.').toDoubleOrNull(); return if (va != null && vb != null) "${Recorder.fmt(va + vb + 180.0, 1)}°" else "—" }
                        val isRacingCam = spAt(6) == "1"
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = spAt(0), onValueChange = { updateSpec(0, it) }, singleLine = true, label = { Text(if (isVi) "Dòng xe" else "Bike Model", fontSize = 11.sp) }, placeholder = { Text("Exciter 155", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = spAt(1), onValueChange = { updateSpec(1, it) }, singleLine = true, label = { Text(if (isVi) "Trái (mm)" else "Bore (mm)", fontSize = 11.sp) }, placeholder = { Text("62mm", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = spAt(2), onValueChange = { updateSpec(2, it) }, singleLine = true, label = { Text(if (isVi) "Tỷ số nén tĩnh" else "Static Comp. Ratio", fontSize = 11.sp) }, placeholder = { Text("12.7:1", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = spAt(3), onValueChange = { updateSpec(3, it) }, singleLine = true, label = { Text(if (isVi) "Họng xăng" else "Throttle Body", fontSize = 11.sp) }, placeholder = { Text("34mm", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = spAt(4), onValueChange = { updateSpec(4, it) }, singleLine = true, label = { Text(if (isVi) "Kim phun (cc)" else "Injector (cc)", fontSize = 11.sp) }, placeholder = { Text("240cc", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = spAt(5), onValueChange = { updateSpec(5, it) }, singleLine = true, label = { Text(if (isVi) "Cấu hình Pô" else "Exhaust", fontSize = 11.sp) }, placeholder = { Text("Pô móc / Back pressure", fontSize = 11.sp) }, modifier = Modifier.weight(1f))
                            }
                            Column(Modifier.fillMaxWidth().background(RxColors.card, RoundedCornerShape(10.dp)).border(1.dp, RxColors.line, RoundedCornerShape(10.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(if (isVi) "Thông số Trục Cam:" else "Camshaft Specs:", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RxColors.brandInk, modifier = Modifier.weight(1f))
                                    FilterChip(selected = !isRacingCam, onClick = { focusManager.clearFocus(); keyboard?.hide(); updateSpec(6, "0") }, label = { Text(if (isVi) "Cam Zin" else "Stock Cam", fontSize = 11.sp) }, modifier = Modifier.height(28.dp))
                                    FilterChip(selected = isRacingCam, onClick = { focusManager.clearFocus(); keyboard?.hide(); updateSpec(6, "1") }, label = { Text(if (isVi) "Cam Độ" else "Racing Cam", fontSize = 11.sp) }, modifier = Modifier.height(28.dp))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("Exhaust", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = RxColors.muted)
                                        OutlinedTextField(value = spAt(7), onValueChange = { updateSpec(7, it) }, singleLine = true, label = { Text("EVO (°)", fontSize = 10.sp) }, placeholder = { Text("45", fontSize = 10.sp) }, modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = spAt(8), onValueChange = { updateSpec(8, it) }, singleLine = true, label = { Text("EVC (°)", fontSize = 10.sp) }, placeholder = { Text("15", fontSize = 10.sp) }, modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = spAt(9), onValueChange = { updateSpec(9, it) }, singleLine = true, label = { Text("Lift Ex (mm)", fontSize = 10.sp) }, placeholder = { Text("7.8", fontSize = 10.sp) }, modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = calcDur(spAt(7), spAt(8)), onValueChange = {}, readOnly = true, singleLine = true, label = { Text("Duration", fontSize = 10.sp) }, modifier = Modifier.fillMaxWidth())
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("IN Low", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = RxColors.muted)
                                        OutlinedTextField(value = spAt(10), onValueChange = { updateSpec(10, it) }, singleLine = true, label = { Text("IVO Low (°)", fontSize = 10.sp) }, placeholder = { Text("12", fontSize = 10.sp) }, modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = spAt(11), onValueChange = { updateSpec(11, it) }, singleLine = true, label = { Text("IVC Low (°)", fontSize = 10.sp) }, placeholder = { Text("38", fontSize = 10.sp) }, modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = spAt(12), onValueChange = { updateSpec(12, it) }, singleLine = true, label = { Text("Lift IN Low", fontSize = 10.sp) }, placeholder = { Text("6.5", fontSize = 10.sp) }, modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = calcDur(spAt(10), spAt(11)), onValueChange = {}, readOnly = true, singleLine = true, label = { Text("Duration", fontSize = 10.sp) }, modifier = Modifier.fillMaxWidth())
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("IN Vva", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = RxColors.muted)
                                        OutlinedTextField(value = spAt(13), onValueChange = { updateSpec(13, it) }, singleLine = true, label = { Text("IVO Vva (°)", fontSize = 10.sp) }, placeholder = { Text("22", fontSize = 10.sp) }, modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = spAt(14), onValueChange = { updateSpec(14, it) }, singleLine = true, label = { Text("IVC Vva (°)", fontSize = 10.sp) }, placeholder = { Text("48", fontSize = 10.sp) }, modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = spAt(15), onValueChange = { updateSpec(15, it) }, singleLine = true, label = { Text("Lift IN Vva", fontSize = 10.sp) }, placeholder = { Text("8.2", fontSize = 10.sp) }, modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = calcDur(spAt(13), spAt(14)), onValueChange = {}, readOnly = true, singleLine = true, label = { Text("Duration", fontSize = 10.sp) }, modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (aiLoading) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(if (isVi) "AI đang phân tích dữ liệu log & 5 bảng ECU..." else "AI analyzing log & 5 ECU tables...", fontSize = 12.sp, color = RxColors.muted)
                        }
                    }
                }
                if (aiText.isNotEmpty()) {
                    item {
                        Column(Modifier.fillMaxWidth().wrapContentHeight().background(RxColors.card, RoundedCornerShape(10.dp)).border(1.dp, RxColors.line, RoundedCornerShape(10.dp)).padding(14.dp)) {
                            val styledAi = remember(aiText, valColor) { buildAnnotatedString { var secNo = 0; aiText.lines().filterNot { it.contains("[AI_DATA]", ignoreCase = true) }.map { it.trim().replace(Regex("^#+\\s*"), "").replace("**", "") }.filter { it.isNotEmpty() }.forEachIndexed { idx, rawLine -> val numMatch = Regex("""^(\d+)[\.\)\-:]\s*(.*)$""").find(rawLine); val isHeader = numMatch != null; if (idx > 0) append(if (isHeader) "\n\n" else "\n"); val line = if (numMatch != null) { secNo++; "$secNo. ${numMatch.groupValues.getOrElse(2) { "" }.trim()}" } else rawLine; withStyle(SpanStyle(color = if (isHeader) RxColors.brandInk else valColor, fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal)) { append(line) } } } }
                            Text(styledAi, fontSize = 14.sp, lineHeight = 22.sp, modifier = Modifier.fillMaxWidth().wrapContentHeight())
                        }
                    }
                    if (!aiLoading) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                HorizontalDivider(color = RxColors.line)
                                Text(if (isVi) "5 Bảng Đề Xuất Hiệu Chỉnh (Ô tô màu: Giá trị gốc → Giá trị mới):" else "5 Proposed Calibration Tables (Highlighted: Old → New):", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = RxColors.brandInk)
                            }
                        }
                        val orderedTables = tables.sortedByDescending { if (it.active && it.changedCells.isNotEmpty()) 2 else if (it.active) 1 else 0 }
                        items(orderedTables, key = { it.key }) { prop ->
                            val isDone = prop.key in appliedKeys
                            Column(Modifier.fillMaxWidth().background(RxColors.card, RoundedCornerShape(10.dp)).border(1.dp, RxColors.line, RoundedCornerShape(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("${prop.titleVi} (${prop.unit})", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = valColor)
                                        Text(if (isVi) prop.noteVi else prop.noteEn, fontSize = 11.sp, color = if (prop.active) RxColors.muted else RxColors.warn)
                                    }
                                    if (prop.active && prop.changedCells.isNotEmpty() && !isDone) {
                                        Button(onClick = { confirmProp = prop }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.height(32.dp)) { Text(if (isVi) "✓ Áp dụng (${prop.changedCells.size} ô)" else "✓ Apply (${prop.changedCells.size})", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                    }
                                }
                                if (isDone) Text(if (isVi) "✔ Đã áp dụng thành công vào bảng!" else "✔ Successfully applied to table!", fontSize = 11.5.sp, color = RxColors.accent, fontWeight = FontWeight.Bold)
                                if (prop.active) {
                                    val cw = 64.dp; val ch = 28.dp; val headW = 52.dp
                                    Box(Modifier.horizontalScroll(rememberScrollState()).border(0.5.dp, RxColors.line)) {
                                        Column {
                                            Row {
                                                Box(Modifier.size(headW, ch).background(axisBg).border(0.5.dp, RxColors.line), contentAlignment = Alignment.Center) {
                                                    if (prop.cornerLabel.isNotEmpty()) Text(prop.cornerLabel, fontSize = 9.5.sp, color = RxColors.brand, fontWeight = FontWeight.Bold, maxLines = 1)
                                                }
                                                for (x in prop.xValues.indices) {
                                                    val xv = prop.xValues[x]
                                                    val xStr = if (abs(xv - xv.toInt()) < 0.05f) xv.toInt().toString() else Recorder.fmt(xv.toDouble(), 1)
                                                    Box(Modifier.size(cw, ch).background(axisBg).border(0.5.dp, RxColors.line), contentAlignment = Alignment.Center) {
                                                        Text(xStr, fontSize = 9.5.sp, color = if (isLight) valColor else RxColors.muted, fontWeight = if (isLight) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                                                    }
                                                }
                                            }
                                            for (y in prop.yValues.indices) {
                                                Row {
                                                    val yStr = if (prop.hasYAxis) {
                                                        val yv = prop.yValues[y]
                                                        if (abs(yv - yv.toInt()) < 0.05f) "${yv.toInt()}" else Recorder.fmt(yv.toDouble(), 1)
                                                    } else prop.unit
                                                    Box(Modifier.size(headW, ch).background(axisBg).border(0.5.dp, RxColors.line), contentAlignment = Alignment.Center) {
                                                        Text(yStr, fontSize = 9.5.sp, color = if (isLight) valColor else RxColors.muted, fontWeight = if (isLight) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
                                                    }
                                                    for (x in prop.xValues.indices) {
                                                        val rawD = prop.deltaGrid[y][x]; val wasApplied = isDone && abs(rawD) > 0.05; val d = if (isDone) 0.0 else rawD; val chg = abs(d) > 0.05
                                                        val cellBg = when { wasApplied -> RxColors.bg; d > 0.05 -> Color(0xFF16A34A).copy(alpha = 0.22f); d < -0.05 -> Color(0xFFEA580C).copy(alpha = 0.22f); else -> RxColors.bg }
                                                        val cellFg = if (wasApplied) (if (isLight) Color(0xFF0284C7) else Color(0xFF38BDF8)) else RxColors.text
                                                        val txt = if (chg) "${Recorder.fmt(prop.currentGrid[y][x], 1)}→${Recorder.fmt(prop.proposedGrid[y][x], 1)}" else Recorder.fmt(prop.currentGrid[y][x], 1)
                                                        Box(Modifier.size(cw, ch).background(cellBg).border(0.5.dp, RxColors.line), contentAlignment = Alignment.Center) {
                                                            Text(txt, fontSize = if (chg) 9.sp else 10.sp, fontWeight = if (chg || wasApplied || isLight) FontWeight.Bold else FontWeight.Normal, color = cellFg, maxLines = 1)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        confirmProp?.let { p ->
            AlertDialog(onDismissRequest = { confirmProp = null }, containerColor = RxColors.card, title = { Text(if (isVi) "Xác nhận áp dụng ${p.titleVi}?" else "Confirm ${p.titleEn} Update?", fontWeight = FontWeight.Bold) }, text = { Text(if (isVi) "Ghi đè ${p.changedCells.size} ô đã tô màu (Giá trị gốc → Giá trị mới) vào bảng này?" else "Overwrite ${p.changedCells.size} highlighted cells (Old → New) in this table?") }, confirmButton = { Button(onClick = { val t = repo.tuning.previewTune(); if (t != null) { runCatching { t.setValues(p.tableId, p.changedCells); repo.tuning.edited(p.tableId); if (repo.tuning.work != null) scope.launch { runCatching { repo.tuning.writeTable(p.tableId) } }; appliedKeys += p.key } }; confirmProp = null }) { Text(if (isVi) "Xác nhận" else "Confirm") } }, dismissButton = { TextButton(onClick = { confirmProp = null }) { Text(if (isVi) "Hủy" else "Cancel") } })
        }
    }
}


















