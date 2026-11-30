package io.github.xeno_hf.rex.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import io.github.xeno_hf.rex.Tuning
import kotlinx.coroutines.*
import rx.session.Recorder
import xb.tune.*
import kotlin.math.*

@Composable
internal fun AiSmartAutoTuneScreen(work: Tuning.Work) {
    val repo = LocalRepo.current; val scope = rememberCoroutineScope(); val isVi = Strings.lang == Strings.Lang.VI; val isLight = RxColors.bg.luminance() > 0.5f
    var running by remember { mutableStateOf(false) }; var reviewMode by remember { mutableStateOf(false) }; var sessionStartTime by remember { mutableStateOf(0L) }; var elapsedTime by remember { mutableStateOf(0L) }
    var useGpr by remember { mutableStateOf(true) }; var autoApply by remember { mutableStateOf(false) }; var lockTuned by remember { mutableStateOf(false) }; var afrMapIdx by remember { mutableStateOf(0) }; var gearIdx by remember { mutableStateOf(0) }; var tempCompMode by remember { mutableStateOf(0) }; var accFuelMode by remember { mutableStateOf(0) }
    var statusMsg by remember { mutableStateOf("") }; var openSheet by remember { mutableStateOf<Int?>(null) }; var showDetail by remember { mutableStateOf(false) }; var writeState by remember(openSheet) { mutableStateOf(0) }; var writeSeq by remember { mutableStateOf(0) }
    LaunchedEffect(writeState, writeSeq) { if (writeState != 0) { delay(2000L); writeState = 0 } }
    var atRunning by remember { mutableStateOf(false) }; var atPulse by remember { mutableStateOf(0) }
    LaunchedEffect(atPulse) { if (atPulse > 0) { atRunning = true; delay(120L); atRunning = false } }

    LaunchedEffect(running) {
        if (running) {
            sessionStartTime = kotlinx.datetime.Clock.System.now().toEpochMilliseconds() - elapsedTime
            while (running) {
                elapsedTime = kotlinx.datetime.Clock.System.now().toEpochMilliseconds() - sessionStartTime
                delay(200L)
            }
        }
    }
    var accLastFireMs by remember { mutableStateOf(0L) }; var lastAutoWriteMs by remember { mutableStateOf(0L) }; var hotBaseOffset by remember { mutableStateOf(0.0) }; var hotBaseCount by remember { mutableStateOf(0) }; var okO2 by remember { mutableStateOf(false) }; var okTemp by remember { mutableStateOf(false) }; var okRpm by remember { mutableStateOf(false) }; var okTps by remember { mutableStateOf(false) }; var okSteady by remember { mutableStateOf(false) }
    var monKeys by remember { mutableStateOf((repo.platform.kv.getString("ai_at_mon", null)?.split(",")?.takeIf { it.size == 7 }?.map { if (it == "TPS") "TPS_Percent" else it }) ?: listOf("RPM", "TPS_Percent", "WBO2", "AFR_Target", "T_Eng", "SA", "GearNum")) }; var pickMonSlot by remember { mutableStateOf<Int?>(null) }

    val tune = work.tune
    val sheetConfigs = listOf(
        Triple("CalItem_TagAFR", listOf(54), if (isVi) "Bảng AFR mục tiêu (Target AFR)" else "Target AFR Table"),
        Triple("CalItem_FuelAdj", listOf(4), if (isVi) "Bảng xăng chính (Main Fuel %)" else "Main Fuel Table (%)"),
        Triple(if (accFuelMode == 1) "CalItem_FuelAccAdj" else if (accFuelMode == 2) "CalItem_FuelAccPeriod" else "CalItem_FuelAcc", listOf(if (accFuelMode == 1) 148 else if (accFuelMode == 2) 149 else 21), "Acc Fuel"),
        Triple("CalItem_Spark", listOf(74), if (isVi) "Góc lửa an toàn (Spark Angle °)" else "Safe Spark Angle (°)"),
        Triple(if (tempCompMode == 1) "CalItem_TempCompIdle" else if (tempCompMode == 2) "CalItem_TempCompRun" else "CalItem_TempComp", listOf(if (tempCompMode == 1) 3 else if (tempCompMode == 2) 2 else 41), "Temp Comp"),
        Triple("CalItem_APFuel", listOf(1), if (isVi) "Bảng xăng AP / MAP" else "AP / MAP Fuel Table"),
        Triple("CalItem_GearFuel_${gearIdx + 1}", listOf(926 + gearIdx), "Gear Fuel")
    )
    val activeIdx = openSheet ?: 1
    val (curKey, curCands, curLabel) = sheetConfigs[activeIdx]
    val tableId = remember(tune, activeIdx, gearIdx, tempCompMode, accFuelMode) { resolveRealTableId(tune, curKey, curCands) }
    val rev by repo.tuning.revision.collectAsState(); val def = remember(tune, tableId) { tune.definition(tableId) }; val rows = remember(tune, tableId, rev) { tune.rows(tableId) }
    val nx = remember(def, rows) { if (def != null && rows != null) minOf(tune.effectiveColumns(def), def.storedColumns, rows.firstOrNull()?.size ?: 0) else 11 }
    val ny = remember(def, rows) { if (def != null && rows != null) minOf(tune.effectiveRows(def), def.storedRows, rows.size) else 14 }
    val ax = remember(tune, def) { def?.let { (tune.axisX(it) as? AxisLookup.Found)?.axis } }; val ay = remember(tune, def) { def?.let { (tune.axisY(it) as? AxisLookup.Found)?.axis } }
    val xVals = remember(tableId, rev, nx, ax) { ax?.values?.copyOf(nx) ?: FloatArray(nx) { it * 10f } }; val yVals = remember(tableId, rev, ny, ay) { ay?.values?.copyOf(ny) ?: FloatArray(ny) { 1000f + it * 500f } }
    val xIsRpm = remember(ax, def, xVals) { (ax?.name ?: def?.scaleX ?: "").contains("RPM", true) || (xVals.maxOrNull() ?: 0f) > 500f }; val yIsGear = remember(ay, def, yVals) { (ay?.name ?: def?.scaleY ?: "").contains("Gear", true) || (ny in 5..8 && (yVals.maxOrNull() ?: 0f) <= 7f) }
    var showAfrMap by remember { mutableStateOf(false) }; var showCross by remember { mutableStateOf(repo.platform.kv.getString("show_crosshair", "1") != "0") }; var smoothTrack by remember { mutableStateOf(repo.platform.kv.getString("smooth_track", "1") != "0") }; var selCells by remember(activeIdx) { mutableStateOf(emptySet<Pair<Int, Int>>()) }; var lockedCells by remember(activeIdx) { mutableStateOf(emptySet<Pair<Int, Int>>()) }; var touchSeq by remember(activeIdx, gearIdx, tempCompMode, accFuelMode) { mutableStateOf(0) }; var showSetDialog by remember { mutableStateOf(false) }
    val hitCounts = remember(nx, ny, activeIdx, gearIdx, tempCompMode, accFuelMode) { Array(ny) { DoubleArray(nx) } }
    val sumTrim = remember(nx, ny, activeIdx, gearIdx, tempCompMode, accFuelMode) { Array(ny) { DoubleArray(nx) } }
    val sumAfr = remember(nx, ny, activeIdx, gearIdx, tempCompMode, accFuelMode) { Array(ny) { DoubleArray(nx) } }
    val gprTrim = remember(nx, ny, activeIdx, gearIdx, tempCompMode, accFuelMode) { Array(ny) { DoubleArray(nx) } }
    var sampleTick by remember { mutableStateOf(0) }; var validSamples by remember(activeIdx, gearIdx, tempCompMode, accFuelMode) { mutableStateOf(0) }; var rejectedSamples by remember(activeIdx, gearIdx, tempCompMode, accFuelMode) { mutableStateOf(0) }

    fun disableEcuAutoLoops() {
        val lockIds = listOfNotNull(14, 60, 1059, xb.link.Learning.proAt(rx.protocol.EcuPlatform.ofNode(work.session.node)))
        val off = mutableListOf<Int>()
        for (id in lockIds) {
            val d = work.tune.definition(id); val r = work.tune.rows(id)
            if (d != null && !r.isNullOrEmpty() && r[0].isNotEmpty() && r[0][0] != 0L) {
                runCatching {
                    work.tune.setValues(id, mapOf(Cell(0, 0) to 0.0))
                    repo.tuning.edited(id)
                    scope.launch { runCatching { repo.tuning.writeTable(id) } }
                    off.add(id)
                }
            }
        }
        statusMsg = if (off.isNotEmpty()) (if (isVi) "🔒 Khóa chéo: Đã tắt vòng kín ECU (#${off.joinToString(", #")})" else "🔒 Interlock: Disabled ECU loops (#${off.joinToString(", #")})") else (if (isVi) "🔒 Khóa chéo an toàn: Auto-Tune & O2 CL gốc đang tắt" else "🔒 Interlock OK: Stock Auto-Tune & O2 CL are OFF")
    }

    fun recomputeGpr() {
        val snapNy = ny; val snapNx = nx
        val snapHitCounts = Array(snapNy) { y -> hitCounts[y].copyOf() }
        val snapSumTrim = Array(snapNy) { y -> sumTrim[y].copyOf() }
        val snapXVals = xVals.copyOf()
        val snapYVals = yVals.copyOf()
        val snapXIsRpm = xIsRpm
        val snapUseGpr = useGpr
        val snapActiveIdx = activeIdx

        scope.launch(Dispatchers.Default) {
            val lim = if (snapActiveIdx == 0) 1.2 else 12.0
            val step = if (snapActiveIdx == 0) 10.0 else 2.0
            val rArr = if (snapXIsRpm) snapXVals else snapYVals
            val tArr = if (snapXIsRpm) snapYVals else snapXVals
            val rpmSpan = ((rArr.maxOrNull() ?: 10000f) - (rArr.minOrNull() ?: 1000f)).coerceAtLeast(1000f)
            val tpsSpan = ((tArr.maxOrNull() ?: 100f) - (tArr.minOrNull() ?: 0f)).coerceAtLeast(10f)
            val sR2 = 2.0 * (rpmSpan / max(snapNx.toFloat(), 1f) * 1.5).pow(2.0)
            val sT2 = 2.0 * (tpsSpan / max(snapNy.toFloat(), 1f) * 1.5).pow(2.0)
            val nodes = mutableListOf<Triple<Float, Float, Double>>()

            for (y in 0 until snapNy) {
                for (x in 0 until snapNx) {
                    if (snapHitCounts[y][x] >= 1.5) {
                        nodes.add(Triple(
                            if (snapXIsRpm) snapXVals[x] else snapYVals[y],
                            if (snapXIsRpm) snapYVals[y] else snapXVals[x],
                            snapSumTrim[y][x].coerceIn(-lim, lim)
                        ))
                    }
                }
            }
            val newTrim = Array(snapNy) { DoubleArray(snapNx) }

            for (y in 0 until snapNy) {
                for (x in 0 until snapNx) {
                    if (!snapUseGpr || nodes.isEmpty() || snapNy == 1) {
                        newTrim[y][x] = if (snapHitCounts[y][x] >= 1.5) round(snapSumTrim[y][x].coerceIn(-lim, lim) * step) / step else 0.0
                    } else {
                        val r0 = if (snapXIsRpm) snapXVals[x] else snapYVals[y]
                        val t0 = if (snapXIsRpm) snapYVals[y] else snapXVals[x]
                        var wSum = 0.0; var vSum = 0.0
                        for ((ri, ti, vi) in nodes) {
                            val k = exp(-((r0 - ri) * (r0 - ri)) / sR2 - ((t0 - ti) * (t0 - ti)) / sT2)
                            if (k > 0.02) { wSum += k; vSum += k * vi }
                        }
                        newTrim[y][x] = if (wSum > 0.05) round((vSum / wSum).coerceIn(-lim, lim) * step) / step else 0.0
                    }
                }
            }
            withContext(Dispatchers.Main) {
                if (snapActiveIdx == activeIdx && snapNy == gprTrim.size && snapNx == (gprTrim.firstOrNull()?.size ?: 0)) {
                    for (y in 0 until snapNy) for (x in 0 until snapNx) gprTrim[y][x] = newTrim[y][x]
                    sampleTick++
                }
            }
        }
    }

    LaunchedEffect(running, autoApply, activeIdx, gearIdx, tempCompMode, accFuelMode) {
        while (running && autoApply) {
            delay(3000L)
            if (running && autoApply) {
                val curDef = tune.definition(tableId) ?: continue
                val curRows = tune.rows(tableId) ?: continue
                val curNx = minOf(tune.effectiveColumns(curDef), curDef.storedColumns, curRows.firstOrNull()?.size ?: 0)
                val curNy = minOf(tune.effectiveRows(curDef), curDef.storedRows, curRows.size)
                val minStep = if (activeIdx == 0) 0.1 else 0.5
                val directEdits = LinkedHashMap<Cell, Double>()
                for (yy in 0 until curNy) for (xx in 0 until curNx) {
                    val d = gprTrim[yy][xx]
                    if (((yy to xx) !in lockedCells) && hitCounts[yy][xx] >= 4.0 && abs(d) >= minStep) {
                        val clampedDelta = if (activeIdx == 0) d.coerceIn(-0.5, 0.5) else d.coerceIn(-2.0, 2.0)
                        directEdits[Cell(yy, xx)] = round((Convert.rawToPhysical(curDef, curRows[yy][xx]) + clampedDelta) * 100.0) / 100.0
                        gprTrim[yy][xx] = 0.0; sumTrim[yy][xx] = 0.0; hitCounts[yy][xx] = 0.0
                    }
                }
                if (directEdits.isNotEmpty()) {
                    runCatching {
                        tune.setValues(tableId, directEdits); repo.tuning.edited(tableId)
                        val ok = runCatching { repo.tuning.writeTable(tableId) }.isSuccess && (repo.live.value != null)
                        if (ok) lastAutoWriteMs = rx.session.WallClock.nowMs(); writeState = if (ok) 1 else -1; writeSeq++; sampleTick++
                    }
                }
            }
        }
    }

    LaunchedEffect(running, activeIdx, gearIdx, tempCompMode, accFuelMode) {
        while (running) {
            delay(30L); val snap = repo.history.snapshot(); val layout = repo.live.value?.layout
            if (layout != null && snap.size >= 3 && (rx.session.WallClock.nowMs() - lastAutoWriteMs >= 400L)) {
                val idRpm = 26; val idTps = 34; val idTemp = 33; val idTgt = 20; val idSpd = 51
                val idMap = 45; val idAfr = 55; val idGear = layout.entryDefs.firstOrNull { !it.isBitContainer && (it.absid in setOf(130, 65, 90) || it.name.contains("Gear", true)) }?.absid ?: 130; val idInj = 35
                val last = snap.last(); val rpmNow = layout.physical(idRpm, last.second) ?: 0.0
                val ecuDelay = layout.physical(1018, last.second) ?: 0.0
                val dynDelay = if (ecuDelay in 5.0..250.0) {
                    (ecuDelay + 20.0).toLong()
                } else {
                    when {
                        rpmNow < 1500.0 -> 100L
                        rpmNow < 3500.0 -> 75L
                        rpmNow < 6000.0 -> 45L
                        rpmNow < 8500.0 -> 25L
                        else -> 15L
                    }
                }
                val af = snap.minByOrNull { abs(it.first - (last.first - dynDelay * 1_000_000L)) } ?: last
                val prevF = snap.getOrElse((snap.size - 3).coerceAtLeast(0)) { af }
                val rpm = layout.physical(idRpm, af.second) ?: 0.0; val tps = layout.physical(idTps, af.second) ?: 0.0; val dTps = tps - (layout.physical(idTps, prevF.second) ?: tps)
                val afr = layout.physical(idAfr, last.second) ?: 0.0; val temp = layout.physical(idTemp, last.second) ?: 85.0; val mapVal = layout.physical(idMap, af.second) ?: 0.0; val gearVal = (layout.physical(idGear, af.second) ?: 0.0).roundToInt()
                val tgt = layout.physical(idTgt, af.second)?.takeIf { it in 10.0..16.5 } ?: (if (tps >= 65.0) 12.6 else if (tps >= 25.0) 13.0 else 13.6)
                val injPw = layout.physical(idInj, af.second) ?: 1.5
                val isDfco = (injPw <= 0.25) || (tps < 2.2 && rpm > 2400.0 && afr > 15.6)
                if (activeIdx == 4 && temp in 65.0..75.0 && (afr in 10.0..17.5) && !isDfco && abs(dTps) <= 4.5) {
                    val baseErr = (((afr / tgt) - 1.0) * 100.0).coerceIn(-12.0, 12.0)
                    hotBaseOffset = if (hotBaseCount == 0) baseErr else (hotBaseOffset * 0.8 + baseErr * 0.2)
                    hotBaseCount++
                }
                okO2 = (afr in 10.0..17.5) && !isDfco
                okTemp = if (activeIdx == 4) (temp in 16.0..64.0) else (temp >= 65.0)
                okRpm = true
                val spdVal = layout.physical(idSpd, af.second) ?: 0.0; okTps = when { activeIdx == 6 -> (gearVal == gearIdx + 1); activeIdx == 4 && tempCompMode == 1 -> (tps <= 2.2 && spdVal <= 2.0); activeIdx == 4 && tempCompMode == 2 -> (tps > 2.2 || spdVal > 2.0); else -> true }
                okSteady = if (activeIdx == 2) (dTps > 4.5) else (abs(dTps) <= 4.5)
                val nowMs = rx.session.WallClock.nowMs()
                val deltaVal: Double? = when (activeIdx) {
                    0 -> if (okO2 && okTemp && okSteady) ((afr - tgt) * 0.4).coerceIn(-1.2, 1.2) else null
                    1 -> if (okO2 && okTemp && okSteady) (((afr / tgt) - 1.0) * 100.0).coerceIn(-15.0, 15.0) else null
                    2 -> if (okO2 && okTemp && (dTps > 4.5 || (nowMs - accLastFireMs < 600L))) {
                        val pastEv = snap.filter { it.first in (last.first - 1000_000_000L)..(last.first - 400_000_000L) }
                            .lastOrNull { sample ->
                                val sPrev = snap.firstOrNull { it.first in (sample.first - 120_000_000L)..sample.first } ?: sample
                                val sTps = layout.physical(idTps, sample.second) ?: 0.0
                                val pTps = layout.physical(idTps, sPrev.second) ?: sTps
                                (sTps - pTps) > 4.5
                            }
                        if (pastEv != null && (nowMs - accLastFireMs >= 600L)) {
                            val rateScale = (dTps / 12.0).coerceIn(0.6, 1.5)
                            if (accFuelMode == 2) {
                                val tailWin = snap.filter { it.first in (pastEv.first + 220_000_000L)..(pastEv.first + 550_000_000L) }
                                val tailAfr = if (tailWin.isNotEmpty()) tailWin.mapNotNull { layout.physical(idAfr, it.second) }.average().takeIf { !it.isNaN() } ?: afr else afr
                                when {
                                    tailAfr > tgt + 0.35 -> { accLastFireMs = nowMs; (((tailAfr - tgt) * 1.8) * rateScale).coerceIn(1.0, 4.0) }
                                    tailAfr < tgt - 0.50 -> { accLastFireMs = nowMs; (((tailAfr - tgt) * 1.5)).coerceIn(-3.0, -1.0) }
                                    else -> null
                                }
                            } else {
                                val headWin = snap.filter { it.first in (pastEv.first)..(pastEv.first + 220_000_000L) }
                                val peakAfr = headWin.maxOfOrNull { layout.physical(idAfr, it.second) ?: afr } ?: afr
                                val minAfr = headWin.minOfOrNull { layout.physical(idAfr, it.second) ?: afr } ?: afr
                                when {
                                    peakAfr > tgt + 0.35 -> { accLastFireMs = nowMs; (((peakAfr / tgt) - 1.0) * 85.0 * rateScale).coerceIn(1.0, 18.0) }
                                    minAfr < tgt - 0.55 -> { accLastFireMs = nowMs; (((minAfr / tgt) - 1.0) * 70.0).coerceIn(-12.0, -1.0) }
                                    else -> null
                                }
                            }
                        } else null
                    } else null
                    3 -> if (okO2 && (temp > 105.0 || (tps > 70.0 && afr > 13.6))) -1.5 else null
                    4 -> if (okO2 && okTemp && okTps && okSteady) ((((afr / tgt) - 1.0) * 100.0) - hotBaseOffset).coerceIn(-15.0, 20.0) else null
                    5, 6 -> if (okO2 && okTemp && okTps && okSteady) (((afr / tgt) - 1.0) * 100.0).coerceIn(-15.0, 15.0) else null
                    else -> null
                }
                if (deltaVal != null) {
                    val loadVal = if (activeIdx == 5) mapVal else tps
                    val xIn = if (activeIdx == 4) temp else if (xIsRpm) rpm else loadVal
                    val yIn = if (yIsGear) gearVal.toDouble() else if (xIsRpm) loadVal else rpm
                    val rawPx = if (nx <= 1) 0.0 else (Scope.locate(xIn, xVals)?.pos ?: (0 until nx).minByOrNull { abs(xVals[it] - xIn) }!!.toDouble())
                    val rawPy = if (ny <= 1 || activeIdx == 4) 0.0 else (Scope.locate(yIn, yVals)?.pos ?: (0 until ny).minByOrNull { abs(yVals[it] - yIn) }!!.toDouble())
                    // Subtract 0.5 because Scope.locate().pos returns cell center (0.5 for index 0, 1.5 for index 1)
                    val pxPos = (rawPx - 0.5).coerceIn(0.0, (nx - 1).toDouble())
                    val pyPos = (rawPy - 0.5).coerceIn(0.0, (ny - 1).toDouble())
                    val x0 = floor(pxPos).toInt().coerceIn(0, nx - 1); val x1 = ceil(pxPos).toInt().coerceIn(0, nx - 1); val wx = pxPos - x0
                    val y0 = floor(pyPos).toInt().coerceIn(0, ny - 1); val y1 = ceil(pyPos).toInt().coerceIn(0, ny - 1); val wy = pyPos - y0
                    val targets = listOf(Triple(y0, x0, (1.0 - wy) * (1.0 - wx)), Triple(y0, x1, (1.0 - wy) * wx), Triple(y1, x0, wy * (1.0 - wx)), Triple(y1, x1, wy * wx))
                        .filter { it.third > 0.05 }.groupBy { it.first to it.second }.map { (k, v) -> Triple(k.first, k.second, v.sumOf { it.third }) }
                    val baseAlpha = if (activeIdx == 4) 0.45 else if (activeIdx == 2) 0.35 else 0.15
                    var appliedAny = false
                    for ((cy, cx, w) in targets) {
                        val hPrev = hitCounts[cy][cx]
                        val isLocked = ((cy to cx) in lockedCells) || (lockTuned && hPrev >= 6.0 && abs(sumAfr[cy][cx] - tgt) <= 0.15)
                        if (!isLocked) {
                            val alpha = (baseAlpha * w).coerceIn(0.03, 0.55)
                            hitCounts[cy][cx] = hPrev + w
                            sumTrim[cy][cx] = if (hPrev < 0.1) deltaVal else (sumTrim[cy][cx] * (1.0 - alpha) + deltaVal * alpha)
                            sumAfr[cy][cx] = if (hPrev < 0.1) afr else (sumAfr[cy][cx] * (1.0 - alpha) + afr * alpha)
                            appliedAny = true
                        }
                    }
                    if (appliedAny) { atPulse++; validSamples++; recomputeGpr() } else { atRunning = false; rejectedSamples++ }
                } else { atRunning = false; rejectedSamples++ }
            }
        }
    }
    var interceptBackSheet by remember { mutableStateOf<Int?>(null) }
    if (openSheet != null) {
        Column(Modifier.fillMaxSize().background(RxColors.bg).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { if (running || reviewMode) interceptBackSheet = openSheet else openSheet = null }, colors = ButtonDefaults.buttonColors(containerColor = RxColors.brand, contentColor = Color.White), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), modifier = Modifier.height(34.dp)) { Text(if (isVi) "‹ Quay lại" else "‹ Back", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold) }
                Text(curLabel, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = RxColors.brandInk, maxLines = 1, modifier = Modifier.weight(1f))
                if (activeIdx == 2) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0 to "Base", 1 to "Adjust", 2 to "Period").forEach { (aIdx, aLbl) ->
                        val selA = accFuelMode == aIdx
                        FilterChip(selected = selA, onClick = { if (!running && !reviewMode) accFuelMode = aIdx }, colors = FilterChipDefaults.filterChipColors(containerColor = RxColors.card, labelColor = RxColors.text, selectedContainerColor = RxColors.brand, selectedLabelColor = Color.White), border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selA, borderColor = RxColors.line, selectedBorderColor = RxColors.brandInk, borderWidth = 1.dp, selectedBorderWidth = 1.5.dp), label = { Text(aLbl, fontSize = 10.5.sp, fontWeight = if (selA) FontWeight.ExtraBold else FontWeight.SemiBold) }, modifier = Modifier.height(30.dp))
                    }
                }
                if (activeIdx == 4) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0 to "General", 1 to "Idle", 2 to "Run").forEach { (mIdx, mLbl) ->
                        val selM = tempCompMode == mIdx
                        FilterChip(selected = selM, onClick = { if (!running && !reviewMode) tempCompMode = mIdx }, colors = FilterChipDefaults.filterChipColors(containerColor = RxColors.card, labelColor = RxColors.text, selectedContainerColor = RxColors.brand, selectedLabelColor = Color.White), border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selM, borderColor = RxColors.line, selectedBorderColor = RxColors.brandInk, borderWidth = 1.dp, selectedBorderWidth = 1.5.dp), label = { Text(mLbl, fontSize = 10.5.sp, fontWeight = if (selM) FontWeight.ExtraBold else FontWeight.SemiBold) }, modifier = Modifier.height(30.dp))
                    }
                }
                if (activeIdx == 6) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) { (0..5).forEach { g -> val selG = gearIdx == g; FilterChip(selected = selG, onClick = { if (!running && !reviewMode) gearIdx = g }, colors = FilterChipDefaults.filterChipColors(containerColor = RxColors.card, labelColor = RxColors.text, selectedContainerColor = RxColors.brand, selectedLabelColor = Color.White), border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selG, borderColor = RxColors.line, selectedBorderColor = RxColors.brandInk, borderWidth = 1.dp, selectedBorderWidth = 1.5.dp), label = { Text("G${g + 1}", fontSize = 11.sp, fontWeight = if (selG) FontWeight.ExtraBold else FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 3.dp)) }, modifier = Modifier.height(30.dp).widthIn(min = 42.dp)) } }
                if (writeState != 0) Surface(color = if (writeState == 1) Color(0xFF16A34A) else Color(0xFFF87171), shape = CircleShape, modifier = Modifier.size(22.dp)) { Box(contentAlignment = Alignment.Center) { Text(if (writeState == 1) "✓" else "✕", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold) } }
            }
            interceptBackSheet?.let { AlertDialog(onDismissRequest = { interceptBackSheet = null }, containerColor = RxColors.card, title = { Text(if (isVi) "Đang chạy Auto-Tune" else "Auto-Tune Active", fontWeight = FontWeight.Bold) }, text = { Text(if (isVi) "Bạn đang Tune bảng $curLabel, hãy Dừng hoặc Lưu lại trước khi quay lại." else "You are tuning $curLabel. Please Stop or Apply before leaving.") }, confirmButton = { TextButton(onClick = { interceptBackSheet = null }) { Text(if (isVi) "Đã hiểu" else "Got it") } }) }
            val liveSnap = repo.live.collectAsState().value
            val liveLay = liveSnap?.layout
            val absidRpm = 26; val absidTps = 34; val absidAp = 45; val absidGear = liveLay?.entryDefs?.firstOrNull { !it.isBitContainer && (it.absid in setOf(130, 65, 90) || it.name.contains("Gear", true)) }?.absid ?: 130

            val curLiveTemp = (if (liveLay != null && liveSnap != null) liveLay.physical(33, liveSnap.raw) else null) ?: 85.0
            val curLiveRpm = (if (liveLay != null && liveSnap != null) liveLay.physical(absidRpm, liveSnap.raw) else null) ?: 0.0
            val curLiveTps = (if (liveLay != null && liveSnap != null) liveLay.physical(absidTps, liveSnap.raw) else null) ?: 0.0
            val curLiveAp = (if (liveLay != null && liveSnap != null) liveLay.physical(absidAp, liveSnap.raw) else null) ?: 0.0
            val curLiveGear = (if (liveLay != null && liveSnap != null) liveLay.physical(absidGear, liveSnap.raw) else null) ?: 0.0

            val xInLive = if (activeIdx == 4) curLiveTemp else if (xIsRpm) curLiveRpm else (if (activeIdx == 5) curLiveAp else curLiveTps)
            val liveGearInt = kotlin.math.round(curLiveGear).toInt(); LaunchedEffect(activeIdx, liveGearInt, reviewMode) { if (activeIdx == 6 && !reviewMode && liveGearInt in 1..6 && gearIdx != liveGearInt - 1) { gearIdx = liveGearInt - 1 } }
            val yInLive = if (yIsGear) curLiveGear else if (xIsRpm) (if (activeIdx == 5) curLiveAp else curLiveTps) else curLiveRpm

            val targetX = if (liveSnap == null || nx <= 1) 0.0f else ((Scope.locate(xInLive, xVals)?.pos?.toFloat() ?: 0.5f) - 0.5f).coerceIn(0f, (nx - 1).toFloat())
            val targetY = if (liveSnap == null || ny <= 1 || activeIdx == 4) 0.0f else ((Scope.locate(yInLive, yVals)?.pos?.toFloat() ?: 0.5f) - 0.5f).coerceIn(0f, (ny - 1).toFloat())

            val animXState = animateFloatAsState(
                targetValue = targetX,
                animationSpec = spring(stiffness = Spring.StiffnessHigh, dampingRatio = Spring.DampingRatioNoBouncy),
                label = "animX"
            )
            val animYState = animateFloatAsState(
                targetValue = targetY,
                animationSpec = spring(stiffness = Spring.StiffnessHigh, dampingRatio = Spring.DampingRatioNoBouncy),
                label = "animY"
            )

            val liveXi = if (liveSnap == null) -1 else ((0 until nx).minByOrNull { abs(xVals[it] - xInLive) } ?: -1)
            val liveYi = if (liveSnap == null || ny <= 1 || activeIdx == 4) (if (liveSnap != null && (ny == 1 || activeIdx == 4)) 0 else -1) else ((0 until ny).minByOrNull { abs(yVals[it] - yInLive) } ?: -1)

            LaunchedEffect(touchSeq, showSetDialog, pickMonSlot, activeIdx) {
                if (showSetDialog || pickMonSlot != null) return@LaunchedEffect
                if (touchSeq > 0) {
                    delay(2000L)
                    if (!showSetDialog && pickMonSlot == null) {
                        selCells = emptySet()
                        touchSeq = 0
                    }
                }
            }

            if (statusMsg.isNotBlank()) {
                Surface(
                    color = RxColors.card,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(0.8.dp, RxColors.brand.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        statusMsg,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = RxColors.brandInk,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        maxLines = 1
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                monKeys.forEachIndexed { mIdx, keyName ->
                    val lay = liveSnap?.layout
                    val defCh = lay?.entryDefs?.firstOrNull { !it.isBitContainer && it.name.equals(keyName, true) }
                        ?: lay?.entryDefs?.firstOrNull { !it.isBitContainer && it.name.contains(keyName, true) }
                    val rawVal = if (keyName.equals("AFR_Target", true) && liveSnap != null) {
                        val tTid = resolveRealTableId(tune, if (afrMapIdx == 0) "CalItem_TagAFR" else if (afrMapIdx == 1) "CalItem_TagAFR_M2" else "CalItem_TagAFR_M3", if (afrMapIdx == 0) listOf(54) else if (afrMapIdx == 1) listOf(966) else listOf(933))
                        val tDef = tune.definition(tTid); val tRows = tune.rows(tTid)
                        if (tDef != null && tRows != null && tRows.isNotEmpty()) {
                            val tNx = minOf(tune.effectiveColumns(tDef), tDef.storedColumns, tRows[0].size); val tNy = minOf(tune.effectiveRows(tDef), tDef.storedRows, tRows.size)
                            val tAx = (tune.axisX(tDef) as? AxisLookup.Found)?.axis?.values?.copyOf(tNx) ?: xVals; val tAy = (tune.axisY(tDef) as? AxisLookup.Found)?.axis?.values?.copyOf(tNy) ?: yVals
                            val tXisRpm = ((tune.axisX(tDef) as? AxisLookup.Found)?.axis?.name ?: tDef.scaleX).contains("RPM", true) || (tAx.maxOrNull() ?: 0f) > 500f
                            val cx = (0 until tNx).minByOrNull { abs(tAx[it] - (if (tXisRpm) curLiveRpm else curLiveTps)) } ?: 0
                            val cy = if (tNy <= 1) 0 else ((0 until tNy).minByOrNull { abs(tAy[it] - (if (tXisRpm) curLiveTps else curLiveRpm)) } ?: 0)
                            Convert.rawToPhysical(tDef, tRows[cy][cx])
                        } else if (defCh != null && lay != null) lay.physical(defCh.absid, liveSnap.raw) else null
                    } else if (defCh != null && lay != null) lay.physical(defCh.absid, liveSnap.raw) else null
                    val dispLbl = when { keyName.equals("WBO2", true) -> "AFR"; keyName.equals("AFR_Target", true) -> "TARGET"; keyName.equals("GearNum", true) -> "GEAR"; keyName.equals("TPS_Percent", true) -> "TPS"; else -> keyName.uppercase() }
                    val dispVal = if (rawVal == null) "—" else Recorder.fmt(rawVal, if (keyName.contains("AFR", true) || keyName.contains("WBO2", true)) 2 else if (keyName.contains("TPS", true) || keyName.equals("SA", true)) 1 else 0)
                    val valColor = when { rawVal == null -> RxColors.muted; (keyName.contains("TPS", true) && rawVal > 80.0) || (keyName.contains("RPM", true) && !keyName.contains("IDLE", true) && rawVal > 7000.0) || ((keyName.contains("WBO2", true) || keyName.equals("AFR", true)) && rawVal > 14.0) || ((keyName.contains("T_ENG", true) || keyName.contains("TEMP", true)) && rawVal > 80.0) || ((keyName.equals("SA", true) || keyName.contains("SPARK", true)) && rawVal > 30.0) -> Color(0xFFF87171); (keyName.contains("WBO2", true) || keyName.equals("AFR", true)) && rawVal < 11.0 -> Color(0xFF16A34A); else -> RxColors.text }
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(RxColors.card).border(0.8.dp, RxColors.line.copy(alpha = 0.7f), RoundedCornerShape(8.dp)).clickable { pickMonSlot = mIdx }.padding(vertical = 5.dp, horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(dispLbl, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp, color = RxColors.text, maxLines = 1); Text(dispVal, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = valColor, maxLines = 1)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val chipColors = FilterChipDefaults.filterChipColors(containerColor = RxColors.card, labelColor = RxColors.text, selectedContainerColor = RxColors.brand, selectedLabelColor = Color.White)
                FilterChip(selected = !showAfrMap, onClick = { showAfrMap = false }, colors = chipColors, label = { Text(if (isVi) "Bản đồ Xăng" else "Fuel Map", fontSize = 11.sp, fontWeight = FontWeight.Bold) }, modifier = Modifier.height(32.dp))
                FilterChip(selected = showAfrMap, onClick = { showAfrMap = true }, colors = chipColors, label = { Text(if (isVi) "Nhiệt AFR" else "AFR Map", fontSize = 11.sp, fontWeight = FontWeight.Bold) }, modifier = Modifier.height(32.dp))
                FilterChip(selected = useGpr, onClick = { useGpr = !useGpr; recomputeGpr() }, colors = chipColors, label = { Text("Smooth", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) }, modifier = Modifier.height(32.dp)); FilterChip(selected = autoApply, onClick = { autoApply = !autoApply }, colors = chipColors, label = { Text("Auto-Apply", fontSize = 10.5.sp, fontWeight = FontWeight.Bold) }, modifier = Modifier.height(32.dp)); Spacer(Modifier.weight(1f))
                
                if (!running && !reviewMode) FilledTonalButton(onClick = { 
                    for (y in 0 until ny) for (x in 0 until nx) { hitCounts[y][x] = 0.0; sumTrim[y][x] = 0.0; sumAfr[y][x] = 0.0; gprTrim[y][x] = 0.0 }; validSamples = 0; rejectedSamples = 0; atRunning = false; sampleTick++; elapsedTime = 0L; disableEcuAutoLoops(); running = true }, colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFF16A34A), contentColor = Color.White), contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(32.dp)) { Text(if (isVi) "▶ Bắt đầu" else "▶ Start", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                else if (running) { val sec = (elapsedTime / 1000) % 60; val min = (elapsedTime / 1000) / 60; FilledTonalButton(onClick = { running = false; reviewMode = true }, colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFFF97316), contentColor = Color.White), contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(32.dp)) { Text("⏱ ${min.toString().padStart(2, '0')}:${sec.toString().padStart(2, '0')} ✕", fontSize = 11.sp, fontWeight = FontWeight.Bold) } }
            }
            if (def != null && rows != null) {
                var lockScroll by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (isVi) "Chuẩn: $validSamples | Bỏ: $rejectedSamples" else "Valid: $validSamples | Drop: $rejectedSamples", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = RxColors.brandInk)
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val isBlink = running && atRunning
                        val radarWave = if (running) {
                            val infTrans = androidx.compose.animation.core.rememberInfiniteTransition()
                            infTrans.animateFloat(
                                initialValue = 0.35f,
                                targetValue = 1.0f,
                                animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                                    animation = androidx.compose.animation.core.tween(950, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                                    repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
                                )
                            ).value
                        } else 0f
                        val atBrush = when {
                            !running -> Brush.horizontalGradient(listOf(RxColors.card, RxColors.card))
                            isBlink -> Brush.horizontalGradient(listOf(Color(0xFF10B981), Color(0xFF06B6D4)))
                            else -> Brush.horizontalGradient(listOf(Color(0xFFB45309), Color(0xFFD97706)))
                        }
                        val atBorder = when {
                            !running -> RxColors.line
                            isBlink -> Color(0xFF67E8F9)
                            else -> Color(0xFFFBBF24)
                        }
                        Row(
                            Modifier
                                .weight(1.32f)
                                .background(atBrush, RoundedCornerShape(9.dp))
                                .border(if (running) 1.4.dp else 1.dp, atBorder, RoundedCornerShape(9.dp))
                                .padding(horizontal = 6.dp, vertical = 3.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Canvas(Modifier.size(12.dp)) {
                                val cx = size.width / 2f; val cy = size.height / 2f
                                if (running) {
                                    val waveR = size.minDimension * (0.34f + 0.16f * (if (isBlink) 1f else radarWave))
                                    drawCircle(color = (if (isBlink) Color(0xFFA7F3D0) else Color(0xFFFDE68A)).copy(alpha = if (isBlink) 0.55f else 0.32f), radius = waveR, center = Offset(cx, cy))
                                    drawCircle(color = Color.White.copy(alpha = 0.45f), radius = size.minDimension * 0.28f, center = Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()))
                                }
                                drawCircle(color = if (!running) RxColors.muted else if (isBlink) Color.White else Color(0xFFFEF08A), radius = size.minDimension * 0.20f, center = Offset(cx, cy))
                            }
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (!running) "AT Standby" else if (isBlink) "AT LEARNING" else "AT WAIT...",
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.3.sp,
                                color = if (running) Color.White else RxColors.muted,
                                maxLines = 1
                            )
                        }
                        listOf("WBO2" to (running && okO2), "T_Eng" to (running && okTemp), "Steady" to (running && okSteady)).forEach { (lbl, ok) ->
                            val col = if (!running) RxColors.muted else if (ok) Color(0xFF16A34A) else Color(0xFFF87171)
                            Row(Modifier.weight(0.89f).background(col.copy(alpha = 0.10f), RoundedCornerShape(7.dp)).border(0.8.dp, col.copy(alpha = 0.45f), RoundedCornerShape(7.dp)).padding(horizontal = 3.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                                Box(Modifier.size(5.5.dp).background(col, CircleShape)); Spacer(Modifier.width(3.dp)); Text(lbl, fontSize = 8.sp, fontWeight = FontWeight.Bold, color = col, maxLines = 1)
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().weight(1f).background(RxColors.card, RoundedCornerShape(10.dp)).border(1.dp, RxColors.line, RoundedCornerShape(10.dp)).padding(6.dp)) {
                    val dens = androidx.compose.ui.platform.LocalDensity.current; val cwPx = with(dens) { 54.dp.toPx() }; val chPx = with(dens) { 28.dp.toPx() };                     val tickRead = sampleTick
                    var loVal = Double.POSITIVE_INFINITY; var hiVal = Double.NEGATIVE_INFINITY
                    for (yy in 0 until ny) for (xx in 0 until nx) {
                        val tv = Convert.rawToPhysical(def, rows[yy][xx]) + gprTrim[yy][xx] + (if (tickRead >= 0 && rev >= 0) 0.0 else 0.0)
                        if (tv < loVal) loVal = tv; if (tv > hiVal) hiVal = tv
                    }
                    if (!loVal.isFinite()) { loVal = 0.0; hiVal = 1.0 }
                    val tagTid = resolveRealTableId(tune, if (afrMapIdx == 0) "CalItem_TagAFR" else if (afrMapIdx == 1) "CalItem_TagAFR_M2" else "CalItem_TagAFR_M3", if (afrMapIdx == 0) listOf(54) else if (afrMapIdx == 1) listOf(966) else listOf(933))
                    val tagDef = tune.definition(tagTid); val tagRows = tune.rows(tagTid)
                    val tagAx = tagDef?.let { (tune.axisX(it) as? AxisLookup.Found)?.axis?.values }
                    val tagAy = tagDef?.let { (tune.axisY(it) as? AxisLookup.Found)?.axis?.values }
                    val tagXisRpm = tagDef != null && (((tune.axisX(tagDef) as? AxisLookup.Found)?.axis?.name ?: tagDef.scaleX).contains("RPM", true) || ((tagAx?.maxOrNull() ?: 0f) > 500f))
                    val hScroll = rememberScrollState(); val vScroll = rememberScrollState()
                    LaunchedEffect(liveXi, liveYi, touchSeq, activeIdx, gearIdx, tempCompMode, accFuelMode) {
                        if (liveSnap != null && touchSeq == 0 && !lockScroll && !showSetDialog && pickMonSlot == null) {
                            if (liveXi in 0 until nx) {
                                val targetX = ((liveXi - 1).coerceAtLeast(0) * cwPx).toInt().coerceIn(0, hScroll.maxValue)
                                if (abs(targetX - hScroll.value) > cwPx * 1.5f) {
                                    hScroll.animateScrollTo(targetX)
                                }
                            }
                            if (liveYi in 0 until ny && ny > 1 && activeIdx != 4) {
                                val targetY = ((liveYi - 1).coerceAtLeast(0) * chPx).toInt().coerceIn(0, vScroll.maxValue)
                                if (abs(targetY - vScroll.value) > chPx * 1.5f) {
                                    vScroll.animateScrollTo(targetY)
                                }
                            }
                        }
                    }
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.horizontalScroll(hScroll, enabled = !lockScroll, overscrollEffect = null)) { Box(Modifier.size(54.dp, 28.dp).background(RxColors.brand.copy(0.18f)).border(0.5.dp, RxColors.line), contentAlignment = Alignment.Center) { val isOneDim = (ny <= 1) || (activeIdx == 4); val cornerTxt = when { isOneDim && activeIdx == 4 -> "°C"; isOneDim -> "RPM"; yIsGear -> "Gear\\RPM"; activeIdx == 5 -> (if (xIsRpm) "AP\\RPM" else "RPM\\AP"); else -> (if (xIsRpm) "TPS\\RPM" else "RPM\\TPS") }; Text(cornerTxt, fontSize = 9.sp, fontWeight = FontWeight.Bold) }; for (x in 0 until nx) Box(Modifier.size(54.dp, 28.dp).background(RxColors.brand.copy(0.18f)).border(0.5.dp, RxColors.line).clickable { val colSet = mutableSetOf<Pair<Int, Int>>(); for (yy in 0 until ny) colSet.add(yy to x); selCells = colSet; touchSeq++ }.pointerInput(Unit) { detectDragGestures { _, d -> scope.launch { hScroll.scrollTo((hScroll.value - d.x).toInt()) } } }, contentAlignment = Alignment.Center) { Text(Recorder.fmt(xVals[x].toDouble(), 0), fontSize = 9.5.sp, fontWeight = FontWeight.Bold) } }
                        Row(Modifier.weight(1f)) {
                            val dispNy = if (activeIdx == 4) 1 else ny; Column(Modifier.verticalScroll(vScroll, enabled = !lockScroll, overscrollEffect = null)) { for (y in 0 until dispNy) Box(Modifier.size(54.dp, 28.dp).background(RxColors.brand.copy(0.18f)).border(0.5.dp, RxColors.line).clickable { val rowSet = mutableSetOf<Pair<Int, Int>>(); for (xx in 0 until nx) rowSet.add(y to xx); selCells = rowSet; touchSeq++ }.pointerInput(Unit) { detectDragGestures { _, d -> scope.launch { vScroll.scrollTo((vScroll.value - d.y).toInt()) } } }, contentAlignment = Alignment.Center) { Text(if (ny <= 1 || activeIdx == 4) (def.unit.takeIf { it.isNotBlank() && it != "NA" } ?: "%") else Recorder.fmt(yVals[y].toDouble(), 0), fontSize = 9.5.sp, fontWeight = FontWeight.Bold) } }
                            Box(Modifier.weight(1f).verticalScroll(vScroll, enabled = !lockScroll, overscrollEffect = null).horizontalScroll(hScroll, enabled = !lockScroll, overscrollEffect = null)) {
                                val tgtGrid = remember(tagDef, tagRows, nx, ny, xVals, yVals, xIsRpm) {
                                    if (tagDef != null && tagRows != null && tagRows.isNotEmpty()) {
                                        val tNx = minOf(tune.effectiveColumns(tagDef), tagDef.storedColumns, tagRows[0].size)
                                        val tNy = minOf(tune.effectiveRows(tagDef), tagDef.storedRows, tagRows.size)
                                        Array(ny) { y ->
                                            DoubleArray(nx) { x ->
                                                val cellRpm = (if (xIsRpm) xVals[x] else yVals[y]).toDouble()
                                                val cellLoad = (if (xIsRpm) yVals[y] else xVals[x]).toDouble()
                                                val cx = if (tagAx != null && tagAx.isNotEmpty()) (0 until minOf(tNx, tagAx.size)).minByOrNull { abs(tagAx[it] - (if (tagXisRpm) cellRpm else cellLoad)) } ?: 0 else x.coerceIn(0, tNx - 1)
                                                val cy = if (tNy <= 1) 0 else if (tagAy != null && tagAy.isNotEmpty()) ((0 until minOf(tNy, tagAy.size)).minByOrNull { abs(tagAy[it] - (if (tagXisRpm) cellLoad else cellRpm)) } ?: 0) else y.coerceIn(0, tNy - 1)
                                                Convert.rawToPhysical(tagDef, tagRows[cy][cx]).takeIf { it in 10.0..16.5 } ?: 13.2
                                            }
                                        }
                                    } else null
                                }
                                Column {
                                    val dispNy2 = if (activeIdx == 4) 1 else ny; for (y in 0 until dispNy2) Row {
                                        for (x in 0 until nx) {
                                            val b = Convert.rawToPhysical(def, rows[y][x]); val minStep = if (activeIdx == 0) 0.1 else 0.5; val d = gprTrim[y][x]; val chg = abs(d) >= minStep; val totalVal = b + d
                                            val heatColor = if (showAfrMap) {
                                                val hits = hitCounts[y][x]
                                                if (hits < 0.5) RxColors.bg else {
                                                    val avgAfr = sumAfr[y][x]
                                                    val cellLoad = (if (xIsRpm) yVals[y] else xVals[x]).toDouble()
                                                    val tgtCell = tgtGrid?.getOrNull(y)?.getOrNull(x) ?: (if (cellLoad >= 65.0) 12.6 else if (cellLoad >= 25.0) 13.0 else 13.6)
                                                    val diff = avgAfr - tgtCell
                                                    aiHeat(((diff + 1.5) / 3.0).toFloat())
                                                }
                                            } else if (def.unit.trim() == "%" && activeIdx != 3 && activeIdx != 5) {
                                                fuelPercentHeatAi(totalVal)
                                            } else {
                                                val f = if (hiVal > loVal) ((totalVal - loVal) / (hiVal - loVal)).toFloat() else 0.5f
                                                aiHeat(f)
                                            }
                                            val isSel = selCells.any { it.first == y && it.second == x }
                                            val isCellLocked = lockedCells.any { it.first == y && it.second == x }
                                            val lockedGray = if (isLight) Color(0xFFCBD5E1) else Color(0xFF334155)
                                            val cellBg = when { isSel && isCellLocked -> lerp(lockedGray, RxColors.brand, 0.45f); isSel -> RxColors.brand; isCellLocked -> lockedGray; else -> heatColor }
                                            AiTuneCell(w = 54.dp, h = 28.dp, bg = cellBg, isLiveCell = false, isLocked = isCellLocked, onTap = { selCells = setOf(y to x); touchSeq++ }, onLongPress = { if (!isSel) selCells = setOf(y to x); touchSeq++; if (!showAfrMap) showSetDialog = true }, onLockScroll = { lockScroll = it }, onDragSelect = { dr, dc -> val ey = (y + dr).coerceIn(0, ny - 1); val ex = (x + dc).coerceIn(0, nx - 1); val set = mutableSetOf<Pair<Int, Int>>(); for (yy in minOf(y, ey)..maxOf(y, ey)) for (xx in minOf(x, ex)..maxOf(x, ex)) set.add(yy to xx); selCells = set; touchSeq++ }) {
                                                if (showAfrMap) { val hits = hitCounts[y][x]; Text(if (hits >= 0.5) Recorder.fmt(sumAfr[y][x], 2) else "—", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (isSel) Color.White else if (hits >= 0.5) RxColors.text else RxColors.muted, maxLines = 1) }
                                                else if (reviewMode && abs(d) > 0.01) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center, modifier = Modifier.fillMaxHeight().padding(vertical = 1.dp)) { Text(Recorder.fmt(b, 1), fontSize = 8.sp, lineHeight = 9.sp, color = if (isSel) Color.White.copy(0.75f) else RxColors.muted, textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough, maxLines = 1); Text(Recorder.fmt(totalVal, 1), fontSize = 10.sp, lineHeight = 10.sp, fontWeight = FontWeight.ExtraBold, color = if (isSel) Color.White else (if (d > 0) Color(0xFF16A34A) else Color(0xFFEF4444)), maxLines = 1) }
                                                else { val txt = if (chg && !reviewMode) "${Recorder.fmt(b, 1)}${if (d > 0) "+" else ""}${Recorder.fmt(d, 1)}" else Recorder.fmt(b, 1); Text(txt, fontSize = if (chg && !reviewMode) 9.5.sp else 11.5.sp, fontWeight = FontWeight.Bold, softWrap = false, color = if (isSel) Color.White.copy(alpha = if (isCellLocked) 0.75f else 1f) else (if (!showAfrMap && !isCellLocked && def.unit.trim() == "%" && activeIdx != 3 && activeIdx != 5 && (cellBg.red * 0.299f + cellBg.green * 0.587f + cellBg.blue * 0.114f) > 0.52f) Color(0xFF0F172A) else RxColors.text).copy(alpha = if (isCellLocked) 0.45f else 1f), maxLines = 1) }
                                            }
                                        }
                                    }
                                }
                                if (liveSnap != null && (liveXi >= 0 || liveYi >= 0)) {
                                    Canvas(Modifier.matchParentSize()) {
                                        val ax = if (smoothTrack) animXState.value else liveXi.toFloat()
                                        val ay = if (smoothTrack) animYState.value else liveYi.toFloat()
                                        val cwPx = 54.dp.toPx()
                                        val chPx = 28.dp.toPx()

                                        if (touchSeq == 0) {
                                            val left = (ax * cwPx).coerceIn(0f, size.width - cwPx)
                                            val top = (ay * chPx).coerceIn(0f, size.height - chPx)

                                            // 1. Unified Live Cursor Background (Green Fill)
                                            drawRect(
                                                color = RxColors.brand.copy(alpha = 0.50f),
                                                topLeft = Offset(left, top),
                                                size = androidx.compose.ui.geometry.Size(cwPx, chPx)
                                            )
                                            // 2. Unified Live Cursor Border (Red Frame)
                                            drawRect(
                                                color = Color(0xFFEF4444),
                                                topLeft = Offset(left, top),
                                                size = androidx.compose.ui.geometry.Size(cwPx, chPx),
                                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
                                            )
                                            // 3. Crosshairs
                                            if (showCross) {
                                                val cx = left + cwPx / 2f
                                                val cy = top + chPx / 2f
                                                val darkRed = Color(0xFFDC2626).copy(alpha = 0.60f)
                                                drawLine(darkRed, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 1.2.dp.toPx())
                                                drawLine(darkRed, Offset(0f, cy), Offset(size.width, cy), strokeWidth = 1.2.dp.toPx())
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            pickMonSlot?.let { slot ->
                var q by remember { mutableStateOf("") }; var tabAll by remember { mutableStateOf(false) }
                val coreExact = listOf("RPM", "TPS", "TPS_Percent", "AFR", "WBO2", "Lambda", "AFR_Target", "SA", "Spark", "Inj_PW", "Inj_Duty", "T_Eng", "T_Air", "IAT", "MAP", "P_Atm", "V_Bat", "Speed", "GPS_Speed", "Gear", "GearNum", "Knock", "ISC", "Fuel_Trim", "Closed_Loop", "O2_Volt", "QS", "TCS", "Wheelie")
                val allNames = (liveSnap?.layout?.entryDefs?.filter { !it.isBitContainer }?.map { it.name } ?: emptyList()).ifEmpty { coreExact }
                val baseList = if (tabAll) allNames else allNames.filter { n -> coreExact.any { k -> n.equals(k, true) || n.startsWith(k + "_", true) } }.take(38).ifEmpty { coreExact }
                val shown = baseList.filter { q.isBlank() || it.contains(q, true) }
                AlertDialog(onDismissRequest = { pickMonSlot = null }, containerColor = RxColors.card, title = { Text(if (isVi) "Chọn thông số Monitor #${slot + 1}" else "Select Monitor #${slot + 1}", fontSize = 15.sp, fontWeight = FontWeight.Bold) }, text = {
                    Column {
                        OutlinedTextField(q, { q = it }, singleLine = true, label = { Text(if (isVi) "Tìm kênh" else "Search") }, modifier = Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { FilterChip(selected = !tabAll, onClick = { tabAll = false }, label = { Text("Basic", fontSize = 11.sp) }); FilterChip(selected = tabAll, onClick = { tabAll = true }, label = { Text("All", fontSize = 11.sp) }) }
                        LazyColumn(Modifier.height(260.dp)) {
                            items(shown.chunked(2)) { pair ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    pair.forEach { chName -> OutlinedButton(onClick = { val next = monKeys.toMutableList(); next[slot] = chName; monKeys = next; repo.platform.kv.putString("ai_at_mon", next.joinToString(",")); pickMonSlot = null }, modifier = Modifier.weight(1f).height(38.dp), shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(horizontal = 6.dp)) { Text(chName, fontSize = 11.5.sp, maxLines = 1, modifier = Modifier.weight(1f)) } }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }, confirmButton = { TextButton(onClick = { pickMonSlot = null }) { Text(if (isVi) "Đóng" else "Close") } })
            }
            if (!showAfrMap && def != null && rows != null) {
                val activeEditCells = if (selCells.isNotEmpty()) selCells else if (liveXi in 0 until nx && liveYi in 0 until ny) setOf(liveYi to liveXi) else emptySet()
                if (showSetDialog) {
                    val firstCell = activeEditCells.firstOrNull() ?: (0 to 0)
                    val initVal = if (firstCell.first in 0 until ny && firstCell.second in 0 until nx) Convert.rawToPhysical(def, rows[firstCell.first][firstCell.second]) + gprTrim[firstCell.first][firstCell.second] else 0.0
                    var inputTxt by remember(showSetDialog) { mutableStateOf(Recorder.fmt(initVal, 1)) }
                    AlertDialog(onDismissRequest = { showSetDialog = false }, containerColor = RxColors.card, title = { Text(if (isVi) "Đặt giá trị (Set) cho ${activeEditCells.size} ô" else "Set value for ${activeEditCells.size} cell(s)", fontSize = 15.sp, fontWeight = FontWeight.Bold) }, text = { OutlinedTextField(value = inputTxt, onValueChange = { inputTxt = it }, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number), singleLine = true, label = { Text(if (isVi) "Nhập giá trị mới" else "Enter new value") }, modifier = Modifier.fillMaxWidth()) }, confirmButton = { TextButton(onClick = { val parsed = inputTxt.replace(',', '.').toDoubleOrNull(); if (parsed != null && activeEditCells.isNotEmpty()) { selCells = activeEditCells; touchSeq++; val directEdits = LinkedHashMap<Cell, Double>(); for ((yy, xx) in activeEditCells) if (yy in 0 until ny && xx in 0 until nx && (yy to xx) !in lockedCells) { gprTrim[yy][xx] = 0.0; directEdits[Cell(yy, xx)] = round(parsed * 100.0) / 100.0 }; runCatching { tune.setValues(tableId, directEdits); repo.tuning.edited(tableId); scope.launch { val ok = runCatching { repo.tuning.writeTable(tableId) }.isSuccess && (repo.live.value != null); writeState = if (ok) 1 else -1; writeSeq++ } }; sampleTick++ }; showSetDialog = false }) { Text(if (isVi) "Áp dụng" else "Apply", fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClick = { showSetDialog = false }) { Text(if (isVi) "Hủy" else "Cancel") } })
                }
                if (reviewMode) Row(Modifier.fillMaxWidth().background(RxColors.card, RoundedCornerShape(10.dp)).border(1.dp, RxColors.line, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { reviewMode = false; for (y in 0 until ny) for (x in 0 until nx) { hitCounts[y][x] = 0.0; sumTrim[y][x] = 0.0; sumAfr[y][x] = 0.0; gprTrim[y][x] = 0.0 }; validSamples = 0; rejectedSamples = 0; sampleTick++ }, modifier = Modifier.height(34.dp).weight(1f)) { Text(if (isVi) "✕ Hủy bỏ kết quả" else "✕ Discard", color = RxColors.danger, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { val directEdits = LinkedHashMap<Cell, Double>(); for (yy in 0 until ny) for (xx in 0 until nx) { val minStep = if (activeIdx == 0) 0.1 else 0.5; val d = gprTrim[yy][xx]; if (((yy to xx) !in lockedCells) && abs(d) >= minStep) { directEdits[Cell(yy, xx)] = round((Convert.rawToPhysical(def, rows[yy][xx]) + d) * 100.0) / 100.0; gprTrim[yy][xx] = 0.0 } }; if (directEdits.isNotEmpty()) runCatching { tune.setValues(tableId, directEdits); repo.tuning.edited(tableId); scope.launch { val ok = runCatching { repo.tuning.writeTable(tableId) }.isSuccess && (repo.live.value != null); writeState = if (ok) 1 else -1; writeSeq++ } }; reviewMode = false; for (y in 0 until ny) for (x in 0 until nx) { hitCounts[y][x] = 0.0; sumTrim[y][x] = 0.0; sumAfr[y][x] = 0.0; gprTrim[y][x] = 0.0 }; validSamples = 0; rejectedSamples = 0; sampleTick++ }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A), contentColor = Color.White), modifier = Modifier.height(34.dp).weight(1f)) { Text(if (isVi) "✓ Áp dụng toàn bộ" else "✓ Apply All", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                } else {
                    var adjStep by remember(activeIdx) { mutableStateOf(if (activeIdx == 0) 0.1 else if (activeIdx == 3) 0.5 else 1.0) }; var pickStep by remember { mutableStateOf(false) }
                    fun applyDelta(delta: Double) { val targetCells = if (selCells.isNotEmpty()) selCells else if (liveXi in 0 until nx && liveYi in 0 until ny) setOf(liveYi to liveXi) else emptySet(); if (targetCells.isEmpty()) return; selCells = targetCells; touchSeq++; val directEdits = LinkedHashMap<Cell, Double>(); for ((yy, xx) in targetCells) if (yy in 0 until ny && xx in 0 until nx && (yy to xx) !in lockedCells) { val curPhys = Convert.rawToPhysical(def, rows[yy][xx]) + gprTrim[yy][xx]; gprTrim[yy][xx] = 0.0; directEdits[Cell(yy, xx)] = round((curPhys + delta) * 100.0) / 100.0 }; runCatching { tune.setValues(tableId, directEdits); repo.tuning.edited(tableId); scope.launch { val ok = runCatching { repo.tuning.writeTable(tableId) }.isSuccess && (repo.live.value != null); writeState = if (ok) 1 else -1; writeSeq++ } }; sampleTick++ }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        val toolShape = RoundedCornerShape(9.dp)
                        @Composable fun AiToolBtn(lbl: String, enabled: Boolean = true, on: Boolean = false, big: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
                            Box(Modifier.background(if (danger) RxColors.danger.copy(alpha = 0.16f) else if (on) RxColors.brand.copy(alpha = 0.90f) else RxColors.card, toolShape).border(if (on) 1.5.dp else 1.dp, if (danger) RxColors.danger else if (on) RxColors.brandInk else RxColors.line, toolShape).clickable(enabled = enabled, onClick = onClick).padding(horizontal = if (big) 28.dp else 11.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
                                Text(lbl, fontSize = if (big) 17.sp else 12.5.sp, fontWeight = if (on || big) FontWeight.Bold else FontWeight.Medium, color = if (!enabled) RxColors.muted.copy(alpha = 0.5f) else if (danger) RxColors.danger else if (on) Color.White else RxColors.text, maxLines = 1)
                            }
                        }
                        AiToolBtn("−", enabled = activeEditCells.isNotEmpty(), big = true) { applyDelta(-adjStep) }
                        Box(Modifier.background(RxColors.card, RoundedCornerShape(8.dp)).border(1.dp, RxColors.brand, RoundedCornerShape(8.dp)).clickable { pickStep = true }.padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                            Text(Recorder.fmt(adjStep, if (adjStep % 1.0 != 0.0) 1 else 0), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = RxColors.text, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1)
                        }
                        AiToolBtn("＋", enabled = activeEditCells.isNotEmpty(), big = true) { applyDelta(adjStep) }
                        AiToolBtn("Set", enabled = activeEditCells.isNotEmpty()) { if (selCells.isEmpty()) selCells = activeEditCells; touchSeq++; showSetDialog = true }
                        AiToolBtn(if (isVi) "Đọc tất cả" else "Read All") { scope.launch { runCatching { repo.tuning.readTable(tableId) }; sampleTick++ } }
                        AiToolBtn(if (isVi) "Ghi tất cả" else "Write All") { scope.launch { val ok = runCatching { repo.tuning.writeTable(tableId) }.isSuccess && (repo.live.value != null); writeState = if (ok) 1 else -1; writeSeq++ } }
                        AiToolBtn("Crosshairs", on = showCross) { showCross = !showCross; repo.platform.kv.putString("show_crosshair", if (showCross) "1" else "0") }
                        AiToolBtn(if (isVi) "Đồng bộ mượt" else "Smooth Track", on = smoothTrack) { smoothTrack = !smoothTrack; repo.platform.kv.putString("smooth_track", if (smoothTrack) "1" else "0") }
                        val selHasLocked = selCells.isNotEmpty() && selCells.all { it in lockedCells }
                        AiToolBtn(if (selHasLocked) "Unlock" else "Lock", enabled = selCells.isNotEmpty(), on = selHasLocked) {
                            if (selCells.isNotEmpty()) lockedCells = if (selHasLocked) lockedCells - selCells else lockedCells + selCells
                        }
                        AiToolBtn("Unlock All", enabled = lockedCells.isNotEmpty()) {
                            lockedCells = emptySet()
                        }
                        Spacer(Modifier.weight(1f))
                        AiToolBtn(if (isVi) "Xóa" else "Reset", danger = true) {
                            for (y in 0 until ny) for (x in 0 until nx) { hitCounts[y][x] = 0.0; sumTrim[y][x] = 0.0; sumAfr[y][x] = 0.0; gprTrim[y][x] = 0.0 }
                            validSamples = 0; rejectedSamples = 0; atRunning = false; reviewMode = false; sampleTick++
                        }
                    }
                    if (pickStep) { var txtStep by remember { mutableStateOf(Recorder.fmt(adjStep, if (adjStep % 1.0 != 0.0) 1 else 0)) }; AlertDialog(onDismissRequest = { pickStep = false }, containerColor = RxColors.card, title = { Text(if (isVi) "Chọn bước nhảy (+ / −)" else "Select Step (+ / −)", fontSize = 15.sp, fontWeight = FontWeight.Bold) }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(1.0, 2.0, 5.0, 10.0).forEach { st -> FilterChip(selected = abs(adjStep - st) < 0.001, onClick = { adjStep = st; pickStep = false }, label = { Text(Recorder.fmt(st, if (st % 1.0 != 0.0) 1 else 0), fontWeight = FontWeight.Bold) }) } }; OutlinedTextField(value = txtStep, onValueChange = { txtStep = it }, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number), singleLine = true, label = { Text(if (isVi) "Hoặc nhập số tùy ý" else "Or enter custom value") }, modifier = Modifier.fillMaxWidth()) } }, confirmButton = { TextButton(onClick = { txtStep.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }?.let { adjStep = it }; pickStep = false }) { Text(if (isVi) "Áp dụng" else "Apply", fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClick = { pickStep = false }) { Text(if (isVi) "Hủy" else "Cancel") } }) }
                }
            }
        }
    } else {
        AiSelectMapAndDetail(isVi, showDetail, { showDetail = it }, { openSheet = it })
    }
}

@Composable private fun AiSelectMapAndDetail(isVi: Boolean, showDetail: Boolean, onShowDetail: (Boolean) -> Unit, onOpenSheet: (Int) -> Unit) {
    Column(Modifier.fillMaxSize().background(RxColors.bg).padding(8.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (isVi) "AI Auto-Tune (Chọn bảng)" else "AI Auto-Tune (Select Map)", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = RxColors.brandInk, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { onShowDetail(true) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp), modifier = Modifier.height(30.dp)) { Text(if (isVi) "Chi tiết" else "Detail", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5 to "Fuel AP / MAP", 1 to "Fuel Base", 6 to "Gear Fuel G1->G6", 3 to "Spark Angle", 2 to "Acc Fuel", 4 to "Temp Comp").forEach { (idx, btnLbl) ->
                Button(onClick = { onOpenSheet(idx) }, colors = ButtonDefaults.buttonColors(containerColor = RxColors.card, contentColor = RxColors.text), border = BorderStroke(1.dp, RxColors.line), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(btnLbl, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)); Text(if (isVi) "Mở biểu đồ ›" else "Open Map ›", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RxColors.brandInk) }
                }
            }
        }
        if (showDetail) AlertDialog(onDismissRequest = { onShowDetail(false) }, containerColor = RxColors.card, title = { Text(if (isVi) "Công Nghệ & Hướng Dẫn AI Smart Auto-Tune" else "AI Smart Auto-Tune Tech & Guide", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = RxColors.brandInk) }, text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val items = if (isVi) listOf(
                    "1. Thuật toán AI thế hệ mới" to "• Bù trễ khí thải động (Dynamic O2 Delay): Nội suy từ 180ms (2000 RPM) xuống 45ms (10000+ RPM) giúp khớp WBO2 vào đúng ô thực tế lúc cháy, loại bỏ Trôi Map.\n• Phân bổ trọng số 2D (Bilinear Weighting): Chia tỷ lệ đóng góp mẫu vào 4 ô liền kề theo khoảng cách thực tế, giúp bản đồ mượt mà tự nhiên.\n• Bộ lọc học nhanh EMA (α = 0.15): Ưu tiên dữ liệu hiện tại, không bị ghìm chậm bởi các mẫu cũ đầu buổi chạy.\n• Lan tỏa GPR 3D (Smooth): Nội suy thông minh các ô lân cận chưa chạy tới.\n• Acc Fuel 3 chế độ (Base / Adjust / Period):\n  - Base (1-D RPM): Đo đỉnh AFR pha đầu (0–220ms) sau cú thốc ga để tính lượng xăng bù nền.\n  - Adjust (2-D Gear\\RPM): Khóa theo từng cấp số (0–6) ở pha đầu (0–220ms), cân bằng tải nặng/nhẹ từng số.\n  - Period (2-D Gear\\RPM): Đo pha đuôi (220–550ms) trên từng số để chỉnh thời gian duy trì chống hụt cuối ga.\n  - Khóa hồi 600ms chống nạp chồng khi nhấp ga liên tục. (Thứ tự chuẩn: Base → Adjust → Period).\n• Temp Comp 3 chế độ (General / Idle / Run): Tự động phân biệt garanti đứng tại chỗ (TPS ≤ 2.2%, Speed ≤ 2km/h) với lúc xe chạy lạnh, học nhanh α = 0.45 và trừ sai số nền máy nóng (65–75°C).",
                    "2. Bộ lọc điều kiện & Chống nhiễu DFCO" to "• Chống cắt xăng giảm tốc (DFCO Filter): Tự động chặn mẫu khi buông ga ở tua cao (TPS < 2.2%, RPM > 2400, AFR > 15.6 hoặc xung phun ≤ 0.25ms), tránh cộng nhầm xăng vùng thả ga.\n• Đo độ ổn định tay ga thực (100ms): Lọc tốc độ mở ga |dTPS| ≤ 4.5% / 100ms chuẩn xác trên mọi đời ECU (bảng Accel Enrich chỉ nhận khi dTPS > 4.5%).\n• Ngưỡng nhiệt độ động cơ: Nhận mẫu khi T_Eng ≥ 65°C (riêng Temp Comp nhận từ 16°C – 64°C), mở khóa toàn dải RPM/TPS kể cả vùng garanti.\n• Khóa chéo an toàn: Tự động tắt Closed-Loop gốc của ECU khi chạy AI Tune.",
                    "3. Chế độ Ghi trực tiếp (Auto-Apply) & Xem trước" to "• Ghi trực tiếp thời gian thực (Auto-Apply): Khi bật, cứ mỗi 3 giây AI tự động nạp các ô đủ chuẩn (≥ 4 mẫu) và ghi thẳng xuống ECU ngay lúc chạy.\n• Xem trước an toàn (Review Mode): Khi tắt Auto-Apply, bấm dừng sẽ hiển thị song song số cũ (gạch ngang) và số mới (in đậm đỏ) để duyệt trước khi bấm ✓ Áp dụng toàn bộ.",
                    "4. Thang màu chuẩn & Chỉ thị trực quan" to "• Thang màu cố định Fuel % (0% – 200%): Cố định 100% xanh lá chuẩn, giảm dần về trắng (0%) và tăng dần lên vàng (150%) → đỏ (200%), giúp sửa ô nào chỉ đổi màu ô đó.\n• Bản đồ nhiệt AFR (AFR Map): Tô màu trực tiếp theo độ lệch AFR thực tế so với Target AFR (Xanh dương = Dư xăng, Xanh lá = Chuẩn, Đỏ = Thiếu xăng).\n• Chỉ số mẫu (Hit Count) & Tâm ngắm: Số nhỏ góc dưới phải báo số mẫu đã thu; nút Crosshairs bật/tắt đường kẻ tâm ngắm.",
                    "5. Thao tác & Khóa bảo vệ ô (Lock)" to "• Chọn & Quét vùng (90ms): Chạm chọn 1 ô, chạm khựng 90ms rồi kéo để quét vùng chữ nhật, hoặc nhấn giữ để đặt số (Set). Tự động trả về con trỏ Live sau 3 giây.\n• Khóa cứng vùng map (Lock / Unlock All): Bấm Lock để tô nền xám và khóa cứng các ô đã chuẩn, chặn cả chỉnh tay lẫn AI tự sửa."
                ) else listOf(
                    "1. Next-Gen AI Algorithms" to "• Dynamic O2 Delay: Interpolates exhaust lag from 180ms (2000 RPM) down to 45ms (10000+ RPM) to match WBO2 to the exact combustion cell.\n• 2D Bilinear Cell Weighting: Distributes sample weights across up to 4 adjacent cells by geometric distance for smooth transitions.\n• Fast EMA Filter (α = 0.15): Prioritizes recent samples without being dragged down by old session history.\n• 3D GPR Smoothing (Smooth): Intelligently interpolates neighboring unvisited cells.\n• 3-Mode Acc Fuel (Base / Adjust / Period):\n  - Base (1-D RPM): Captures initial AFR peak (0–220ms) after tip-in for base pump enrichment.\n  - Adjust (2-D Gear\\RPM): Gear-locked (0–6) initial spike trim (0–220ms) for per-gear load balance.\n  - Period (2-D Gear\\RPM): Measures tail AFR (220–550ms) per gear to tune sustain duration.\n  - 600ms cooldown prevents over-rich pumping in traffic. (Order: Base → Adjust → Period).\n• 3-Mode Temp Comp (General / Idle / Run): Auto-separates stationary warm-up (TPS ≤ 2.2%, Speed ≤ 2km/h) from cold riding with fast α = 0.45 learning and hot baseline isolation (65–75°C).",
                    "2. Gatekeeper & DFCO Cut-off Filter" to "• DFCO Cut-off Protection: Automatically rejects deceleration fuel-cut samples (TPS < 2.2%, RPM > 2400, AFR > 15.6 or Inj_PW ≤ 0.25ms) to prevent over-fueling on closed throttle.\n• Real-Time 100ms dTPS Filter: Normalizes throttle rate |dTPS| ≤ 4.5% / 100ms across all ECU polling rates (Accel Enrich accepts dTPS > 4.5%).\n• Engine Temp Threshold: Active at T_Eng ≥ 65°C (Temp Comp active 16°C – 64°C) across full RPM/TPS range.\n• ECU Loop Interlock: Disables native ECU closed-loop feedback while AI Tune is active.",
                    "3. Live Auto-Apply & Safe Review Mode" to "• Live Auto-Apply: When enabled, automatically commits cells with ≥ 4 valid samples and writes directly to the ECU every 3 seconds.\n• Safe Review Mode: When Auto-Apply is off, stopping displays old values (strikethrough) alongside new values (bold red) before pressing ✓ Apply All.",
                    "4. Fixed Color Scale & Visual Indicators" to "• Fixed Fuel % Scale (0% – 200%): Anchors 100% at green, fading to white (0%) and warming through yellow (150%) to red (200%) so unchanged cells keep their color.\n• AFR Deviation Map: Colors cells by real AFR offset from Target AFR (Blue = Rich, Green = On Target, Red = Lean).\n• Hit Count & Crosshairs: Bottom-right counter shows sample hits; Crosshairs toggles real-time tracking lines.",
                    "5. Touch Controls & Cell Lock Protection" to "• Tap & Drag Select (90ms): Tap a cell, pause 90ms and drag to select a region, or long-press to Set value. Auto-returns to Live cursor after 3s.\n• Cell Lock (Lock / Unlock All): Marks selected cells in gray to block both manual edits and AI updates."
                )
                items.forEach { (head, body) -> Column(Modifier.fillMaxWidth().background(RxColors.bg, RoundedCornerShape(8.dp)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) { Text(head, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RxColors.brandInk); Text(body, fontSize = 11.sp, color = RxColors.text, lineHeight = 15.sp) } }
            }
        }, confirmButton = { TextButton(onClick = { onShowDetail(false) }) { Text(if (isVi) "Đã hiểu" else "Got it", fontWeight = FontWeight.Bold, color = RxColors.brandInk) } })
    }
}

@Composable
private fun AiTuneCell(
    w: Dp, h: Dp, bg: Color, isLiveCell: Boolean = false, isLocked: Boolean = false,
    onTap: () -> Unit, onLongPress: () -> Unit, onLockScroll: (Boolean) -> Unit,
    onDragSelect: (Int, Int) -> Unit, content: @Composable BoxScope.() -> Unit
) {
    val curTap by rememberUpdatedState(onTap)
    val curLong by rememberUpdatedState(onLongPress)
    val curDrag by rememberUpdatedState(onDragSelect)
    val curLock by rememberUpdatedState(onLockScroll)
    Box(
        Modifier
            .size(w, h)
            .background(bg)
            .border(
                width = if (isLiveCell) 1.5.dp else 0.5.dp,
                color = if (isLiveCell) Color(0xFFEF4444) else RxColors.line
            )
            .pointerInput(w, h) {
                val cwPx = w.toPx().coerceAtLeast(1f); val chPx = h.toPx().coerceAtLeast(1f)
                val slop = viewConfiguration.touchSlop * 1.15f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var moved = false; var draggingSel = false; var firedLong = false
                    val startMs = rx.session.WallClock.nowMs()
                    try {
                        while (true) {
                            val ev = withTimeoutOrNull(45L) { awaitPointerEvent() }
                            if (ev == null) {
                                if (!moved && !firedLong && rx.session.WallClock.nowMs() - startMs >= 520L) { firedLong = true; curLong() }
                                continue
                            }
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) {
                                if (!moved && !firedLong) curTap()
                                break
                            }
                            val dx = ch.position.x - down.position.x; val dy = ch.position.y - down.position.y
                            if (!moved && hypot(dx, dy) > slop) {
                                moved = true
                                if (firedLong || rx.session.WallClock.nowMs() - startMs >= 85L) { draggingSel = true; curLock(true); curDrag(0, 0) }
                            }
                            if (draggingSel) {
                                ch.consume()
                                curDrag(round(dy / chPx).toInt(), round(dx / cwPx).toInt())
                            }
                        }
                    } finally {
                        if (draggingSel) curLock(false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
        content = content
    )
}

private fun fuelPercentHeatAi(v: Double): Color {
    val stops = listOf(0.0 to Color(0xFFFFFFFF), 25.0 to Color(0xFFE0F2FE), 50.0 to Color(0xFF06B6D4), 75.0 to Color(0xFF2DD4BF), 100.0 to Color(0xFF16A34A), 125.0 to Color(0xFF84CC16), 150.0 to Color(0xFFEAB308), 175.0 to Color(0xFFEA580C), 200.0 to Color(0xFFDC2626))
    if (v <= 0.0) return lerp(RxColors.card, stops.first().second, 0.56f)
    if (v >= 200.0) return lerp(RxColors.card, stops.last().second, 0.56f)
    var res = stops.last().second
    for (i in 0 until stops.size - 1) {
        val (v0, c0) = stops[i]; val (v1, c1) = stops[i + 1]
        if (v in v0..v1) { res = lerp(c0, c1, ((v - v0) / (v1 - v0)).toFloat()); break }
    }
    return lerp(RxColors.card, res, 0.56f)
}

private fun aiHeat(f: Float): Color {
    val cf = f.coerceIn(0f, 1f)
    val c = if (cf < 0.5f) lerp(Color(0xFF2F6BFF), Color(0xFF2BB673), cf * 2f) else lerp(Color(0xFF2BB673), Color(0xFFE5484D), (cf - 0.5f) * 2f)
    return lerp(RxColors.card, c, 0.42f)
}
