package kanlu

/**
 * 測速點、速限與道路圖資。內建一份，之後從網路換新：測速點每天、道路每週。
 * 只下載全台同一份檔案，不送出目前位置或任何個人資料。
 */
class MapData(private val changed: () -> Unit = {}) {
    companion object {
        private const val DAILY = "https://raw.githubusercontent.com/beachdayme49/speedradar-data/main/v1"
        private const val ADDONS = "https://raw.githubusercontent.com/tn00730353/kanlu-data/main/v1"
        private const val ROADS = "https://raw.githubusercontent.com/tn00730353/kanlu-data/roads"
        private const val SMALL = 8_000_000L
        private const val LARGE = 80_000_000L
        private const val AGAIN_MS = 12 * 3_600_000L
        private const val RETRY_MS = 30 * 60_000L
        private val PACKS = listOf("extra.bin", "mobile.bin", "marks.bin", "limits.bin")

        fun sizeText(bytes: Long) = if (bytes < 1_000_000) "${(bytes + 999) / 1000} KB" else oneDecimal(bytes / 1e6) + " MB"
        internal fun number(json: String, key: String) = Regex("\"$key\"\\s*:\\s*(\\d+)").find(json)?.groupValues?.get(1)?.toLong() ?: error(key)
        internal fun string(json: String, key: String) = Regex("\"${Regex.escape(key)}\"\\s*:\\s*\"([^\"]*)\"").find(json)?.groupValues?.get(1) ?: error(key)
    }

    var cameras: List<SpeedCamera> = emptyList()
        private set
    var roads: List<MobileRoad> = emptyList()
        private set
    /** 已公布、還沒啟用的點 */
    var upcoming: List<SpeedCamera> = emptyList()
        private set
    var updating = false
        private set
    /** 0 到 100 */
    var progress = 0
        private set
    /** 正在做什麼 */
    var step = ""
        private set
    /** 最近一次更新的結果 */
    var result = ""
        private set
    /** 每日測速點、公告與速限、道路圖資各自的產生時間 */
    var camerasDate = 0L
        private set
    var addonsDate = 0L
        private set
    val roadsDate get() = roadPack?.date ?: 0L
    val roadCount get() = roadPack?.count ?: 0
    var roadsSize = 0L
        private set
    /** 測速照相、區間、移動式、科技執法各有幾處 */
    var counts = listOf(0, 0, 0, 0)
        private set

    private var official: List<SpeedCamera> = emptyList()
    private var extra: List<SpeedCamera> = emptyList()
    private var mobile: List<SpeedCamera> = emptyList()
    private var publishedOn = ""
    private var roadPack: RoadPack.Reader? = null
    private var marks: RoadPack.Reader? = null
    private var limits: RoadPack.Reader? = null
    private var nextCheckAt = 0L
    /** 背景更新時比對用；[roadPack] 要等主執行緒才換好 */
    private var roadsAt = 0L

    /** 某座標所在的一格；只在主執行緒呼叫 */
    fun tile(lat: Double, lon: Double): Tile {
        val base = runCatching { roadPack?.tile(lat, lon) }.getOrNull() ?: return Tile.EMPTY
        return listOf(marks, limits).fold(base) { all, pack -> all + (runCatching { pack?.tile(lat, lon) }.getOrNull() ?: Tile.EMPTY) }
    }

    /** 可重複呼叫：第一次載入，之後到期才連線；[force] 為使用者按下更新 */
    fun refresh(force: Boolean = false) {
        val due = force || wallClock() >= nextCheckAt
        if (updating || !due && publishedOn == today()) return
        updating = true
        progress = 0
        step = if (cameras.isEmpty()) "載入中" else "連線中"
        if (due) nextCheckAt = wallClock() + RETRY_MS
        changed()
        background {
            runCatching { load() }.onFailure { say("圖資載入失敗") }
            if (due) update(force)
            onMain {
                updating = false
                changed()
            }
        }
    }

    private fun say(text: String) = onMain {
        result = text
        Diary.note("圖資：$text")
    }

    private fun report(name: String, from: Int, to: Int, got: Long, all: Long) = onMain {
        step = "$name・${sizeText(got)}" + if (all > 0) " / ${sizeText(all)}" else ""
        if (all > 0) progress = from + ((to - from) * got / all).toInt()
        changed()
    }

    /** 內建與下載的取較新的一份；下載的要核對雜湊值 */
    private fun load() {
        if (cameras.isEmpty()) {
            loadAddons()
            loadRoads()
            val packed = number(text(Files.bundled("cameras_meta.json")), "generatedAt")
            val saved = runCatching {
                val meta = text(Files.saved("cameras_meta.json"))
                check(sha256(Files.read(Files.saved("cameras.bin"))!!) == string(meta, "sha256"))
                number(meta, "generatedAt")
            }.getOrDefault(0L)
            val path = if (saved > packed) Files.saved("cameras.bin") else Files.bundled("cameras.bin")
            publish(SpeedCameras.parse(Files.read(path)!!), maxOf(saved, packed))
        } else if (publishedOn != today()) publish(official, camerasDate)
    }

    private fun text(path: String) = Files.read(path)!!.decodeToString()

    private fun publish(list: List<SpeedCamera>, date: Long) {
        val day = today()
        val (on, later) = extra.partition { it.startedBy(day) }
        val all = SpeedCameras.merge(list, on) + mobile
        val pending = SpeedCameras.pending(later, all)
        val number = all.groupingBy { it.kind }.eachCount()
        val groups = listOf(listOf(CamKind.FIXED, CamKind.RED_SPEED, CamKind.RED), listOf(CamKind.SECTION), listOf(CamKind.MOBILE), listOf(CamKind.TECH))
            .map { kinds -> kinds.sumOf { number[it] ?: 0 } }
        official = list
        publishedOn = day
        onMain {
            cameras = all
            counts = groups
            upcoming = pending
            camerasDate = date
            changed()
        }
    }

    private fun loadAddons() {
        val packed = number(text(Files.bundled("addons.json")), "generatedAt")
        val saved = runCatching {
            val list = text(Files.saved("addons.json"))
            check(PACKS.all { sha256(Files.read(addon(it, string(list, it)))!!) == string(list, it) })
            list
        }.getOrNull()?.takeIf { number(it, "generatedAt") > packed }
        val path = { name: String -> if (saved == null) Files.bundled(name) else addon(name, string(saved, name)) }
        val (segments, points) = SpeedCameras.parseMobile(Files.read(path("mobile.bin"))!!)
        extra = SpeedCameras.parse(Files.read(path("extra.bin"))!!)
        mobile = points
        val nextMarks = RoadPack.Reader(path("marks.bin"))
        val nextLimits = RoadPack.Reader(path("limits.bin"))
        val date = saved?.let { number(it, "generatedAt") } ?: packed
        onMain {
            roads = segments
            marks = nextMarks
            limits = nextLimits
            addonsDate = date
        }
    }

    private fun addon(name: String, sha: String) = Files.saved(sha.take(12) + "-" + name)

    private fun loadRoads() {
        val packed = RoadPack.Reader(Files.bundled("roads.bin"))
        val name = Store.text("roadsFile", "")
        val saved = if (name.isEmpty()) null else runCatching { RoadPack.Reader(Files.saved(name)) }.getOrNull()
        val newer = saved != null && saved.date > packed.date
        val best = if (newer) saved!! else packed
        val size = Files.size(if (newer) Files.saved(name) else Files.bundled("roads.bin"))
        roadsAt = best.date
        onMain {
            roadPack = best
            roadsSize = size
        }
    }

    /** 三份各自更新，其中一份連不上不影響其他的 */
    private fun update(force: Boolean) {
        var got = 0L
        var failed = 0
        for (job in listOf(::updateAddons, ::updateCameras)) runCatching { got += job() }.onFailure { failed++ }
        // 道路圖資較大，自動更新只用 Wi-Fi
        if (force || unmetered()) runCatching { got += updateRoads() }.onFailure { failed++ }
        if (failed == 0) onMain { nextCheckAt = wallClock() + AGAIN_MS }
        say(when {
            failed > 0 && got == 0L -> "更新失敗，檢查網路"
            failed > 0 -> "部分已更新，下載 ${sizeText(got)}"
            got > 0 -> "已更新，下載 ${sizeText(got)}"
            else -> "已是最新"
        })
    }

    /** @return 下載了多少 */
    private fun updateAddons(): Long {
        val list = fetch("$ADDONS/addons.json", SMALL) { _, _ -> }.decodeToString()
        val now = maxOf(number(text(Files.bundled("addons.json")), "generatedAt"), runCatching { number(text(Files.saved("addons.json")), "generatedAt") }.getOrDefault(0L))
        if (number(list, "generatedAt") <= now) return 0
        var got = 0L
        for ((i, name) in PACKS.withIndex()) {
            val sha = string(list, name)
            val target = addon(name, sha)
            if (Files.read(target)?.let(::sha256) == sha) continue
            val own = Files.read(Files.bundled(name))!!
            val data = if (sha256(own) == sha) own else fetch("$ADDONS/$name", SMALL) { a, b -> report("公告與速限", i * 8, i * 8 + 8, a, b) }.also { got += it.size }
            check(sha256(data) == sha) { "checksum" }
            // 完整性由雜湊值確認；這裡只擋幾乎清空的檔案
            check(data.size >= own.size / 5) { "too small" }
            Files.write(target, data)
        }
        val before = runCatching { text(Files.saved("addons.json")) }.getOrNull()
        Files.write(Files.saved("addons.json"), list.encodeToByteArray())
        loadAddons()
        publish(official, camerasDate)
        // 已經開著的檔案刪掉名稱後仍可讀取
        if (before != null) PACKS.forEach { if (string(before, it) != string(list, it)) Files.delete(addon(it, string(before, it))) }
        return got
    }

    private fun updateCameras(): Long {
        val meta = fetch("$DAILY/meta.json", SMALL) { _, _ -> }.decodeToString()
        val now = maxOf(number(text(Files.bundled("cameras_meta.json")), "generatedAt"), runCatching { number(text(Files.saved("cameras_meta.json")), "generatedAt") }.getOrDefault(0L))
        val date = number(meta, "generatedAt")
        if (date <= now) return 0
        val data = fetch("$DAILY/cameras.tsv.gz", SMALL) { a, b -> report("每日測速點", 32, 40, a, b) }
        check(sha256(data) == string(meta, "sha256")) { "checksum" }
        val list = SpeedCameras.parse(data)
        // 筆數異常減少時不採用，避免上游出錯造成漏報
        check(list.size >= official.size * 0.8) { "too few" }
        Files.write(Files.saved("cameras.bin"), data)
        Files.write(Files.saved("cameras_meta.json"), meta.encodeToByteArray())
        publish(list, date)
        return data.size.toLong()
    }

    private fun updateRoads(): Long {
        val info = fetch("$ROADS/roads.json", SMALL) { _, _ -> }.decodeToString()
        if (number(info, "date") <= roadsAt) return 0
        check(number(info, "version") == RoadPack.VERSION.toLong()) { "version" }
        val sha = string(info, "sha256")
        val data = fetch("$ROADS/${string(info, "file")}", LARGE) { a, b -> report("道路圖資", 40, 98, a, b) }
        check(sha256(data) == sha) { "checksum" }
        check(data.size >= Files.size(Files.bundled("roads.bin")) * 7 / 10) { "too small" }
        val name = "roads-${sha.take(12)}.bin"
        Files.write(Files.saved(name), data)
        val pack = RoadPack.Reader(Files.saved(name))
        val before = Store.text("roadsFile", "")
        Store.set("roadsFile", name)
        if (before.isNotEmpty() && before != name) Files.delete(Files.saved(before))
        roadsAt = pack.date
        onMain {
            roadPack = pack
            roadsSize = data.size.toLong()
        }
        return data.size.toLong()
    }
}
