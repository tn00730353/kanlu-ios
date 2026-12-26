package kanlu

import kotlin.math.*

/**
 * 把播報調到手機喇叭放得乾淨的最大音量。語音錄製時就接近上限，硬放大只會破音，
 * 所以改成：去掉喇叭放不出來的低頻，再提前看到峰值、平順收小，永遠不超過上限。
 */
object Loudness {
    /** 留一點空間，壓縮音檔還原後不會衝過頂 */
    private const val TOP = .89f
    private const val BOOST = 2f
    private const val LOW_CUT = 300.0
    private const val AHEAD = .003
    private const val RELEASE = .03
    /** 頭尾淡入淡出，避免接續時的啪聲 */
    private const val FADE = .003

    /** 直接改寫 [x]；[speech] 為 false 的提示音只限制上限，不去低頻也不放大 */
    fun tame(x: FloatArray, rate: Double, level: Float, speech: Boolean) {
        if (x.isEmpty()) return
        if (speech) {
            cutLow(x, rate)
            for (i in x.indices) x[i] *= BOOST
        }
        limit(x, rate)
        val fade = min((rate * FADE).toInt(), x.size / 2)
        for (i in x.indices) {
            val edge = min(i, x.size - 1 - i)
            x[i] *= if (edge < fade) level * edge / fade else level
        }
    }

    private fun cutLow(x: FloatArray, rate: Double) {
        val k = tan(PI * LOW_CUT / rate)
        val n = 1 / (1 + sqrt(2.0) * k + k * k)
        val a1 = 2 * (k * k - 1) * n
        val a2 = (1 - sqrt(2.0) * k + k * k) * n
        var z1 = 0.0
        var z2 = 0.0
        for (i in x.indices) {
            val v = x[i].toDouble()
            val y = n * v + z1
            z1 = -2 * n * v - a1 * y + z2
            z2 = n * v - a2 * y
            x[i] = y.toFloat()
        }
    }

    private fun limit(x: FloatArray, rate: Double) {
        val n = max(1, (rate * AHEAD).toInt())
        val size = x.size
        fun need(i: Int) = abs(x[i]).let { if (it > TOP) TOP / it else 1f }
        // 前後各 n 個取樣內最需要收小的程度
        val low = FloatArray(size)
        val queue = IntArray(size)
        var head = 0
        var tail = 0
        var next = 0
        for (i in 0 until size) {
            while (next < size && next <= i + n) {
                val v = need(next)
                while (tail > head && need(queue[tail - 1]) >= v) tail--
                queue[tail++] = next++
            }
            while (queue[head] < i - n) head++
            low[i] = need(queue[head])
        }
        val back = (1 - exp(-1 / (RELEASE * rate))).toFloat()
        var g = 1f
        for (i in 0 until size) {
            g = if (low[i] < g) low[i] else g + (low[i] - g) * back
            low[i] = g
        }
        // 同寬度的平均讓音量變化平順，又保證峰值到達時已經收好
        var sum = 0.0
        for (i in -n..n) sum += low[i.coerceIn(0, size - 1)]
        for (i in 0 until size) {
            val mean = (sum / (2 * n + 1)).toFloat()
            sum += low[min(size - 1, i + n + 1)] - low[max(0, i - n)]
            x[i] *= mean
        }
    }
}
