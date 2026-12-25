// 由 scripts/sync_core.py 產生，請改安卓版的原始檔
package kanlu


/** 路線編號標誌。國道為綠邊梅花，省道為藍盾，快速公路為紅盾，縣道、市道為白底方框，鄉道、區道為白底長方框加縣市簡稱。 */
data class RouteSign(val kind: Kind, /** 編號，支線含甲乙丙 */ val number: String, /** 鄉道、區道的縣市簡稱 */ val area: String = "") {
    enum class Kind { NATIONAL, PROVINCIAL, EXPRESSWAY, COUNTY, TOWNSHIP }

    /** 寬與高的比例 */
    val aspect get() = if (kind == Kind.TOWNSHIP) 1.1f + .27f * (area.length + number.length) else 1f

    companion object {
        private const val MOST = 2
        private const val BRANCH = "[甲乙丙丁戊]?"
        private val NATIONAL = Regex("國道 ?(\\d+$BRANCH)號?")
        private val PROVINCIAL = Regex("[台臺](\\d{1,2}$BRANCH)線?")
        private val COUNTY = Regex("(?:[縣市]道?)?([12]\\d\\d$BRANCH)線?")
        private val TOWNSHIP = Regex("([北桃竹苗中彰投雲嘉南高屏宜花東基澎金連])(\\d+(?:-\\d+)?$BRANCH)")
        private val PLAIN = Regex("\\d{1,2}$BRANCH")
        private val EXPRESSWAYS = setOf("61", "62", "62甲", "64", "65", "66", "68", "68甲", "72", "74", "76", "78", "82", "84", "86", "88")

        /**
         * [ref] 為圖資的道路編號，多條共線時以分號隔開；[type] 為道路等級。
         * 只寫一兩位數字的，國道與主要幹道才認得出是哪一種，其餘不畫標誌。
         */
        fun of(ref: String, type: String = ""): List<RouteSign> = ref.split(';').mapNotNull { one(it.trim(), type) }.distinct().take(MOST)

        private fun one(ref: String, type: String): RouteSign? {
            NATIONAL.matchEntire(ref)?.let { return RouteSign(Kind.NATIONAL, it.groupValues[1]) }
            PROVINCIAL.matchEntire(ref)?.let { return provincial(it.groupValues[1]) }
            COUNTY.matchEntire(ref)?.let { return RouteSign(Kind.COUNTY, it.groupValues[1]) }
            TOWNSHIP.matchEntire(ref)?.let { return RouteSign(Kind.TOWNSHIP, it.groupValues[2], it.groupValues[1]) }
            if (!PLAIN.matches(ref) || 'k' in type) return null
            return when (type.firstOrNull()) {
                'M' -> RouteSign(Kind.NATIONAL, ref)
                'T', 'P' -> provincial(ref)
                else -> null
            }
        }

        private fun provincial(number: String) = RouteSign(if (number in EXPRESSWAYS) Kind.EXPRESSWAY else Kind.PROVINCIAL, number)
    }
}
