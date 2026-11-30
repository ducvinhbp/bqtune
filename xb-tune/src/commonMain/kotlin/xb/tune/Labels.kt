package xb.tune

/**
 * 表與群組給人看的名稱和說明。
 * 每一項有多種語言；找不到指定語言時退回英文，再退回內部名稱。
 */
class Labels(
    private val groups: Map<String, Map<String, String>>,
    private val shortNames: Map<Int, Map<String, String>>,
    private val descriptions: Map<Int, Map<String, String>>,
) {
    fun group(name: String, lang: String): String = pick(groups[name], lang) ?: name
    /** 短名；沒有時使用默認名稱 mapping，再沒有則回 null 顯示內部名稱。 */
    fun shortName(absId: Int, lang: String): String? = pick(shortNames[absId], lang) ?: defaultNameForAbsId(absId, lang)
    fun description(absId: Int, lang: String): String? = pick(descriptions[absId], lang)

    val shortNameCount: Int get() = shortNames.size
    val descriptionCount: Int get() = descriptions.size

    private fun pick(m: Map<String, String>?, lang: String): String? =
        (m?.get(lang) ?: m?.get("en-US"))?.takeIf { it.isNotBlank() }

    private fun defaultNameForAbsId(absId: Int, lang: String): String? {
        val isVi = lang.startsWith("vi", ignoreCase = true)
        return when (absId) {
            1, 26 -> if (isVi) "Xăng nền (Fuel Base)" else "Fuel Base"
            2 -> if (isVi) "Ngắt xăng giảm tốc (DFCO)" else "Decel Fuel Cut"
            20 -> if (isVi) "Hòa khí mục tiêu (Target AFR)" else "Target AFR"
            22 -> if (isVi) "Vòng lặp kín (Fuel Closed Loop)" else "Fuel Closed Loop"
            24 -> if (isVi) "Nhiệt độ khí nạp (T_Air)" else "Air Temp"
            25 -> if (isVi) "Góc đánh lửa (Spark Advance)" else "Spark Advance"
            30 -> if (isVi) "Góc phun xăng (Inj Angle)" else "Injection Angle"
            33 -> if (isVi) "Nhiệt độ động cơ (T_Eng)" else "Engine Temp"
            34 -> if (isVi) "Vị trí bướm ga (TPS%)" else "TPS Percent"
            35 -> if (isVi) "Thời gian phun Xilanh 1 (PW1)" else "Injector PW 1"
            51, 124 -> if (isVi) "Tốc độ xe (Vehicle Speed)" else "Vehicle Speed"
            55 -> if (isVi) "Cảm biến oxy băng rộng (AFR WBO2)" else "Wideband AFR"
            59 -> if (isVi) "Hỗ trợ xuất phát (Launch Control)" else "Launch Control"
            61 -> if (isVi) "Bơm tăng tốc (Acc Fuel)" else "Acc Fuel"
            77 -> if (isVi) "Van gió cầm chừng (ISC Air Flow)" else "Idle Air Control"
            78 -> if (isVi) "Tua máy cầm chừng (Idle RPM)" else "Idle RPM Target"
            86 -> if (isVi) "Tự động học xăng (AutoTune)" else "AutoTune Enable"
            98 -> if (isVi) "Thời gian phun Xilanh 2 (PW2)" else "Injector PW 2"
            108 -> if (isVi) "Góc nghiêng xe (TC Lean Angle)" else "TC Lean Angle"
            130 -> if (isVi) "Cấp số hiện tại (Gear Number)" else "Gear Number"
            135 -> if (isVi) "Tay ga điện tử (ETC APS%)" else "Electronic Throttle"
            141 -> if (isVi) "Nổ pô (BackFire / Pop & Bang)" else "Pop & Bang Engine Brake"
            165 -> if (isVi) "Nhiệt độ quạt làm mát (Fan Temp)" else "Fan Temp"
            171 -> if (isVi) "Trợ lực điện Hybrid (MGU eBoost)" else "MGU eBoost"
            177 -> if (isVi) "Giới hạn tua máy (Rev Limiter)" else "RPM Limiter"
            236 -> if (isVi) "Trễ kim phun (Injector Dead Time)" else "Injector Dead Time"
            926 -> if (isVi) "Bù xăng Số 1 (Gear 1 Fuel)" else "Gear 1 Fuel"
            927 -> if (isVi) "Bù xăng Số 2 (Gear 2 Fuel)" else "Gear 2 Fuel"
            928 -> if (isVi) "Bù xăng Số 3 (Gear 3 Fuel)" else "Gear 3 Fuel"
            929 -> if (isVi) "Bù xăng Số 4 (Gear 4 Fuel)" else "Gear 4 Fuel"
            930 -> if (isVi) "Bù xăng Số 5 (Gear 5 Fuel)" else "Gear 5 Fuel"
            931 -> if (isVi) "Bù xăng Số 6 (Gear 6 Fuel)" else "Gear 6 Fuel"
            991 -> if (isVi) "Giảm mô-men chống xoè (TCS Reduction)" else "TCS Torque Reduction"
            1094 -> if (isVi) "Đánh lửa Xilanh 2 (Spark 2)" else "Spark Advance 2"
            1095 -> if (isVi) "Bù lửa Xilanh 2 (Spark 2 Offset)" else "Spark 2 Offset"
            1265 -> if (isVi) "Thời gian ngắt số nhanh (QS Cut Time)" else "QuickShifter Cut Time"
            else -> null
        }
    }

    operator fun plus(other: Labels): Labels =
        Labels(groups + other.groups, shortNames + other.shortNames, descriptions + other.descriptions)

    companion object {
        val EMPTY = Labels(emptyMap(), emptyMap(), emptyMap())

        /** 三份檔案都可省略。[idOffset]：附掛定義檔的表號位移。 */
        fun parse(groupDes: String?, tabShortName: String?, paraAndVarDes: String?, idOffset: Int = 0): Labels {
            fun texts(e: XmlElement) = e.children.associate { it.name to it.innerText.trim() }
            val groups = HashMap<String, Map<String, String>>()
            if (groupDes != null) for (g in Xml.parse(groupDes).children("Group")) {
                groups[g.attr("name") ?: continue] = texts(g)
            }
            fun byId(nodes: List<XmlElement>): Map<Int, Map<String, String>> {
                val out = HashMap<Int, Map<String, String>>()
                for (t in nodes) {
                    val id = t.attr("absid")?.trim()?.toIntOrNull() ?: continue
                    // 負的表號是 STX 介面用的虛擬項目，不加位移
                    out[if (id >= 0) id + idOffset else id] = texts(t)
                }
                return out
            }
            val short = if (tabShortName != null) byId(Xml.parse(tabShortName).children("Tab")) else emptyMap()
            val desc = if (paraAndVarDes != null) byId(Xml.parse(paraAndVarDes).child("Table")?.children("Tab") ?: emptyList()) else emptyMap()
            return Labels(groups, short, desc)
        }
    }
}
