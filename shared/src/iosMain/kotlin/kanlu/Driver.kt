@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package kanlu

import kotlinx.cinterop.useContents
import platform.CoreLocation.*
import platform.Foundation.*
import platform.UIKit.UIApplication
import platform.darwin.NSObject

/** 介面用的入口；[changed] 在畫面該更新時呼叫 */
class Driver(private val changed: () -> Unit) {
    val voice = Voice()
    val data: MapData = MapData { changed() }
    val engine = Engine(data, voice)
    private val location = CLLocationManager()
    private val listener = Listener()
    private var timer: NSTimer? = null
    /** 不能偵測的原因；沒有問題時為空 */
    var problem = ""
        private set

    private val granted get() = location.authorizationStatus == kCLAuthorizationStatusAuthorizedAlways || location.authorizationStatus == kCLAuthorizationStatusAuthorizedWhenInUse
    /** 背景也能開始偵測，「捷徑」自動化才不用跳出畫面 */
    val always get() = location.authorizationStatus == kCLAuthorizationStatusAuthorizedAlways
    val denied get() = location.authorizationStatus == kCLAuthorizationStatusDenied || location.authorizationStatus == kCLAuthorizationStatusRestricted
    val precise get() = location.accuracyAuthorization == CLAccuracyAuthorization.CLAccuracyAuthorizationFullAccuracy
    /** 權限頁顯示的現況 */
    val access get() = if (always) "一律允許" else if (granted) "使用 App 期間" else if (denied) "未允許" else "尚未設定"

    init {
        location.delegate = listener
        location.desiredAccuracy = kCLLocationAccuracyBestForNavigation
        location.distanceFilter = kCLDistanceFilterNone
        location.activityType = CLActivityTypeAutomotiveNavigation
        location.pausesLocationUpdatesAutomatically = false
        data.refresh()
    }

    fun toggle() = if (engine.running) stop() else start()

    fun start() {
        when (location.authorizationStatus) {
            kCLAuthorizationStatusNotDetermined -> {
                listener.wanted = true
                location.requestWhenInUseAuthorization()
            }
            kCLAuthorizationStatusAuthorizedAlways, kCLAuthorizationStatusAuthorizedWhenInUse -> begin()
            else -> Unit
        }
        check()
        changed()
    }

    private fun check() {
        problem = if (denied) "未允許定位" else if (granted && !precise) "未開啟精確位置" else ""
    }

    /** 第一次詢問只能選「使用期間」，之後才能再要求「一律允許」 */
    fun askAlways() = if (location.authorizationStatus == kCLAuthorizationStatusNotDetermined) location.requestWhenInUseAuthorization() else location.requestAlwaysAuthorization()

    private fun begin() {
        if (engine.running) return
        engine.start()
        // 切到 Google Maps 或鎖定螢幕後繼續偵測
        location.allowsBackgroundLocationUpdates = true
        location.showsBackgroundLocationIndicator = true
        location.startUpdatingLocation()
        timer = NSTimer.scheduledTimerWithTimeInterval(1.0, true) { _ -> tick() }
        awake()
    }

    fun stop() {
        timer?.invalidate()
        timer = null
        location.stopUpdatingLocation()
        location.allowsBackgroundLocationUpdates = false
        engine.stop()
        awake()
        changed()
    }

    /** 偵測中讓螢幕保持開啟 */
    fun awake() {
        UIApplication.sharedApplication.idleTimerDisabled = engine.running && Options.keepScreen == 1
    }

    private fun tick() {
        data.refresh()
        if (engine.tick()) stop() else changed()
    }

    /** 回到前景時檢查更新 */
    fun resume() {
        check()
        data.refresh()
    }

    /** 試聽 */
    fun listen(clips: List<String>) = voice.play(Cue(clips), true)

    fun setMoto(on: Boolean) {
        Options.moto = on
        listen(listOf(if (on) "moto_mode" else "car_mode"))
        changed()
    }

    private inner class Listener : NSObject(), CLLocationManagerDelegateProtocol {
        var wanted = false

        override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
            if (wanted && manager.authorizationStatus != kCLAuthorizationStatusNotDetermined) {
                wanted = false
                start()
            } else {
                check()
                changed()
            }
        }

        override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
            for (item in didUpdateLocations) {
                val l = item as? CLLocation ?: continue
                val age = -l.timestamp.timeIntervalSinceNow
                // 剛開始時系統會先給之前記住的位置
                if (age > 5) continue
                val (lat, lon) = l.coordinate.useContents { latitude to longitude }
                val exact = l.speed >= 0 && l.speedAccuracy >= 0 && l.speedAccuracy <= 3
                engine.onFix(Fix(lat, lon, l.horizontalAccuracy, if (exact) l.speed else null, if (l.course >= 0) l.course else null, age))
            }
            changed()
        }

        override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) = Unit
    }
}
