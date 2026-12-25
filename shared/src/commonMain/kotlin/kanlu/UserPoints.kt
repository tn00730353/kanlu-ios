package kanlu

/** 使用者自己標記的測速點，以及不想再被提醒的測速點。只存在手機內，更新圖資時不會被清除 */
class UserPoints {
    companion object {
        const val NAME = "我的標記"

        private fun key(c: SpeedCamera) = "${round(c.lat * 100_000)},${round(c.lon * 100_000)}"

        fun encode(points: List<SpeedCamera>) =
            points.joinToString("\n") { listOf(it.lat, it.lon, it.limit, it.heading ?: "", it.kind.name, it.address).joinToString("\t") }

        fun decode(text: String): List<SpeedCamera> = text.lines().mapNotNull { line ->
            val f = line.split('\t')
            if (f.size < 6) return@mapNotNull null
            runCatching { SpeedCamera(f[0].toDouble(), f[1].toDouble(), f[2].toInt(), f[5], f[3].toIntOrNull(), CamKind.valueOf(f[4])) }.getOrNull()
        }
    }

    var marked: List<SpeedCamera> = decode(Store.text("marked", ""))
        private set

    private val muted = Store.text("muted", "").split(' ').filterTo(HashSet()) { it.isNotEmpty() }
    val mutedCount get() = muted.size

    fun isMuted(camera: SpeedCamera) = muted.isNotEmpty() && key(camera) in muted

    fun mute(cameras: List<SpeedCamera>) {
        cameras.forEach { muted += key(it) }
        Store.set("muted", muted.joinToString(" "))
    }

    fun clearMuted() {
        muted.clear()
        Store.set("muted", "")
    }

    fun add(camera: SpeedCamera) = save(marked + camera)

    fun remove(camera: SpeedCamera) = save(marked.filter { it !== camera })

    private fun save(points: List<SpeedCamera>) {
        marked = points
        Store.set("marked", encode(points))
    }
}
