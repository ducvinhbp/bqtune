package io.github.xeno_hf.rex.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import io.github.xeno_hf.rex.Tuning
import xb.calui.*
import xb.tune.*

private val GROUP_VI_NAMES: Map<String, Pair<String, String>> = mapOf(
    "Fuel_Cal" to ("Hiệu chỉnh nhiên liệu" to "Fuel Calibration"),
    "Warm_Up_Cal" to ("Bù xăng làm nóng" to "Warm-Up Fuel Comp"),
    "Acc_Fuel" to ("Bù nhiên liệu khi tăng tốc" to "Accel Enrichment"),
    "Target_AFR" to ("Mục tiêu AFR" to "Target AFR"),
    "Closed_Loop_Fuel" to ("Vòng kín cảm biến Oxy" to "Closed-Loop O2"),
    "Dec_Fuel" to ("Giảm ga & Cắt xăng" to "Decel Fuel Cut"),
    "Start_Cal" to ("Hiệu chuẩn khởi động" to "Cranking / Start Cal"),
    "Dec_Fuel_Cut" to ("Ngắt xăng giảm tốc" to "Overrun Fuel Cut"),
    "Inj_Angle" to ("Góc phun xăng" to "Injection Timing"),
    "Transient_Fuel" to ("Điều khiển nhiên liệu tức thời" to "Transient Fuel"),
    "SA_Cal" to ("Góc đánh lửa" to "Ignition Spark Angle"),
    "RPM_Limiter" to ("Giới hạn vòng tua" to "RPM Limiter"),
    "Idle_Settings" to ("Cài đặt cầm chừng" to "Idle Control"),
    "P_Atm_Cal" to ("Bù áp suất khí quyển" to "Baro Pressure Comp"),
    "Gear_Settings" to ("Tỷ số truyền & Cấp số" to "Gear Ratio Settings"),
    "QS_Settings" to ("Sang số nhanh" to "Quick Shifter"),
    "Engine_Brake" to ("Phanh động cơ" to "Engine Brake"),
    "TCS_Cal" to ("Kiểm soát lực kéo" to "Traction Control (TCS)"),
    "Launch_Control" to ("Hỗ trợ xuất phát" to "Launch Control"),
    "Pit_Limiter" to ("Giới hạn tốc độ Pit" to "Pit Lane Limiter"),
    "Dual_Injection" to ("Kim phun kép" to "Dual Injector"),
    "NOS_Settings" to ("Cài đặt NOS" to "NOS Control"),
    "BackFire" to ("Hiệu ứng nổ pô" to "Backfire / Pops & Bangs"),
    "Sys_Cal" to ("Cấu hình hệ thống" to "System Config"),
    "Diag_Cal" to ("Chẩn đoán & Cảm biến" to "Sensor Diagnostics"),
    "Rollover_Switch" to ("Cảm biến góc nghiêng" to "Bank Angle / Rollover"),
    "E_suspension" to ("Phuộc điện tử" to "E-Suspension"),
    "APP_Adjust" to ("Tay ga điện tử" to "Throttle-by-Wire (APP)"),
    "Mode_Adjust" to ("Chế độ lái" to "Riding Modes"),
    "Turbo_Cal" to ("Điều khiển Turbo" to "Turbo Control"),
    "VIM_Settings" to ("Biến thiên cổ hút" to "Variable Intake (VIM)"),
    "Wheelie_Cal" to ("Chống bốc đầu" to "Wheelie Control"),
    "Realtime_Power" to ("Công suất thời gian thực" to "Realtime Power"),
    "R_Button_Settings" to ("Nút bấm chức năng" to "Function Buttons"),
    "EXUP_Settings" to ("Van pô biến thiên" to "EXUP Exhaust Valve"),
    "FuelPress_Comp" to ("Bù áp suất xăng" to "Fuel Pressure Comp")
)

internal fun viGroupLabel(raw: String): String = 
    GROUP_VI_NAMES.entries.firstOrNull { it.key.equals(raw, true) }?.value?.let { if (Strings.lang == Strings.Lang.VI) it.first else it.second } ?: raw
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun FeatureTreeMenu(work: Tuning.Work, lang: String, onPick: (CalItems.Item) -> Unit) {
    val tune = work.tune
    val allG = remember(lang) { TableList.groups(tune, work.opened.labels, lang, false, "") { it.absId !in work.unreadable } }
    var l2GroupTitle by remember { mutableStateOf<String?>(null) }
    var previewId by remember { mutableStateOf<Int?>(null) }
    var l3Id by remember { mutableStateOf<Int?>(null) }
    var isOpen by remember { mutableStateOf(true) }

    l3Id?.let { tid -> TablesEditor(work = work, item = null, onBack = { l3Id = null }, ids = listOf(tid)); return }
    l2GroupTitle?.let { gTitle ->
        val grp = allG.firstOrNull { it.title.equals(gTitle, true) }
        val gTables = grp?.tables?.map { it.def }.orEmpty()
        val isClosedLoop = gTitle.equals("Closed_Loop_Fuel", true)
        val curId = previewId ?: gTables.firstOrNull()?.absId
        val viTitle = viGroupLabel(gTitle)
        Column(Modifier.fillMaxSize().padding(10.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { l2GroupTitle = null; previewId = null }) { Text("‹ $viTitle ($gTitle)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = RxColors.brandInk) }
                Spacer(Modifier.weight(1f))
                val isVi2 = Strings.lang == Strings.Lang.VI; Text(if (isVi2) "Chạm 1 lần xem trước · Chạm đúp mở toàn màn hình" else "Tap to preview · Double-tap for full screen", fontSize = 11.sp, color = RxColors.muted)
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight().background(RxColors.card, RoundedCornerShape(10.dp)).border(1.dp, RxColors.line, RoundedCornerShape(10.dp)).verticalScroll(rememberScrollState()).padding(8.dp)) {
                    Row(Modifier.fillMaxWidth().clickable { isOpen = !isOpen }.padding(vertical = 6.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (isOpen) "▼" else "▶", color = RxColors.brandInk, fontSize = 11.sp, modifier = Modifier.width(16.dp))
                        Text(viTitle, color = RxColors.text, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (isOpen) {
                        gTables.forEachIndexed { idx, d ->
                            val isSel = d.absId == curId
                            val isLastItem = (idx == gTables.lastIndex) && !isClosedLoop
                            val desc = work.opened.labels.shortName(d.absId, lang)?.takeIf { it != d.name } ?: ""
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(if (isSel) RxColors.brand.copy(0.16f) else Color.Transparent).combinedClickable(onClick = { previewId = d.absId }, onDoubleClick = { l3Id = d.absId }).padding(start = 12.dp, top = 5.dp, bottom = 5.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (isLastItem) "└─" else "├─", color = RxColors.line, fontSize = 11.sp, modifier = Modifier.width(18.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(d.name, color = if (isSel) RxColors.brandInk else RxColors.text, fontSize = 12.5.sp, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (desc.isNotBlank()) Text(desc, color = RxColors.muted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (isClosedLoop) {
                            val clearItem = CalItems.Item("CalItem_ClearLearn", CalItems.Group.Vehicle, CalItems.Page.ClearLearn, CalItems.CLEAR_LEARN_TABLES)
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Color(0xFFDC2626).copy(0.10f)).clickable { onPick(clearItem) }.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("└─", color = RxColors.line, fontSize = 11.sp, modifier = Modifier.width(18.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(if (Strings.lang == Strings.Lang.VI) "Xóa giá trị tự học ECU" else "Clear ECU Learned Values", color = Color(0xFFDC2626), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    Text(if (Strings.lang == Strings.Lang.VI) "Reset bộ nhớ tự học vòng kín (Clear Learn)" else "Reset closed-loop fuel trim memory", color = RxColors.muted, fontSize = 10.5.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                Box(Modifier.weight(2f).fillMaxHeight().background(RxColors.card, RoundedCornerShape(10.dp)).border(1.dp, RxColors.line, RoundedCornerShape(10.dp)).padding(8.dp)) {
                    val pDef = curId?.let { tune.definition(it) }
                    if (pDef != null && tune.rows(pDef.absId) != null) {
                        Column(Modifier.fillMaxSize()) {
                            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (Strings.lang == Strings.Lang.VI) "Xem trước: ${pDef.name}" else "Preview: ${pDef.name}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = RxColors.brandInk, modifier = Modifier.weight(1f))
                                OutlinedButton(onClick = { l3Id = pDef.absId }) { Text(if (Strings.lang == Strings.Lang.VI) "Toàn màn hình" else "Full Screen", fontSize = 11.sp) }
                            }
                            Box(Modifier.weight(1f).fillMaxWidth()) { TablesEditor(work = work, item = null, onBack = null, ids = listOf(pDef.absId)) }
                        }
                    } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(if (Strings.lang == Strings.Lang.VI) "Chọn một bảng bên trái để xem trước" else "Select a table on the left to preview", color = RxColors.muted, fontSize = 13.sp) }
                }
            }
        }; return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (grp in allG) {
                val viName = viGroupLabel(grp.title)
                val count = grp.tables.size + (if (grp.title.equals("Closed_Loop_Fuel", true)) 1 else 0)
                Column(Modifier.width(156.dp).background(RxColors.card, RoundedCornerShape(10.dp)).border(1.dp, RxColors.line, RoundedCornerShape(10.dp)).clickable { l2GroupTitle = grp.title; previewId = grp.tables.firstOrNull()?.def?.absId; isOpen = true }.padding(12.dp)) {
                    Text(viName, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = RxColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(grp.title, fontSize = 10.5.sp, color = RxColors.brandInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(3.dp))
                    Text(if (Strings.lang == Strings.Lang.VI) "$count chức năng" else "$count functions", fontSize = 11.sp, color = RxColors.muted)
                }
            }
            val tpsItem = CalItems.Item("CalItem_TPSLearn", CalItems.Group.Vehicle, CalItems.Page.TpsLearn, emptyList())
            Column(Modifier.width(156.dp).background(RxColors.brand.copy(0.12f), RoundedCornerShape(10.dp)).border(1.dp, RxColors.brand, RoundedCornerShape(10.dp)).clickable { onPick(tpsItem) }.padding(12.dp)) {
                Text(if (Strings.lang == Strings.Lang.VI) "Học vị trí bướm ga" else "TPS Learn", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = RxColors.brandInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("TPS Learn", fontSize = 10.5.sp, color = RxColors.brandInk, maxLines = 1)
                Spacer(Modifier.height(3.dp))
                Text(if (Strings.lang == Strings.Lang.VI) "Hiệu chuẩn cảm biến" else "Sensor Calibration", fontSize = 11.sp, color = RxColors.muted)
            }
        }
    }
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StandardCalMenu(work: Tuning.Work, host: xb.calui.CalHost, onPick: (CalItems.Item) -> Unit) {
    val lang = when (Strings.lang) { Strings.Lang.VI -> "vi-VN"; Strings.Lang.ZH_HANT -> "zh-TW"; Strings.Lang.ZH_HANS -> "zh-CN"; Strings.Lang.JA -> "ja-JP"; else -> "en-US" }
    val items = remember(work) { CalItems.items(work.session.node, work.tune.file.modelId, work.tune.file.tableId.trim()) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp)) {
        for (g in CalItems.Group.entries) {
            val inGroup = items.filter { it.group == g }
            if (inGroup.isEmpty()) continue
            Text(CalItems.name(g.key, lang), color = RxColors.brand, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (it in inGroup) {
                    val ready = host.usable(it)
                    val shape = RoundedCornerShape(10.dp)
                    Column(
                        Modifier.width(118.dp).background(RxColors.card, shape).border(1.dp, RxColors.line, shape)
                            .clickable(enabled = ready) { onPick(it) }.padding(10.dp),
                    ) {
                        Text(CalItems.name(it.key, lang), fontSize = 13.sp, color = if (ready) RxColors.text else RxColors.muted, maxLines = 2, lineHeight = 17.sp)
                    }
                }
            }
        }
    }
}









