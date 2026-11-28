package io.github.xeno_hf.rex.ui
import androidx.compose.runtime.mutableStateOf
import rx.defs.Loga
import rx.session.Recorder
import xb.tune.*
import kotlin.math.*

expect suspend fun queryOnlineAi(apiKey: String, prompt: String): String
data class TableGridProposal(
    val key: String, val tableId: Int, val titleVi: String, val titleEn: String, val unit: String,
    val cornerLabel: String, val xValues: FloatArray, val yValues: FloatArray, val hasYAxis: Boolean,
    val currentGrid: Array<DoubleArray>, val proposedGrid: Array<DoubleArray>, val deltaGrid: Array<DoubleArray>,
    val changedCells: Map<Cell, Double>, val hasActiveTune: Boolean, val active: Boolean,
    val noteVi: String, val noteEn: String
)
object AiNavBridge { val targetItemKey = mutableStateOf<String?>(null); val targetTableId = mutableStateOf<Int?>(null) }

fun resolveRealTableId(tune: Tune?, key: String, candidates: List<Int>): Int {
    val t = tune ?: return candidates.first()
    for (id in candidates) { if (t.definition(id) != null && t.rows(id) != null) return id }
    val item = (CalItems.items(0) + CalItems.items(1) + CalItems.items(2)).find { it.key == key }
    if (item != null) { item.tables.firstOrNull { t.definition(it) != null && t.rows(it) != null }?.let { return it } }
    return candidates.first()
}

private fun parseAiTag(aiText: String, tag: String): Double? {
    val idx = aiText.indexOf("[AI_DATA]", ignoreCase = true)
    val scopeText = if (idx >= 0) aiText.substring(idx) else aiText
    val m = Regex("""\b$tag\s*[:=]\s*([+-]?\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE).find(scopeText) ?: return null
    return m.groupValues.getOrElse(1) { "" }.toDoubleOrNull()?.takeIf { abs(it) > 0.05 }
}

private fun parseAiSection(aiText: String, tag: String, keywords: List<String>, minAbs: Double, maxAbs: Double): Double? {
    parseAiTag(aiText, tag)?.let { return it.coerceIn(-maxAbs, maxAbs) }
    if (aiText.isBlank()) return null
    val secNo = when (tag.uppercase()) { "FUEL" -> 1; "SPARK" -> 2; "INJ" -> 3; "ACC" -> 4; "COLD" -> 5; else -> 0 }
    val secLine = aiText.lines().firstOrNull { l ->
        val t = l.trim().replace(Regex("^#+\\s*"), "").replace("**", "")
        (secNo > 0 && Regex("""^$secNo[\.\)\-:]""").containsMatchIn(t)) || keywords.any { k -> t.contains(k, true) }
    } ?: return null
    val signed = Regex("""([+-]\d+(?:\.\d+)?)""").find(secLine)?.groupValues?.getOrElse(1) { "" }?.toDoubleOrNull()
    if (signed != null && abs(signed) in minAbs..maxAbs) return signed
    val num = Regex("""(\d+(?:\.\d+)?)""").find(secLine)?.groupValues?.getOrElse(1) { "" }?.toDoubleOrNull() ?: return null
    if (num !in minAbs..maxAbs) return null
    val isNeg = listOf("giảm", "lùi", "bớt", "trễ", "muộn", "decrease", "retard", "reduce").any { secLine.contains(it, true) }
    return if (isNeg) -num else num
}
fun buildAllTableProposals(loga: Loga, tune: Tune?, aiText: String = ""): List<TableGridProposal> {
    fun colBy(vararg ks: String): Int = loga.names.indexOfFirst { n -> ks.any { k -> n.equals(k, true) || n.contains(k, true) } }

    val cRpm = colBy("RPM"); val cTps = colBy("TPS"); val cAfr = colBy("WBO2", "AFR"); val cTgt = colBy("AFR_Target", "TargetAFR")
    val cTemp = colBy("T_Eng", "Temp"); val cKnock = colBy("Knock")
    val avgTemp = if (cTemp >= 1 && loga.rows.isNotEmpty()) loga.rows.map { it.getOrElse(cTemp) { 90.0 } }.average() else 90.0
    val isCold = avgTemp in 20.0..79.9

    val aiVals = listOf(
        parseAiSection(aiText, "FUEL", listOf("bảng xăng", "xăng chính", "fuel", "xăng"), 0.5, 25.0),
        (parseAiSection(aiText, "AFR", listOf("afr mục tiêu", "target afr", "hòa khí", "afr"), 0.1, 2.5) ?: if (aiText.isNotBlank()) -0.4 else null),
        parseAiSection(aiText, "SPARK", listOf("bảng lửa", "đánh lửa", "spark", "góc lửa", "lửa"), 0.5, 10.0),
        parseAiSection(aiText, "INJ", listOf("góc phun", "thời điểm phun", "inj", "phun"), 1.0, 60.0),
        parseAiSection(aiText, "ACC", listOf("tăng tốc", "thốc ga", "accel", "hụt ga"), 0.5, 25.0),
        if (isCold) parseAiSection(aiText, "COLD", listOf("nhiệt độ", "máy nguội", "cold", "temp"), 0.5, 25.0) else null
    )

    fun makeTable(key: String, cands: List<Int>, tVi: String, tEn: String, unit: String, mode: Int, active: Boolean, nVi: String, nEn: String): TableGridProposal {
        val realId = resolveRealTableId(tune, key, cands)
        val def = tune?.definition(realId); val rows = tune?.rows(realId)
        val ax = def?.let { (tune.axisX(it) as? AxisLookup.Found)?.axis }
        val ay = def?.let { (tune.axisY(it) as? AxisLookup.Found)?.axis }
        val nx = if (def != null && rows != null) minOf(tune.effectiveColumns(def), def.storedColumns, rows.firstOrNull()?.size ?: 0) else (if (mode == 5) 9 else 11)
        val ny = if (def != null && rows != null) minOf(tune.effectiveRows(def), def.storedRows, rows.size) else (if (mode == 4 || mode == 5) 1 else 14)
        val xVals = ax?.values?.copyOf(nx) ?: FloatArray(nx) { i -> if (mode == 5) (20f + i * 10f) else (i * 10f) }
        val hasY = (ay != null || ny > 1)
        val yVals = if (hasY) (ay?.values?.copyOf(ny) ?: FloatArray(ny) { i -> 1000f + i * 500f }) else floatArrayOf(0f)
        val xTag = (ax?.name ?: def?.scaleX ?: if (mode == 5) "Temp" else "TPS").substringBefore('_').takeIf { it.isNotBlank() && it != "NA" } ?: ""
        val yTag = if (hasY) ((ay?.name ?: def?.scaleY ?: "RPM").substringBefore('_').takeIf { it.isNotBlank() && it != "NA" } ?: "") else ""
        val corner = when { yTag.isNotEmpty() && xTag.isNotEmpty() -> "$yTag/$xTag"; yTag.isNotEmpty() -> yTag; else -> xTag }
        val baseVal = when (mode) { 1 -> 13.4; 2 -> 24.0; 3 -> 330.0; else -> 0.0 }
        val cur = Array(ny) { y -> DoubleArray(nx) { x -> if (def != null && rows != null) Convert.rawToPhysical(def, rows[y][x]) else baseVal } }
        val prop = Array(ny) { y -> DoubleArray(nx) { x -> cur[y][x] } }; val delta = Array(ny) { DoubleArray(nx) }; val edits = LinkedHashMap<Cell, Double>()
        val xIsRpm = xTag.contains("RPM", true) || (xVals.maxOrNull() ?: 0f) > 500f
        if (active && nx > 0 && ny > 0) {
            val aiVal = aiVals[mode]
            if (aiVal != null && abs(aiVal) > 0.05) {
                val step = if (mode == 1) round(aiVal * 10.0) / 10.0 else round(aiVal * 2.0) / 2.0
                for (y in 0 until ny) for (x in 0 until nx) {
                    val tpsV = if (mode == 5) 50f else if (xIsRpm) yVals[y] else xVals[x]
                    val rpmV = if (!hasY) 4500f else if (xIsRpm) xVals[x] else yVals[y]
                    val inZone = when (mode) { 4 -> if (xIsRpm) xVals[x] in 1500f..8500f else tpsV in 10f..70f; 5 -> xVals[x] in 20f..75f; else -> rpmV in 2500f..11000f && tpsV in 10f..100f }
                    if (inZone) { val nv = cur[y][x] + step; prop[y][x] = nv; delta[y][x] = step; edits[Cell(y, x)] = nv }
                }
            }
        }
        return TableGridProposal(key, realId, tVi, tEn, def?.unit?.takeIf { it.isNotBlank() && it != "NA" } ?: unit, corner, xVals, yVals, hasY, cur, prop, delta, edits, def != null && rows != null, active, nVi, nEn)
    }

    return listOf(
        makeTable("CalItem_FuelAdj", listOf(4, 140, 141), "Bảng xăng chính TPS", "Main TPS Fuel Table", "%", 0, true, "Hiệu chỉnh % xăng theo bản đồ gốc", "Fuel trim % matching native grid"),

        makeTable("CalItem_Spark", listOf(74, 6), "Bảng lửa (Spark Angle)", "Ignition Spark Table", "°", 2, true, "Góc đánh lửa sớm an toàn chống kích nổ", "Ignition advance angle"),
        makeTable("CalItem_InjAngle", listOf(61, 12), "Góc phun nhiên liệu", "Injection Timing Angle", "°", 3, true, "Thời điểm phun nhiên liệu tối ưu", "Injection end timing"),
        makeTable("CalItem_FuelAcc", listOf(21, 10), "Bù xăng khi tăng tốc", "Accel Enrichment", "%", 4, true, "Bù xăng chống hụt ga đầu", "Transient throttle enrichment"),
        makeTable("CalItem_TempComp", listOf(41, 2), "Bù xăng tổng theo nhiệt độ", "Temp Fuel Compensation", "%", 5, isCold, if (isCold) "Máy nguội (${Recorder.fmt(avgTemp, 1)}°C): Cần bù xăng" else "Máy nóng (${Recorder.fmt(avgTemp, 1)}°C ≥ 80°C): Không cần sửa", if (isCold) "Cold (${Recorder.fmt(avgTemp, 1)}°C): Trim needed" else "Warm (${Recorder.fmt(avgTemp, 1)}°C ≥ 80°C): No change")
    )
}
fun summarizeLogForAi(name: String, loga: Loga, bikeSpec: String = "Pô xăng lửa", tune: Tune? = null): String {
    val badTokens = listOf("Target", "Ready", "Rich", "AT_En", "Area", "CL", "Flag", "Bit", "Status", "Err", "Malf", "Limit", "Desir", "MGU")
    fun colById(vararg ids: Int): Int = ids.toList().firstNotNullOfOrNull { id -> loga.varIds.indexOf(id).takeIf { it >= 1 } } ?: -1
    fun colBy(vararg ks: String): Int =
        ks.firstNotNullOfOrNull { k -> loga.names.indexOfFirst { it.equals(k, true) }.takeIf { it >= 1 } }
            ?: ks.firstNotNullOfOrNull { k ->
                loga.names.indexOfFirst { n ->
                    n.contains(k, true) && badTokens.none { b -> !k.contains(b, true) && n.contains(b, true) }
                }.takeIf { it >= 1 }
            } ?: -1

    val cRpm = colById(26).takeIf { it >= 1 } ?: colBy("RPM", "Eng_RPM")
    val cTps = colById(34).takeIf { it >= 1 } ?: colBy("TPS_Percent", "TPS")
    val cAfr = colById(55, 87, 88).takeIf { it >= 1 } ?: colBy("iAF_A_AFR", "AFR_WBO2", "WBO2_AFR", "iAF_B_AFR", "WBO2", "AFR")
    val cTgt = colById(20).takeIf { it >= 1 } ?: colBy("AFR_Target", "TargetAFR")
    val cSa = colById(25).takeIf { it >= 1 } ?: colBy("SA", "Spark")
    val cMap = colById(144).takeIf { it >= 1 } ?: colBy("MapNum")

    val activeMapNum = if (cMap >= 1 && loga.rows.isNotEmpty()) {
        loga.rows.map { it.getOrElse(cMap) { 1.0 }.toInt() }.filter { it in 1..3 }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 1
    } else 1
    val targetAfrTableCands = when (activeMapNum) {
        2 -> listOf(933, 54, 33)
        3 -> listOf(966, 54, 33)
        else -> listOf(54, 933, 966, 33)
    }

    val sb = StringBuilder().appendLine("File: $name | Mau: ${loga.rows.size} | Xe: $bikeSpec | Map dang chay: Map $activeMapNum")

    if (loga.rows.isNotEmpty()) {
        val rpms = if (cRpm >= 1) loga.rows.map { it.getOrElse(cRpm) { 0.0 } }.filter { it > 300.0 } else emptyList()
        val tpss = if (cTps >= 1) loga.rows.map { it.getOrElse(cTps) { 0.0 } }.filter { it in 0.0..100.0 } else emptyList()
        val minRpm = rpms.minOrNull()?.toInt() ?: 0
        val maxRpm = rpms.maxOrNull()?.toInt() ?: 0
        val maxTps = tpss.maxOrNull() ?: 0.0
        sb.appendLine("GIOI HAN DU LIEU THUC TE TRONG LOG: RPM tu $minRpm den $maxRpm rpm | Max TPS cao nhat dat duoc = ${Recorder.fmt(maxTps, 1)}% (TUYET DOI KHONG nhac den muc TPS cao hon ${Recorder.fmt(maxTps, 1)}%).")
    }

    var ecuModeAfr: Double? = null
    val tagId = resolveRealTableId(tune, "CalItem_TagAFR", targetAfrTableCands)
    val tagDef = tune?.definition(tagId); val tagRows = tune?.rows(tagId)
    if (tagDef != null && tagRows != null) {
        val vals = tagRows.flatMap { r -> r.map { Convert.rawToPhysical(tagDef, it) } }.filter { it in 11.2..16.5 }
        ecuModeAfr = vals.groupingBy { (it * 10).toInt() }.eachCount().maxByOrNull { it.value }?.key?.let { it / 10.0 }
    }
    if (ecuModeAfr == null && cTgt >= 1 && loga.rows.isNotEmpty()) {
        val logTgts = loga.rows.map { it.getOrElse(cTgt) { 0.0 } }.filter { it in 11.2..16.5 }
        ecuModeAfr = logTgts.groupingBy { (it * 10).toInt() }.eachCount().maxByOrNull { it.value }?.key?.let { it / 10.0 }
    }
    if (ecuModeAfr != null) {
        sb.appendLine("AFR muc tieu dang dat trong ECU (Map $activeMapNum - Bang #$tagId) = ${Recorder.fmt(ecuModeAfr, 2)} (Hay dung dung con so nay khi bao cao AFR muc tieu hien tai).")
    }

    var sensorInvalid = false
    if (cAfr >= 1 && loga.rows.isNotEmpty()) {
        val rawAfrs = loga.rows.map { it.getOrElse(cAfr) { 0.0 } }
        val validAfrs = rawAfrs.filter { it in 9.5..18.5 }
        val avgRaw = rawAfrs.average()
        if (validAfrs.isEmpty() || avgRaw > 19.0) {
            sensorInvalid = true
            sb.appendLine("CANH BAO CAM BIEN WBO2 (${loga.names.getOrElse(cAfr) { "WBO2" }}): Cam bien dang bao ${Recorder.fmt(avgRaw, 1)} (Che do Demo hoac chua gan cam bien WBO2 - Chua co du lieu AFR thuc te, TUYET DOI KHONG bao gia tri AFR thuc te la 12.7 hay so khac).")
        }
    }

    sb.appendLine("[DU LIEU GOC CAC BANG DANG CAI DAT TRONG ECU]:")
    if (tagDef != null && tagRows != null) {
        val afrFlat = tagRows.flatMap { r -> r.map { Convert.rawToPhysical(tagDef, it) } }.filter { it in 10.0..18.0 }
        if (afrFlat.isNotEmpty()) {
            sb.appendLine("- Bang AFR muc tieu (#$tagId - Map $activeMapNum): Min=${Recorder.fmt(afrFlat.min(), 2)}, Avg=${Recorder.fmt(afrFlat.average(), 2)}, Max=${Recorder.fmt(afrFlat.max(), 2)} AFR")
        }
    }
    buildAllTableProposals(loga, tune).forEach { tbl ->
        if (tbl.hasActiveTune && tbl.currentGrid.isNotEmpty() && tbl.currentGrid[0].isNotEmpty()) {
            val flat = tbl.currentGrid.flatMap { it.toList() }
            val rMid = tbl.currentGrid.size / 2
            val cMid = tbl.currentGrid[0].size / 2
            val vIdle = tbl.currentGrid[0][0]
            val vMid = tbl.currentGrid[rMid][cMid]
            val vMaxLoad = tbl.currentGrid[tbl.currentGrid.lastIndex][tbl.currentGrid[0].lastIndex]
            sb.appendLine("- #${tbl.tableId} (${tbl.titleVi} [${tbl.unit}]): Min=${Recorder.fmt(flat.min(), 1)}, Avg=${Recorder.fmt(flat.average(), 1)}, Max=${Recorder.fmt(flat.max(), 1)} | Mau goc: Tai thap=${Recorder.fmt(vIdle, 1)}, Tai trung=${Recorder.fmt(vMid, 1)}, Tai cao=${Recorder.fmt(vMaxLoad, 1)} | ${tbl.noteVi}")
        } else {
            sb.appendLine("- #${tbl.tableId} (${tbl.titleVi}): ${tbl.noteVi} (Chua ket noi/chua nap ban map goc)")
        }
    }

    if (!sensorInvalid && cRpm >= 1 && cTps >= 1 && cAfr >= 1) {
        for ((rRng, rLbl) in listOf(0.0..2500.0 to "1000-2500", 2500.0..5500.0 to "2500-5500", 5500.0..8500.0 to "5500-8500", 8500.0..20000.0 to ">8500"))
            for ((tRng, tLbl) in listOf(0.0..15.0 to "0-15%", 15.0..50.0 to "15-50%", 50.0..105.0 to "50-100%")) {
                val sub = loga.rows.filter { it.getOrElse(cRpm) { 0.0 } in rRng && it.getOrElse(cTps) { 0.0 } in tRng }
                if (sub.size >= 3) {
                    val validAfrSub = sub.map { it.getOrElse(cAfr) { 0.0 } }.filter { it in 9.5..18.5 }
                    if (validAfrSub.isNotEmpty()) {
                        val afr = validAfrSub.average()
                        val defTgt = ecuModeAfr ?: if (tRng.start >= 50.0) 12.6 else 13.4
                        val validTgts = if (cTgt >= 1) sub.map { it.getOrElse(cTgt) { 0.0 } }.filter { it in 11.2..16.5 } else emptyList()
                        val tgt = if (validTgts.isNotEmpty()) validTgts.average() else defTgt
                        val sa = if (cSa >= 1) sub.map { it.getOrElse(cSa) { 0.0 } }.average() else 0.0
                        sb.appendLine("* RPM[$rLbl] TPS[$tLbl]: AFR=${Recorder.fmt(afr, 2)} (Tgt ${Recorder.fmt(tgt, 2)} -> FuelAdj ${Recorder.fmt(((afr/tgt)-1)*100, 1)}%), SA=${Recorder.fmt(sa, 1)}deg")
                    }
                }
            }
    }
    return sb.toString()
}
