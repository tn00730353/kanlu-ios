// 由 scripts/sync_core.py 產生，請改安卓版的原始檔
package kanlu

/** 偵測對象的名稱、圖示與語音；科技執法依公告的取締項目細分。 */
enum class Sign(val title: String, val icon: String, val color: Int, /** 科技執法的語音 */ val clip: String = "", val note: String = "") {
    FIXED("固定式測速照相", "fixed", 0xFFE3EDF1.toInt()),
    TUNNEL("隧道測速照相", "tunnel", 0xFFE3EDF1.toInt()),
    RED_SPEED("闖紅燈及測速照相", "redspeed", 0xFFFF5A52.toInt()),
    RED("闖紅燈照相", "light", 0xFFFF5A52.toInt()),
    SECTION("區間測速", "section", 0xFFB3A2FF.toInt()),
    MOBILE("移動式測速照相", "van", 0xFFFFB648.toInt()),
    ROAD("移動式測速路段", "road", 0xFFFFB648.toInt()),
    TECH("路口違規", "tech", 0xFF62DFA3.toInt(), "tech", "請依號誌標線行駛"),
    TECH_RAIL("闖越平交道", "tech_rail", 0xFF62DFA3.toInt(), "tech_rail", "平交道路段，請小心行駛"),
    TECH_LRT("輕軌路口", "tech_lrt", 0xFF62DFA3.toInt(), "tech_lrt", "請依號誌行駛"),
    TECH_SIDEWALK("騎上人行道", "tech_sidewalk", 0xFF62DFA3.toInt(), "tech_sidewalk", "機車請勿行駛人行道"),
    TECH_RED("闖紅燈", "tech_red", 0xFF62DFA3.toInt(), "tech_red", "闖紅燈照相"),
    TECH_PED("未停讓行人", "tech_ped", 0xFF62DFA3.toInt(), "tech_ped", "請停讓行人"),
    TECH_PARK("違規停車", "tech_park", 0xFF62DFA3.toInt(), "tech_park", "違停檢測"),
    TECH_TRUCK("大型車違規", "tech_truck", 0xFF62DFA3.toInt(), "tech_truck", "大型車檢測"),
    TECH_BAN("限制車種違規駛入", "tech_truck", 0xFF62DFA3.toInt(), "tech", "限制車種路段"),
    TECH_TURN("違規轉彎", "tech_turn", 0xFF62DFA3.toInt(), "tech_turn", "請依號誌轉彎");

    /** 同一處接在別的項目後面講時用的語音，省去重複的「前方科技執法」 */
    val also: String
        get() = when (this) {
            TECH, TECH_BAN -> "also"
            TECH_RAIL, TECH_LRT, TECH_PED, TECH_TURN -> clip.replace("tech", "also")
            else -> clip
        }

    companion object {
        private val TOPICS = listOf(
            Regex("平交道") to TECH_RAIL,
            Regex("占用大貨車專用道") to TECH_TRUCK,
            Regex("限制車種") to TECH_BAN,
            Regex("行駛人行道") to TECH_SIDEWALK,
            Regex("闖紅燈") to TECH_RED,
            Regex("行人") to TECH_PED,
            Regex("違規停車|違停|併排|臨停") to TECH_PARK,
            Regex("大型車|大貨車") to TECH_TRUCK,
            Regex("違規[左右]轉|違左|違規轉彎|禁止[左右]轉") to TECH_TURN
        )
        /** 整份資料集只取締單一項目時，地址不會再寫：平交道闖越照相、高雄市不停讓行人科技執法、高雄市輕軌沿線科技執法 */
        private val SOURCES = mapOf("rail-cross" to TECH_RAIL, "kh-ped" to TECH_PED, "kh-ped2" to TECH_PED, "kh-lrt" to TECH_LRT)

        fun of(kind: CamKind) = when (kind) {
            CamKind.FIXED -> FIXED
            CamKind.RED_SPEED -> RED_SPEED
            CamKind.RED -> RED
            CamKind.SECTION -> SECTION
            CamKind.MOBILE -> MOBILE
            CamKind.TECH -> TECH
        }

        /** 公告沒有寫明項目的科技執法一律歸為「路口違規」，不推測。 */
        fun of(kind: CamKind, address: String, source: String) = when {
            kind == CamKind.TECH -> TOPICS.firstOrNull { it.first.containsMatchIn(address) }?.second ?: SOURCES[source] ?: TECH
            kind == CamKind.FIXED && "隧道" in address -> TUNNEL
            else -> of(kind)
        }
    }
}
