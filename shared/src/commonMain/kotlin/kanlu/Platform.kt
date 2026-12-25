package kanlu

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor

/** 各平台自行實作的部分；規則與資料處理都在共用程式 */
expect fun gunzip(data: ByteArray): ByteArray

/** zlib 格式 */
expect fun inflate(data: ByteArray): ByteArray

expect fun hourNow(): Int

/** 開著的圖資檔，需要哪一段才讀哪一段 */
expect class PackFile(path: String) {
    fun read(at: Long, count: Int): ByteArray
    fun close()
}

internal fun toRadians(degrees: Double) = degrees / 180.0 * PI
internal fun toDegrees(radians: Double) = radians * 180.0 / PI

/** 四捨五入，.5 一律往上 */
internal fun round(value: Double): Long = floor(value + 0.5).toLong()

internal fun oneDecimal(value: Double): String {
    val n = round(abs(value) * 10)
    return (if (value < 0 && n > 0) "-" else "") + "${n / 10}.${n % 10}"
}

internal fun ByteArray.intAt(i: Int) = (this[i].toInt() and 255 shl 24) or (this[i + 1].toInt() and 255 shl 16) or (this[i + 2].toInt() and 255 shl 8) or (this[i + 3].toInt() and 255)
internal fun ByteArray.longAt(i: Int) = (intAt(i).toLong() shl 32) or (intAt(i + 4).toLong() and 0xFFFFFFFFL)

/** 找不到時為負數 */
internal fun search(keys: IntArray, key: Int): Int {
    var low = 0
    var high = keys.size - 1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (keys[mid] < key) low = mid + 1 else if (keys[mid] > key) high = mid - 1 else return mid
    }
    return -1
}

/** 只留最近用到的 [most] 份 */
internal class Recent<T>(private val most: Int) {
    private val map = LinkedHashMap<Int, T>()

    fun getOrPut(key: Int, make: () -> T): T {
        val value = map.remove(key) ?: make()
        map[key] = value
        if (map.size > most) map.remove(map.keys.first())
        return value
    }
}

/** 設定的存放處 */
expect object Store {
    fun int(key: String, default: Int): Int
    fun set(key: String, value: Int)
    fun text(key: String, default: String): String
    fun set(key: String, value: String)
    /** 清除 [keep] 以外的全部設定 */
    fun clear(keep: Set<String>)
}

/** 內建與下載的檔案 */
expect object Files {
    /** 隨 App 附上的檔案的路徑 */
    fun bundled(name: String): String
    /** 下載回來的檔案的路徑；檔案不一定存在 */
    fun saved(name: String): String
    /** 讀不到時為 null */
    fun read(path: String): ByteArray?
    fun size(path: String): Long
    /** 先寫到暫存檔再換名，中斷時不會留下半份 */
    fun write(path: String, data: ByteArray)
    fun delete(path: String)
}

/** 下載整個檔案；失敗時丟出例外。只在背景呼叫 */
expect fun fetch(url: String, limit: Long, progress: (Long, Long) -> Unit): ByteArray
expect fun sha256(data: ByteArray): String
/** 1970 年起的毫秒數 */
expect fun wallClock(): Long
/** 開機起的毫秒數，不受校時影響 */
expect fun uptime(): Long
/** 台灣日期 yyyy-MM-dd */
expect fun today(): String
/** 是否連在不計流量的網路 */
expect fun unmetered(): Boolean
/** 在背景執行；一次一件，依序進行 */
expect fun background(work: () -> Unit)
/** 回到主執行緒 */
expect fun onMain(work: () -> Unit)
