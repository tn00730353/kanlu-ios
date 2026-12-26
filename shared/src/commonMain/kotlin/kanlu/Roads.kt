// 由 scripts/sync_core.py 產生，請改安卓版的原始檔
package kanlu

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

/** 機車能不能走。[UNKNOWN] 為資料沒有註明，畫面不下結論。 */
enum class MotoRule { UNKNOWN, ALLOWED, SMALL_BANNED, BANNED }

/** 分隔線的畫法。[UNKNOWN] 為資料沒有寫。 */
enum class LineMark { UNKNOWN, DASHED, SOLID, /** 只有左側車道不可跨越 */ SOLID_LEFT, /** 只有右側車道不可跨越 */ SOLID_RIGHT, /** 單條白實線 */ LINE }

/** 路邊標線：紅線禁止臨時停車，黃線禁止停車 */
enum class Curb { UNKNOWN, RED, YELLOW }

/** 路面上的一個車道。[turn] 為指向線（OSM 用字，以 ; 分隔），沒有資料時為空字串；[slow] 為慢車道。 */
class Lane(val turn: String = "", val motoBanned: Boolean = false, val motoOnly: Boolean = false, val busOnly: Boolean = false, val slow: Boolean = false) {
    /** 靠路邊、比一般車道窄的 */
    val narrow get() = slow || motoOnly
}

/**
 * 一段道路，資料為 OpenStreetMap。[lats]、[lons] 依車道標註的「前進」方向排列。
 * 車道數只用資料寫明的值：[lanes] 為雙向合計（單行道為全部），[forward]、[backward] 為各方向，0 表示沒有寫。
 */
class Road(
    val name: String, val ref: String, val type: String, val layer: Int, private val lanes: Int, private val forward: Int, private val backward: Int,
    private val turns: Pair<String, String>, private val moto: Pair<String, String>,
    /** 雙向之間的黃線 */ val center: LineMark, private val change: Pair<String, String>, private val curbs: Pair<Curb, Curb>, val lats: DoubleArray, val lons: DoubleArray,
    /** 路段速限，前進與後退方向；0 表示沒有寫 */ private val limits: Pair<Int, Int> = 0 to 0,
    /** 右側、左側有沒有人行道，以線的方向為準 */ private val walks: Pair<Boolean, Boolean> = false to false
) {
    val oneway = 'o' in type
    /** 有逐車道的標註，或是國道、快速公路。平面道路只寫一個總數的常與現場不符，不採用。 */
    private val detailed = type[0] in "MT" || forward + backward > 0 || listOf(turns, moto, change).any { it.first.isNotEmpty() || it.second.isNotEmpty() }
    val noMarkings = 'n' in type
    val rule = when {
        'x' in type -> MotoRule.BANNED
        's' in type -> MotoRule.SMALL_BANNED
        'y' in type -> MotoRule.ALLOWED
        else -> MotoRule.UNKNOWN
    }
    val bikeBanned = 'c' in type
    /** 高架、橋、隧道、匝道；一般平面道路為空字串 */
    val level = when {
        't' in type -> "隧道"
        'v' in type -> "高架"
        'b' in type -> "橋"
        'k' in type -> "匝道"
        else -> ""
    }

    /** 某一方向的車道，由左到右；資料不足時為空。 */
    fun lanesFor(reverse: Boolean): List<Lane> {
        if (!detailed) return emptyList()
        val turn = (if (reverse) turns.second else turns.first).takeIf { it.isNotEmpty() }?.split('|').orEmpty()
        val rules = (if (reverse) moto.second else moto.first).takeIf { it.isNotEmpty() }?.split('|').orEmpty()
        val sizes = listOf(if (oneway) lanes else counted(reverse), turn.size, rules.size).filter { it > 0 }.distinct()
        // 各標籤的車道數對不上時，資料有誤，不採用
        val n = sizes.singleOrNull() ?: return emptyList()
        if (RoadPack.CONFLICT in rules) return emptyList()
        return List(n) { i ->
            val rule = rules.getOrNull(i)
            Lane(turn.getOrElse(i) { "" }.takeIf { it != "none" }.orEmpty(), rule == "no", rule == "designated", rule == RoadPack.BUS)
        }
    }

    /**
     * 與政府資料核對後的車道：[official] 為核對一致的數目，0 為互相矛盾，null 為這一段沒有官方資料。
     * 只有總數、原本不採用的平面道路，核對一致時可以顯示。
     */
    fun checkedLanes(reverse: Boolean, official: Int?): List<Lane> {
        if (official == 0) return emptyList()
        val own = lanesFor(reverse)
        if (official == null || own.size == official) return own
        if (own.isNotEmpty() || detailed) return emptyList()
        // 圖資沒寫車道數的雙向道路，現場登記為一邊一車道
        if (lanes == 0 && official == 1 && !oneway) return listOf(Lane())
        return if (oneway && lanes == official || !oneway && lanes == official * 2) List(official) { Lane() } else emptyList()
    }

    /** 相鄰車道之間的白線，由左到右；依各車道能否變換判斷 */
    fun dividers(reverse: Boolean, lanes: Int): List<LineMark> {
        val rules = (if (reverse) change.second else change.first).split('|')
        if (lanes < 2) return emptyList()
        if (rules == listOf("no")) return List(lanes - 1) { LineMark.SOLID }
        if (rules.size != lanes) return List(lanes - 1) { LineMark.UNKNOWN }
        return List(lanes - 1) { i ->
            val left = rules[i]
            val right = rules[i + 1]
            if (left.isEmpty() || right.isEmpty()) return@List LineMark.UNKNOWN
            val fromLeft = left != "no" && left != "not_right" && left != "only_left"
            val fromRight = right != "no" && right != "not_left" && right != "only_right"
            if (fromLeft && fromRight) LineMark.DASHED else if (fromLeft) LineMark.SOLID_RIGHT else if (fromRight) LineMark.SOLID_LEFT else LineMark.SOLID
        }
    }

    fun limit(reverse: Boolean) = if (reverse) limits.second else limits.first

    /** 行進方向右側有人行道 */
    fun walk(reverse: Boolean) = if (reverse) walks.second else walks.first

    /** 行進方向右側的路邊標線 */
    fun curb(reverse: Boolean) = if (reverse) curbs.second else curbs.first

    /** 雙向道路其中一向的車道數。沒寫時，只有能由合計確定才算：對向已知，或雙向各一。其他情況不平分，回傳 0。 */
    private fun counted(reverse: Boolean): Int {
        val own = if (reverse) backward else forward
        val other = if (reverse) forward else backward
        return if (own > 0) own else if (other in 1 until lanes) lanes - other else if (other == 0 && lanes == 2) 1 else 0
    }
}

/** 道路圖資的打包格式：每 0.01 度一格，各自壓縮，需要時才解開所在的一格。 */
object RoadPack {
    private const val MAGIC = 0x4B4C5244
    const val VERSION = 4
    /** 逐車道欄位的公車專用道 */
    const val BUS = "bus"
    /** 逐車道的標籤互相對不上 */
    const val CONFLICT = "?"
    /** 機車待轉區的記號 */
    const val BOX = "#待轉"
    const val DIRECT = "#直左"
    const val TWO_STAGE = "#兩段"
    const val NO_MOTO = "#禁機車"
    const val WIDE = "#三車道"
    /** 由航照判讀的車道 */
    const val VIEWED = "#參考"
    private const val MARGIN = 0.0004
    private val CLASSES = mapOf(
        "motorway" to "M", "trunk" to "T", "primary" to "P", "secondary" to "S", "tertiary" to "R",
        "unclassified" to "L", "residential" to "L", "living_street" to "L"
    )
    private val DISPLACEMENT = Regex("2[45]\\d")

    fun key(lat: Double, lon: Double) = floor(lat * 100).toInt() * 100_000 + floor(lon * 100).toInt()

    /** 由 OSM 標籤與線形產生一列；不需要的道路回傳 null。 */
    fun encode(tags: Map<String, String>, lats: DoubleArray, lons: DoubleArray): String? {
        val highway = tags["highway"] ?: return null
        // 有名字的服務道路多半是巷弄，沒有名字的是停車場通道、私人車道
        val named = highway == "service" && !tags["name"].isNullOrBlank()
        val kind = CLASSES[highway.removeSuffix("_link")] ?: if (named) "L" else return null
        if (lats.size < 2 || tags["area"] == "yes") return null
        fun tag(key: String) = tags[key]?.replace('\t', ' ')?.trim().orEmpty()
        val name = tag("name:zh").ifEmpty { tag("name") }
        val ref = tag("ref:zh").ifEmpty { tag("ref") }
        val backwards = tag("oneway") == "-1"
        val oneway = backwards || tag("oneway") in setOf("yes", "true", "1") || (kind == "M" && tag("oneway") != "no") || tag("junction") == "roundabout"
        val bridge = tag("bridge").let { it.isNotEmpty() && it != "no" }
        val type = buildString {
            append(kind)
            if (highway.endsWith("_link")) append('k')
            if (tag("tunnel").let { it.isNotEmpty() && it != "no" }) append('t')
            else if (bridge && (tag("bridge") == "viaduct" || "高架" in name + tag("alt_name") + tag("bridge:name") + tag("bridge:name:zh"))) append('v')
            else if (bridge) append('b')
            else if ("高架" in name) append('v')
            if (oneway) append('o')
            if (tag("lane_markings") == "no") append('n')
            append(motoRule(kind, tags))
            if (tag("bicycle") == "no" || kind == "M" || tag("motorroad") == "yes") append('c')
        }
        fun count(key: String) = tag(key).toIntOrNull()?.takeIf { it in 1..12 } ?: 0
        val order = if (backwards) lats.indices.reversed() else lats.indices
        // 單行道的標籤不分方向；oneway=-1 時同樣是指實際行車方向
        fun pair(key: String) = if (oneway) (tag("$key:lanes").ifEmpty { tag("$key:lanes:forward") } to "")
        else (tag("$key:lanes:forward") to tag("$key:lanes:backward"))
        val turns = pair("turn")
        val moto = laneRules(pair("motorcycle"), pair("moped"), listOf(pair("bus"), pair("psv")), listOf(pair("motor_vehicle"), pair("vehicle")))
        val change = pair("change").let { (f, b) -> f.ifEmpty { if (tag("change") == "no") "no" else "" } to b.ifEmpty { if (tag("change") == "no") "no" else "" } }
        val center = when {
            oneway -> LineMark.UNKNOWN
            tag("divider") in setOf("double_solid_yellow", "double_solid_line", "solid_line") || tag("overtaking") == "no" -> LineMark.SOLID
            tag("divider") == "dashed_line" || tag("overtaking") in setOf("yes", "both") -> LineMark.DASHED
            else -> LineMark.UNKNOWN
        }
        val curbs = (curb(tags, "right") to curb(tags, "left")).let { if (backwards) it.second to it.first else it }
        val line = StringBuilder()
        var x = 0L
        var y = 0L
        for (i in order) {
            val la = round(lats[i] * 1e5)
            val lo = round(lons[i] * 1e5)
            if (line.isNotEmpty()) line.append(' ')
            line.append(la - y).append(' ').append(lo - x)
            y = la
            x = lo
        }
        return listOf(name, ref, type, tag("layer").toIntOrNull() ?: 0, count("lanes"), count("lanes:forward"), count("lanes:backward"),
            turns.first, turns.second, moto.first, moto.second, center.ordinal, change.first, change.second, curbs.first.ordinal, curbs.second.ordinal, line).joinToString("\t") + (limitField(::tag, backwards) to walkField(::tag, backwards)).let { (limit, walk) -> if (walk.isEmpty() || kind == "M") limit else limit.ifEmpty { "\t0" } + walk }
    }

    /** 再後面一欄：有人行道的一側，r 右、l 左、b 兩側 */
    private fun walkField(tag: (String) -> String, backwards: Boolean): String {
        val both = tag("sidewalk") in setOf("both", "yes") || tag("sidewalk:both") in setOf("yes", "separate")
        fun side(name: String) = both || tag("sidewalk") == name || tag("sidewalk:$name") in setOf("yes", "separate")
        val (right, left) = (side("right") to side("left")).let { if (backwards) it.second to it.first else it }
        return if (right && left) "\tb" else if (right) "\tr" else if (left) "\tl" else ""
    }

    /** 最後一欄：路段速限，只收單純的數字；兩個方向不同時寫「前進/後退」，沒有時不寫 */
    private fun limitField(tag: (String) -> String, backwards: Boolean): String {
        fun side(key: String) = tag("maxspeed:$key").ifEmpty { tag("maxspeed") }.toIntOrNull()?.takeIf { it in 10..110 } ?: 0
        val (a, b) = (side("forward") to side("backward")).let { if (backwards) it.second to it.first else it }
        return if (a == 0 && b == 0) "" else if (a == b) "\t$a" else "\t$a/$b"
    }

    /** 把機車、公車專用、禁行車輛的逐車道標註併成一欄 */
    private fun laneRules(moto: Pair<String, String>, moped: Pair<String, String>, bus: List<Pair<String, String>>, closed: List<Pair<String, String>>): Pair<String, String> {
        fun merge(side: (Pair<String, String>) -> String): String {
            fun split(p: Pair<String, String>) = side(p).takeIf { it.isNotEmpty() }?.split('|').orEmpty()
            val m = split(moto)
            val s = split(moped)
            val b = bus.map(::split)
            val c = closed.map(::split)
            // 只有一個值時代表整條路，不是逐車道
            val sizes = (listOf(m, s) + b + c).map { it.size }.filter { it > 0 }.distinct()
            if (sizes.isEmpty()) return ""
            val n = sizes.singleOrNull() ?: return CONFLICT
            val out = List(n) { i ->
                when {
                    b.any { it.getOrNull(i) == "designated" } -> BUS
                    s.getOrNull(i) == "designated" || m.getOrNull(i) == "designated" -> "designated"
                    c.any { it.getOrNull(i) == "no" } -> CONFLICT
                    else -> m.getOrNull(i).orEmpty()
                }
            }
            return if (out.all { it.isEmpty() }) "" else out.joinToString("|")
        }
        return merge { it.first } to merge { it.second }
    }

    /** 車道核對結果在格子中的一列：座標、行車方向、車道數（0 為互相矛盾）、路名 */
    /** 路口座標與駛入方向（1 到 360，0 為不分方向） */
    private fun toward(line: String) = line.split('\t').let { doubleArrayOf(it[2].toDouble(), it[3].toDouble(), it[4].toDouble()) }

    /** 判讀的車道：路名、座標、行車方向、拍攝年、各車道（n 禁行機車、b 公車、m 機車道、l 慢車道）、相鄰車道間的線（s 實線、d 虛線）；末欄 e 表示右側白實線外還有路面 */
    private fun viewed(line: String) = line.split('\t').let { f ->
        ViewedLanes(f[1].substring(VIEWED.length + 1), f[2].toDouble(), f[3].toDouble(), f[4].toFloat(), f[5].toInt(),
            f[6].map { Lane("", it == 'n', it == 'm', it == 'b', it == 'l') }, f[7].map { if (it == 's') LineMark.LINE else if (it == 'd') LineMark.DASHED else LineMark.UNKNOWN }, f.getOrNull(8) == "e")
    }

    private fun laneCheck(line: String) = line.split('\t').let { LaneCheck(it[1].toDouble(), it[2].toDouble(), it[3].toFloat(), it[4].toInt(), it[5]) }

    private fun curb(tags: Map<String, String>, side: String): Curb {
        val values = listOf("parking:$side:restriction", "parking:both:restriction", "parking:lane:$side", "parking:lane:both").mapNotNull(tags::get)
        return if ("no_stopping" in values) Curb.RED else if ("no_parking" in values) Curb.YELLOW else Curb.UNKNOWN
    }

    /** 明確標為斑馬紋的行人穿越道；只寫「有標線」「有號誌」的不算。 */
    fun isZebra(tags: Map<String, String>): Boolean {
        if (tags["highway"] != "crossing") return false
        val markings = tags["crossing:markings"].orEmpty()
        if (markings == "no" || tags["crossing"] in setOf("unmarked", "no")) return false
        return "zebra" in markings || "ladder" in markings || tags["crossing"] == "zebra" || tags["crossing_ref"] == "zebra"
    }

    /** 行人穿越道在格子中的一列 */
    fun zebra(lat: Double, lon: Double) = "Z\t$lat\t$lon"

    private fun motoRule(kind: String, tags: Map<String, String>): String {
        val plain = tags["motorcycle"].orEmpty()
        val conditional = tags["motorcycle:conditional"].orEmpty()
        return when {
            // 250cc 以下禁行：公告條件寫明排氣量，或道路標為快速公路而沒有另外寫機車
            DISPLACEMENT.containsMatchIn(conditional) -> "s"
            plain == "no" -> "x"
            plain == "yes" || plain == "designated" || plain == "permissive" -> "y"
            kind == "M" -> "x"
            tags["motorroad"] == "yes" -> "s"
            else -> ""
        }
    }

    /** 以前後差值（0.00001 度）記錄的座標串 */
    private fun points(text: String): Pair<DoubleArray, DoubleArray> {
        val n = text.split(' ')
        val lats = DoubleArray(n.size / 2)
        val lons = DoubleArray(n.size / 2)
        var x = 0L
        var y = 0L
        for (i in lats.indices) {
            y += n[i * 2].toLong()
            x += n[i * 2 + 1].toLong()
            lats[i] = y / 1e5
            lons[i] = x / 1e5
        }
        return lats to lons
    }

    fun decode(line: String): Road {
        val f = line.split('\t')
        val (lats, lons) = points(f[16])
        return Road(f[0], f[1], f[2], f[3].toInt(), f[4].toInt(), f[5].toInt(), f[6].toInt(), f[7] to f[8], f[9] to f[10], LineMark.entries[f[11].toInt()], f[12] to f[13],
            Curb.entries[f[14].toInt()] to Curb.entries[f[15].toInt()], lats, lons,
            f.getOrNull(17)?.split('/')?.map { it.toInt() }?.let { it.first() to it.last() } ?: (0 to 0), f.getOrNull(18).orEmpty().let { (it == "r" || it == "b") to (it == "l" || it == "b") })
    }

    /** 線形經過的格子，含邊緣，靠近格線時只查一格也不會漏。 */
    fun tiles(lats: DoubleArray, lons: DoubleArray): Set<Int> {
        val keys = HashSet<Int>()
        for (i in 0 until lats.size - 1) {
            val south = floor((minOf(lats[i], lats[i + 1]) - MARGIN) * 100).toInt()
            val north = floor((maxOf(lats[i], lats[i + 1]) + MARGIN) * 100).toInt()
            val west = floor((minOf(lons[i], lons[i + 1]) - MARGIN) * 100).toInt()
            val east = floor((maxOf(lons[i], lons[i + 1]) + MARGIN) * 100).toInt()
            for (a in south..north) for (o in west..east) keys += a * 100_000 + o
        }
        return keys
    }

    class Reader(path: String) {
        private val input = PackFile(path)
        val date: Long
        val count: Int
        private val keys: IntArray
        private val offsets: IntArray
        private val sizes: IntArray
        private val cache = Recent<Tile>(16)

        init {
            val head = input.read(0, 32)
            check(head.intAt(0) == MAGIC && head.intAt(4) == VERSION) { "format" }
            date = head.longAt(8)
            count = head.intAt(16)
            val n = head.intAt(20)
            val raw = input.read(head.longAt(24), n * 12)
            keys = IntArray(n)
            offsets = IntArray(n)
            sizes = IntArray(n)
            for (i in 0 until n) {
                keys[i] = raw.intAt(i * 12)
                offsets[i] = raw.intAt(i * 12 + 4)
                sizes[i] = raw.intAt(i * 12 + 8)
            }
        }

        fun near(lat: Double, lon: Double): List<Road> = tile(lat, lon).roads

        fun tile(lat: Double, lon: Double): Tile {
            val key = key(lat, lon)
            return cache.getOrPut(key) {
                val i = search(keys, key)
                if (i < 0) return@getOrPut Tile.EMPTY
                inflate(input.read(offsets[i].toLong(), sizes[i])).decodeToString().lineSequence().let { lines ->
                    val roads = ArrayList<Road>()
                    val zebras = ArrayList<DoubleArray>()
                    val curbs = ArrayList<CurbLine>()
                    val checks = ArrayList<LaneCheck>()
                    val limits = ArrayList<RoadLimit>()
                    val boxes = ArrayList<DoubleArray>()
                    val direct = ArrayList<DoubleArray>()
                    val twoStage = ArrayList<DoubleArray>()
                    val bans = ArrayList<MotoBan>()
                    var wide = false
                    val views = ArrayList<ViewedLanes>()
                    for (line in lines) when {
                        line.startsWith("Z\t") -> zebras += line.split('\t').let { doubleArrayOf(it[1].toDouble(), it[2].toDouble()) }
                        line.startsWith("C\t") -> curbs += line.split('\t').let { f -> points(f[2]).let { CurbLine(if (f[1] == "1") Curb.RED else Curb.UNKNOWN, it.first, it.second) } }
                        line.startsWith("V\t") -> checks += laneCheck(line)
                        // 寫成沒有速限的路段，舊版 App 讀到會略過
                        line.startsWith("S\t$BOX\t") -> boxes += line.split('\t').let { doubleArrayOf(it[2].toDouble(), it[3].toDouble()) }
                        line.startsWith("S\t$DIRECT\t") -> direct += toward(line)
                        line.startsWith("S\t$TWO_STAGE\t") -> twoStage += toward(line)
                        line.startsWith("S\t$NO_MOTO ") -> bans += line.split('\t').let { MotoBan(it[1].substring(NO_MOTO.length + 1), it[2].toDouble(), it[3].toDouble(), it[4].toFloat(), it[5].toInt()) }
                        line.startsWith("S\t$WIDE\t") -> wide = true
                        line.startsWith("S\t$VIEWED ") -> views += viewed(line)
                        line.startsWith("S\t") -> limits += line.split('\t').let { RoadLimit(it[1], it[2].toDouble(), it[3].toDouble(), it[4].toInt()) }
                        else -> roads += decode(line)
                    }
                    Tile(roads, zebras, curbs, checks, limits, boxes, direct, wide, twoStage, bans, views)
                }
            }
        }

        fun close() = input.close()
    }
}

/** 路邊的一段禁停線；臺北市圖資的代碼 01 為紅線，其他代碼沒有說明，記為 UNKNOWN 不畫 */
class CurbLine(val kind: Curb, val lats: DoubleArray, val lons: DoubleArray)

/** 政府車輛偵測器與道路圖資核對的結果；[lanes] 為 0 表示兩邊對不上 */
class LaneCheck(val lat: Double, val lon: Double, val heading: Float, val lanes: Int, val name: String)

/** 由航照判讀的單向車道，不是官方公布的；[year] 為拍攝年（西元） */
class ViewedLanes(val name: String, val lat: Double, val lon: Double, val heading: Float, val year: Int, val lanes: List<Lane>, val dividers: List<LineMark>, /** 右側白實線外還有路面 */ val apron: Boolean = false)

/** 推算的路段速限，取自警方事故紀錄登記的速限與同一條路鄰近路段；[car] 為汽車，[slow] 為慢車道，0 表示不知道 */
class RoadLimit(val name: String, val lat: Double, val lon: Double, val limit: Int)

/** 公告整條禁行機車的路段。[hours] 為 0 表示全天，623 表示 6 時到 23 時 */
class MotoBan(val name: String, val lat: Double, val lon: Double, val heading: Float, private val hours: Int) {
    fun on(hour: Int) = hours == 0 || hour >= hours / 100 && hour < hours % 100
    val text get() = if (hours == 0) "" else "${hours / 100}–${hours % 100} 時"
}

/** 圖資的一格。[zebras] 為行人穿越道與道路中心線的交點。 */
class Tile(val roads: List<Road>, val zebras: List<DoubleArray> = emptyList(), val curbs: List<CurbLine> = emptyList(), val checks: List<LaneCheck> = emptyList(),
           val limits: List<RoadLimit> = emptyList(), /** 登記過機車待轉區的路口 */ val boxes: List<DoubleArray> = emptyList(),
           /** 公告開放機車直接左轉的路口 */ val direct: List<DoubleArray> = emptyList(), /** 當地規定單向三車道以上要兩段式左轉 */ val wideRule: Boolean = false,
           /** 公告指定要兩段式左轉的路口 */ val twoStage: List<DoubleArray> = emptyList(), val bans: List<MotoBan> = emptyList(), val views: List<ViewedLanes> = emptyList()) {
    operator fun plus(other: Tile) = if (other === EMPTY) this else Tile(roads, zebras + other.zebras, curbs + other.curbs, checks + other.checks, limits + other.limits, boxes + other.boxes,
        direct + other.direct, wideRule || other.wideRule, twoStage + other.twoStage, bans + other.bans, views + other.views)

    companion object {
        val EMPTY = Tile(emptyList())
    }
}

/** 目前這條路在畫面上要顯示的內容 */
data class RoadState(
    val name: String, val ref: String, val level: String, /** 本車方向的車道，由左到右；沒有資料時為空 */ val lanes: List<Lane>,
    /** 左側是對向車道 */ val twoWay: Boolean,
    val rule: MotoRule, val bikeBanned: Boolean, /** 到這段路盡頭的公尺數 */ val toEnd: Int, /** 車道資訊的說明 */ val note: String,
    val center: LineMark = LineMark.UNKNOWN, val dividers: List<LineMark> = emptyList(), val curb: Curb = Curb.UNKNOWN, /** 前方行人穿越道的公尺數，沒有時為 -1 */ val zebra: Int = -1,
    /** 分不出在哪一條路上 */ val unsure: Boolean = false,
    /** 圖資寫的路段速限，沒有時為 0 */ val limit: Int = 0, /** 市府速限表列出的速限，沒有時為 0 */ val listed: Int = 0,
    /** 國道、省道等路線編號標誌 */ val signs: List<RouteSign> = RouteSign.of(ref),
    /** 禁行機車的時段，全天時為空 */ val banHours: String = "",
    /** 車道由航照判讀時為拍攝年，其他為 0 */ val viewed: Int = 0,
    /** 右側有人行道 */ val walk: Boolean = false, /** 右側白實線外還有路面 */ val apron: Boolean = false
) {
    /** 路名與編號 */
    val title = listOf(name, ref).filter { it.isNotEmpty() }.joinToString("  ")
    /** 旁邊畫了標誌時，牌子上不重複寫編號 */
    val label = if (signs.isNotEmpty() && name.isNotEmpty()) name else title
    val ruleText = when {
        rule == MotoRule.BANNED && bikeBanned -> "${banHours}禁行機慢車"
        rule == MotoRule.BANNED -> "${banHours}禁行機車"
        rule == MotoRule.SMALL_BANNED -> "250cc 以下禁行"
        rule == MotoRule.ALLOWED -> "機車可行駛"
        level == "高架" -> "機車規定未註明"
        else -> ""
    }
}

/** 以實測位置與行進方向判斷正在哪條路。無法分辨（例如高架與平面重疊）時不下結論。 */
class RoadMatcher(/** 現在幾點，禁行時段用 */ private val hour: () -> Int = { hourNow() }) {
    companion object {
        const val NO_LANES = "無車道級資訊"

        /** 慢車道、機車道另外講，不併進車道數 */
        fun count(lanes: List<Lane>): String {
            val side = lanes.filter { it.narrow }
            if (side.isEmpty() || side.size == lanes.size) return "${lanes.size} 車道"
            return "${lanes.size - side.size} 車道＋${if (side.any { it.slow }) SpeedCameras.SLOW_LANE else "機車道"}"
        }
        /** 由航照判讀的車道要加註 */
        const val VIEWED = "參考級別車道級"
        private const val METERS_PER_DEGREE = 111_320.0
        const val MIN_KMH = 8
        private const val BESIDE_ACCURACY = 25f
        private const val BESIDE_METERS = 20.0
        private const val BESIDE_CLEAR = 8.0
        private const val MAX_ANGLE = 35f
        private const val AMBIGUOUS = 7.0
        private const val LOOK_AHEAD = 60
        private const val ZEBRA_METERS = 60.0
        /** 穿越道偏離道路中心線超過這個距離時，不是這條路上的 */
        private const val ZEBRA_OFF = 2.0
        private const val CURB_METERS = 16.0
        private const val CHECK_METERS = 60.0
        /** 判讀結果每隔一段放一點，只適用這麼近的範圍 */
        private const val VIEW_METERS = 70.0
        private const val LIMIT_METERS = 180.0

        /** 這個位置附近、同一條路最近的一筆速限表紀錄 */
        private fun limitNear(tile: (Double, Double) -> Tile, name: String, lat: Double, lon: Double) = tile(lat, lon).limits.filter { it.name == name }
            .map { it to SpeedCameras.meters(lat, lon, it.lat, it.lon) }.filter { it.second < LIMIT_METERS }.minByOrNull { it.second }?.first
        /** 核對點取自同一條道路的線形，偏離超過這個距離就是別條路 */
        private const val CHECK_OFF = 6.0
    }

    /** 目前在哪條路的第幾小段，供 [RouteFinder] 起步 */
    class Position(val road: Road, val segment: Int, val reverse: Boolean)

    /** 無法確定在哪條路時為 null */
    var position: Position? = null
        private set

    private class Hit(val road: Road, val meters: Double, val angle: Float, val reverse: Boolean, val toEnd: Double, val segment: Int) {
        var score = meters + angle * .3
    }

    private var current: Road? = null
    private var reverse = false
    private var state: RoadState? = null

    fun reset() {
        current = null
        position = null
        state = null
    }

    /** [tile] 回傳某座標所在的圖資。 */
    fun update(tile: (Double, Double) -> Tile, lat: Double, lon: Double, bearing: Float?, kmh: Int?, accuracy: Float): RoadState? {
        // 停車或龜速時方向不可靠，沿用上一次的結果
        if (bearing == null || kmh == null || kmh < MIN_KMH) return state?.takeIf { it.title.isNotEmpty() } ?: beside(tile(lat, lon).roads, lat, lon, accuracy)
        val reach = 10.0 + accuracy.coerceIn(3f, 20f)
        val near = { a: Double, o: Double -> tile(a, o).roads }
        val hits = near(lat, lon).mapNotNull { hit(it, lat, lon, bearing, reach) }
        val last = current
        for (h in hits) {
            if (last != null && (h.road === last || same(h.road, last))) h.score -= 10
            else if (last != null && joins(last, reverse, h.road, h.reverse)) h.score -= 8
        }
        val best = hits.minByOrNull { it.score }
        if (best == null) {
            position = null
            state = null
            return null
        }
        val rivals = hits.filter { it !== best && it.score - best.score < AMBIGUOUS && !follows(it, best) && !follows(best, it) }
        val levelUnclear = rivals.any { it.road.level != best.road.level && (it.road.level == "高架" || best.road.level == "高架") }
        if (levelUnclear || rivals.any { label(it.road) != label(best.road) }) {
            position = null
            // 只差在旁邊有無名的小路，或高架與平面同名時，路名仍然確定
            state = nameOnly((rivals + best).map { it.road }.filter { label(it).isNotEmpty() }.distinctBy { label(it) }.singleOrNull(), if (levelUnclear) "高架與平面重疊，無法判斷" else NO_LANES)
            return state
        }
        current = best.road
        reverse = best.reverse
        position = Position(best.road, best.segment, best.reverse)
        // 同一條路有快慢車道分隔時，分不出在哪一側就不顯示車道
        state = describe(best, tile, lat, lon, sideUnclear = rivals.isNotEmpty())
        return state
    }

    /** 只確定路名，不知道車道與規定 */
    private fun nameOnly(road: Road?, note: String) = RoadState(road?.name.orEmpty(), road?.ref.orEmpty(), "", emptyList(), false, MotoRule.UNKNOWN, false, 0, note, unsure = true, signs = if (road == null) emptyList() else RouteSign.of(road.ref, road.type))

    /** 剛開始或停著，還沒有行進方向時只看位置：最近的路明顯比其他路近才給路名 */
    private fun beside(roads: List<Road>, lat: Double, lon: Double, accuracy: Float): RoadState? {
        if (accuracy > BESIDE_ACCURACY) return null
        val kx = METERS_PER_DEGREE * cos(toRadians(lat))
        val gaps = roads.map { r ->
            r to (0 until r.lats.size - 1).minOf { i ->
                val ax = (r.lons[i] - lon) * kx
                val ay = (r.lats[i] - lat) * METERS_PER_DEGREE
                val dx = (r.lons[i + 1] - r.lons[i]) * kx
                val dy = (r.lats[i + 1] - r.lats[i]) * METERS_PER_DEGREE
                val t = if (dx == 0.0 && dy == 0.0) 0.0 else (-(ax * dx + ay * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
                hypot(ax + t * dx, ay + t * dy)
            }
        }.sortedBy { it.second }
        val (road, meters) = gaps.firstOrNull() ?: return null
        if (label(road).isEmpty() || meters > BESIDE_METERS || gaps.any { (r, m) -> label(r) != label(road) && m - meters < BESIDE_CLEAR }) return null
        return nameOnly(road, NO_LANES)
    }

    private fun describe(hit: Hit, tile: (Double, Double) -> Tile, lat: Double, lon: Double, sideUnclear: Boolean): RoadState {
        val near = { a: Double, o: Double -> tile(a, o).roads }
        val road = hit.road
        var lanes = if (sideUnclear) emptyList() else road.checkedLanes(hit.reverse, official(road, hit.reverse, tile, lat, lon))
        val end = if (hit.reverse) 0 else road.lats.size - 1
        var toEnd = hit.toEnd.toInt()
        var piece = road
        // 指向線多半畫在路口前另一小段，快到時提前看下一段
        if (!sideUnclear && toEnd <= LOOK_AHEAD && lanes.none { it.turn.isNotEmpty() }) {
            val next = near(road.lats[end], road.lons[end]).singleOrNull { it !== road && it.oneway && road.oneway && label(it) == label(road) && joins(road, hit.reverse, it, false) }
            val ahead = next?.checkedLanes(false, official(next, false, tile, next.lats[0], next.lons[0])).orEmpty()
            if (next != null && ahead.any { it.turn.isNotEmpty() }) {
                lanes = ahead
                piece = next
                toEnd += length(next).toInt()
            }
        }
        // 公布的資料優先；都沒有時才用航照判讀的
        val seen = if (lanes.isEmpty() && !sideUnclear && !road.noMarkings) tile(lat, lon).views.filter { it.name == label(road) }
            .map { it to SpeedCameras.meters(lat, lon, it.lat, it.lon) }.filter { it.second < VIEW_METERS }.sortedBy { it.second }
            .firstOrNull { (v, _) -> liesOn(road, hit.reverse, v.lat, v.lon, v.heading) }?.first else null
        if (seen != null) lanes = seen.lanes
        val note = when {
            road.noMarkings -> "未劃車道線"
            lanes.isNotEmpty() -> count(lanes)
            else -> NO_LANES
        }
        // 圖資已寫明規定的以圖資為準
        val ban = if (road.rule != MotoRule.UNKNOWN || road.level.isNotEmpty()) null else tile(lat, lon).bans.firstOrNull { b ->
            b.name == label(road) && b.on(hour()) && SpeedCameras.meters(lat, lon, b.lat, b.lon) < CHECK_METERS && liesOn(road, hit.reverse, b.lat, b.lon, b.heading)
        }
        // 速限表只有平面道路與橋，高架和隧道不能套用下方道路的
        val listed = if (road.level.isEmpty() || road.level == "橋") limitNear(tile, label(road), lat, lon) else null
        return RoadState(road.name, road.ref, road.level, if (road.noMarkings) emptyList() else lanes,
            !road.oneway, if (ban != null) MotoRule.BANNED else road.rule, road.bikeBanned, toEnd, note, road.center, seen?.dividers ?: piece.dividers(hit.reverse && piece === road, lanes.size),
            if (sideUnclear) Curb.UNKNOWN else road.curb(hit.reverse).takeIf { it != Curb.UNKNOWN } ?: curbBeside(hit, tile), zebraAhead(hit, tile), limit = road.limit(hit.reverse), listed = listed?.limit ?: 0, signs = RouteSign.of(road.ref, road.type), banHours = ban?.text.orEmpty(), viewed = seen?.year ?: 0, walk = !sideUnclear && road.walk(hit.reverse), apron = seen?.apron == true)
    }

    /** 目前位置附近、同一條路同一方向的核對結果；沒有時為 null */
    private fun official(road: Road, reverse: Boolean, tile: (Double, Double) -> Tile, lat: Double, lon: Double): Int? =
        tile(lat, lon).checks.filter { it.name == label(road) }
            .map { it to SpeedCameras.meters(lat, lon, it.lat, it.lon) }.filter { it.second < CHECK_METERS }.sortedBy { it.second }
            .firstOrNull { (c, _) -> liesOn(road, reverse, c.lat, c.lon, c.heading) }?.first?.lanes

    /** 核對點在這條路上，而且是同一個行進方向 */
    private fun liesOn(road: Road, reverse: Boolean, lat: Double, lon: Double, heading: Float) = (0 until road.lats.size - 1).any { k ->
        val i = if (reverse) k + 1 else k
        val j = if (reverse) k else k + 1
        val (at, off) = along(road, i, j, lat, lon) ?: return@any false
        abs(off) < CHECK_OFF && at in -1.0..distance(road, k) + 1 &&
            SpeedCameras.angleBetween(SpeedCameras.azimuth(road.lats[i], road.lons[i], road.lats[j], road.lons[j]), heading) < 45
    }

    /** 沿目前這條路往前找行人穿越道，走到底時接同名的下一段。 */
    private fun zebraAhead(hit: Hit, tile: (Double, Double) -> Tile): Int {
        var road = hit.road
        var reverse = hit.reverse
        // 從目前所在的小段開始；walked 為該小段起點到目前位置的距離，在身後時為負
        var i = if (reverse) hit.segment + 1 else hit.segment
        var walked = hit.toEnd - rest(road, i, reverse)
        repeat(6) {
            while (true) {
                val j = if (reverse) i - 1 else i + 1
                if (j !in road.lats.indices) break
                if (walked > ZEBRA_METERS) return -1
                val length = SpeedCameras.meters(road.lats[i], road.lons[i], road.lats[j], road.lons[j])
                val from = walked
                (tile(road.lats[i], road.lons[i]).zebras + tile(road.lats[j], road.lons[j]).zebras)
                    .mapNotNull { along(road, i, j, it[0], it[1])?.takeIf { p -> abs(p.second) < ZEBRA_OFF && p.first in -1.0..length + 1 }?.let { p -> from + p.first } }
                    .filter { it in 0.0..ZEBRA_METERS }.minOrNull()?.let { return it.toInt() }
                walked += length
                i = j
            }
            val end = if (reverse) 0 else road.lats.size - 1
            val from = road
            val back = reverse
            val next = tile(road.lats[end], road.lons[end]).roads.filter { it !== from && label(it) == label(from) }
                .flatMap { r -> listOfNotNull(r to false, (r to true).takeIf { !r.oneway }) }.singleOrNull { joins(from, back, it.first, it.second) } ?: return -1
            road = next.first
            reverse = next.second
            i = if (reverse) road.lats.size - 1 else 0
        }
        return -1
    }

    /** 某點相對於 [i] 到 [j] 這一小段的位置：沿路的公尺數、偏離的公尺數（右側為正） */
    private fun along(r: Road, i: Int, j: Int, lat: Double, lon: Double): Pair<Double, Double>? {
        val kx = METERS_PER_DEGREE * cos(toRadians(lat))
        val dx = (r.lons[j] - r.lons[i]) * kx
        val dy = (r.lats[j] - r.lats[i]) * METERS_PER_DEGREE
        val length = hypot(dx, dy)
        if (length < .01) return null
        val px = (lon - r.lons[i]) * kx
        val py = (lat - r.lats[i]) * METERS_PER_DEGREE
        return (px * dx + py * dy) / length to (px * dy - py * dx) / length
    }

    /** 右側最近的一條與道路平行的禁停線 */
    private fun curbBeside(hit: Hit, tile: (Double, Double) -> Tile): Curb {
        val r = hit.road
        val i = if (hit.reverse) hit.segment + 1 else hit.segment
        val j = if (hit.reverse) hit.segment else hit.segment + 1
        val here = rest(r, i, hit.reverse) - hit.toEnd
        val length = SpeedCameras.meters(r.lats[i], r.lons[i], r.lats[j], r.lons[j])
        val part = (here / length).coerceIn(0.0, 1.0)
        val lines = tile(r.lats[i] + (r.lats[j] - r.lats[i]) * part, r.lons[i] + (r.lons[j] - r.lons[i]) * part).curbs
        var best = CURB_METERS
        var found = Curb.UNKNOWN
        for (c in lines) for (k in 0 until c.lats.size - 1) {
            val a = along(r, i, j, c.lats[k], c.lons[k]) ?: return Curb.UNKNOWN
            val b = along(r, i, j, c.lats[k + 1], c.lons[k + 1]) ?: return Curb.UNKNOWN
            if (here !in minOf(a.first, b.first)..maxOf(a.first, b.first) || abs(a.second - b.second) > .5 * abs(a.first - b.first)) continue
            val off = a.second + (b.second - a.second) * (here - a.first) / (b.first - a.first)
            if (off > 1 && off < best) {
                best = off
                found = c.kind
            }
        }
        return found
    }

    private fun rest(road: Road, from: Int, reverse: Boolean) =
        if (reverse) (0 until from).sumOf { distance(road, it) } else (from until road.lats.size - 1).sumOf { distance(road, it) }

    private fun hit(road: Road, lat: Double, lon: Double, bearing: Float, reach: Double): Hit? {
        val kx = METERS_PER_DEGREE * cos(toRadians(lat))
        var best = reach
        var at = -1
        var part = 0.0
        var angle = 0f
        var reversed = false
        for (i in 0 until road.lats.size - 1) {
            val ax = (road.lons[i] - lon) * kx
            val ay = (road.lats[i] - lat) * METERS_PER_DEGREE
            val bx = (road.lons[i + 1] - lon) * kx
            val by = (road.lats[i + 1] - lat) * METERS_PER_DEGREE
            if (minOf(ax, bx) > best || maxOf(ax, bx) < -best || minOf(ay, by) > best || maxOf(ay, by) < -best) continue
            val dx = bx - ax
            val dy = by - ay
            val length2 = dx * dx + dy * dy
            if (length2 == 0.0) continue
            val t = (-(ax * dx + ay * dy) / length2).coerceIn(0.0, 1.0)
            val meters = hypot(ax + t * dx, ay + t * dy)
            if (meters >= best) continue
            val along = SpeedCameras.angleBetween(((toDegrees(atan2(dx, dy)) + 360) % 360).toFloat(), bearing)
            val back = along > 90
            if (back && road.oneway) continue
            val off = if (back) 180 - along else along
            if (off > MAX_ANGLE) continue
            best = meters
            at = i
            part = t
            angle = off
            reversed = back
        }
        if (at < 0) return null
        var left = distance(road, at) * if (reversed) part else 1 - part
        if (reversed) for (i in 0 until at) left += distance(road, i) else for (i in at + 1 until road.lats.size - 1) left += distance(road, i)
        return Hit(road, best, angle, reversed, left, at)
    }

    private fun distance(r: Road, i: Int) = SpeedCameras.meters(r.lats[i], r.lons[i], r.lats[i + 1], r.lons[i + 1])
    private fun length(r: Road) = (0 until r.lats.size - 1).sumOf { distance(r, it) }
    private fun label(r: Road) = r.name.ifEmpty { r.ref }

    /** 換格子後是另一個物件，但仍是同一段路 */
    private fun same(a: Road, b: Road) = a.lats.contentEquals(b.lats) && a.lons.contentEquals(b.lons) && a.layer == b.layer

    /** [from] 行進方向的終點就是 [to] 的起點 */
    private fun joins(from: Road, fromReverse: Boolean, to: Road, toReverse: Boolean): Boolean {
        val a = if (fromReverse) 0 else from.lats.size - 1
        val b = if (toReverse) to.lats.size - 1 else 0
        return close(from, a, to, b)
    }

    /** 前後相接的兩段，不算互相競爭 */
    private fun follows(a: Hit, b: Hit) = joins(a.road, a.reverse, b.road, b.reverse)

    private fun close(a: Road, i: Int, b: Road, j: Int) = abs(a.lats[i] - b.lats[j]) < 2.5e-5 && abs(a.lons[i] - b.lons[j]) < 2.5e-5
}

/**
 * 畫面用的道路狀態。定位每秒都有誤差，單次的判斷不直接換畫面：
 * 換路名要連續確認，短暫對不上路時沿用原本的，依車速往前推移。
 */
class SteadyRoad {
    private companion object {
        const val ROAD_CONFIRM = 3
        const val LOOK_CONFIRM = 2
        const val HOLD = 10
        const val UNSURE_CONFIRM = 5
        /** 轉了彎，或原本的路已經走到底：換路是必然的，少等一次 */
        const val LEFT_CONFIRM = 2
        const val TURN_ANGLE = 50f
        const val END_METERS = 20
    }

    var shown: RoadState? = null
        private set
    private var next: RoadState? = null
    private var times = 0
    private var missed = 0
    private var zebraBefore = false
    /** 確認在 [shown] 這條路上時的行進方向 */
    private var facing: Float? = null

    fun reset() {
        facing = null
        shown = null
        next = null
        times = 0
        missed = 0
        zebraBefore = false
    }

    /** [walked] 為與上次定位之間的公尺數；停車時 [moving] 為 false，已確定的路不變。 */
    fun update(raw: RoadState?, moving: Boolean, walked: Double, bearing: Float? = null): RoadState? {
        val now = shown
        if (!moving) {
            // 還沒確定過在哪條路時，先顯示依位置判斷的路名
            if ((now == null || now.unsure) && raw?.unsure == true && raw.title.isNotEmpty()) shown = raw
            return shown
        }
        if (raw == null || raw.unsure) {
            next = null
            missed++
            shown = when {
                now == null || now.unsure -> if (missed >= UNSURE_CONFIRM) raw else now
                missed > HOLD -> raw
                else -> now.moved(walked)
            }
            return shown
        }
        missed = 0
        val zebra = if (zebraBefore) raw.zebra else -1
        zebraBefore = raw.zebra >= 0
        val same = now != null && !now.unsure && now.title == raw.title && now.level == raw.level
        val fresh = raw.copy(zebra = zebra)
        val turned = facing?.let { f -> bearing != null && SpeedCameras.angleBetween(f, bearing) > TURN_ANGLE } == true
        if (same) facing = bearing
        val left = now != null && !now.unsure && (turned || now.toEnd <= END_METERS)
        if (same && look(raw) == look(now!!)) {
            next = null
            shown = fresh
            return shown
        }
        times = if (next?.let { it.title == raw.title && look(it) == look(raw) } == true) times + 1 else 1
        next = raw
        if (times >= if (same || now == null || now.unsure && now.title == raw.title) LOOK_CONFIRM else if (left) LEFT_CONFIRM else ROAD_CONFIRM) {
            next = null
            facing = bearing
            shown = fresh
        } else {
            // 還沒確認前，同一條路只更新距離
            shown = if (same) now!!.copy(toEnd = raw.toEnd, zebra = zebra) else now?.moved(walked)
        }
        return shown
    }

    private fun RoadState.moved(meters: Double) = copy(toEnd = (toEnd - meters).toInt().coerceAtLeast(0), zebra = if (zebra > meters) (zebra - meters).toInt() else -1)

    /** 畫面上看得出差別的部分 */
    private fun look(s: RoadState) = listOf(s.level, s.note, s.viewed, s.ruleText, s.lanes.map { listOf(it.turn, it.motoBanned, it.motoOnly, it.slow) }, s.center, s.dividers, s.curb, s.walk, s.apron)
}
