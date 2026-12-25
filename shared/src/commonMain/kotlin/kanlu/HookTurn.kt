// 由 scripts/sync_core.py 產生，請改安卓版的原始檔
package kanlu

import kotlin.math.abs

/** 兩段式左轉。[MAYBE] 為路口登記過待轉區但不知道是哪個方向，要看標誌；[REQUIRED] 為內側車道禁行機車，當地交通局規定單向三車道以上必須兩段式，或公告指定的路口。 */
enum class HookTurn(val label: String, val clip: String) {
    NONE("", ""),
    MAYBE("留意兩段式左轉標誌", "hook_maybe"),
    REQUIRED("需兩段式左轉", "hook_turn")
}

/**
 * 機車模式下，導航的下一步是左轉時，判斷要不要兩段式。每個路口只講一次。
 * 不依賴 Android API，由 HookTurnTest 覆蓋。
 */
class HookTurnWatcher {
    companion object {
        const val NOTICE_METERS = 300.0
        /** 導航的距離有四捨五入，過了這麼多還沒換下一步就不再顯示 */
        private const val PASSED_METERS = -30.0
        /** 待轉區紀錄離轉彎處多近才算同一個路口 */
        private const val SAME_CROSSING = 45.0
        private const val AHEAD_ANGLE = 30f
        /** 公告只寫東西南北，與實際行進方向差這麼多以內都算 */
        private const val SIDE_ANGLE = 50f
        private val TURNS = setOf("LEFT", "SHARP_LEFT")

        /** 路段原本就有的車道；路口前才增設的左轉、右轉專用道不算 */
        private fun through(lane: Lane) = !lane.motoOnly && !lane.busOnly && (lane.turn.isEmpty() || "through" in lane.turn)

        /** 路口的登記資料 */
        class Crossing(val box: Boolean = false, val direct: Boolean = false, val wideRule: Boolean = false, /** 公告指定兩段式 */ val twoStage: Boolean = false)

        /** 依目前這條路判斷，沒有紀錄就不提醒；公告開放直接左轉的路口一律不提醒 */
        fun judge(place: RoadState?, at: Crossing): HookTurn {
            // 航照判讀的車道只供參考，不拿來判斷規定
            val lanes = place?.takeIf { !it.unsure && it.viewed == 0 }?.lanes.orEmpty()
            return when {
                at.twoStage -> HookTurn.REQUIRED
                at.direct -> HookTurn.NONE
                lanes.size > 1 && lanes.first().motoBanned -> HookTurn.REQUIRED
                at.wideRule && lanes.count(::through) >= 3 -> HookTurn.REQUIRED
                at.box -> HookTurn.MAYBE
                else -> HookTurn.NONE
            }
        }

        /** 轉彎處的登記資料。有路線時直接比對轉彎處，沒有時找前方距離相符的 */
        fun crossing(tile: (Double, Double) -> Tile, lat: Double, lon: Double, bearing: Float?, left: Double, route: RoutePath?): Crossing {
            val here = tile(lat, lon)
            val near = if (route != null) tile(route.turnLat, route.turnLon) else here
            fun has(points: List<DoubleArray>) = points.any {
                val side = it.getOrElse(2) { 0.0 }
                if (side > 0 && (bearing == null || SpeedCameras.angleBetween(side.toFloat(), bearing) > SIDE_ANGLE)) return@any false
                if (route != null) return@any SpeedCameras.meters(it[0], it[1], route.turnLat, route.turnLon) < SAME_CROSSING
                val meters = SpeedCameras.meters(lat, lon, it[0], it[1])
                bearing != null && abs(meters - left) < SAME_CROSSING && SpeedCameras.angleBetween(SpeedCameras.azimuth(lat, lon, it[0], it[1]), bearing) < AHEAD_ANGLE
            }
            return Crossing(has(near.boxes), has(near.direct), here.wideRule, has(near.twoStage))
        }
    }

    var shown = HookTurn.NONE
        private set
    private var crossing: String? = null
    private var spoken = false

    /** [left] 為到轉彎處的公尺數。回傳這次要不要播報。 */
    fun update(maneuver: Maneuver?, left: Double, on: Boolean, judge: () -> HookTurn): Boolean {
        val id = maneuver?.let { "${it.turn}|${it.road}" }
        if (id != crossing) {
            crossing = id
            reset()
        }
        if (!on || maneuver == null || maneuver.turn !in TURNS || left < PASSED_METERS) {
            shown = HookTurn.NONE
            return false
        }
        // 同一條路可能連續左轉兩次，離得很遠就是另一個路口
        if (left > NOTICE_METERS) {
            reset()
            return false
        }
        // 進路口時常已壓到橫向的路，確認過的不再降級
        val now = judge()
        if (now > shown) shown = now
        if (shown == HookTurn.NONE || spoken) return false
        spoken = true
        return true
    }

    private fun reset() {
        shown = HookTurn.NONE
        spoken = false
    }
}
