@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package kanlu

import kotlinx.cinterop.*
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.Foundation.*
import platform.Network.*
import platform.darwin.*
import platform.posix.*
import platform.zlib.*

actual fun gunzip(data: ByteArray): ByteArray = unpack(data, 15 + 16)
actual fun inflate(data: ByteArray): ByteArray = unpack(data, 15)

private fun unpack(data: ByteArray, window: Int): ByteArray = memScoped {
    val z = alloc<z_stream>()
    memset(z.ptr, 0, sizeOf<z_stream>().convert())
    check(inflateInit2_(z.ptr, window, ZLIB_VERSION, sizeOf<z_stream>().toInt()) == Z_OK) { "zlib" }
    val chunks = ArrayList<ByteArray>()
    val buffer = ByteArray(65_536)
    var state = Z_OK
    try {
        data.usePinned { from ->
            z.next_in = from.addressOf(0).reinterpret()
            z.avail_in = data.size.convert()
            buffer.usePinned { to ->
                while (state != Z_STREAM_END) {
                    z.next_out = to.addressOf(0).reinterpret()
                    z.avail_out = buffer.size.convert()
                    state = platform.zlib.inflate(z.ptr, Z_NO_FLUSH)
                    check(state == Z_OK || state == Z_STREAM_END) { "zlib $state" }
                    chunks += buffer.copyOf(buffer.size - z.avail_out.toInt())
                }
            }
        }
    } finally {
        inflateEnd(z.ptr)
    }
    val all = ByteArray(chunks.sumOf { it.size })
    var at = 0
    for (c in chunks) {
        c.copyInto(all, at)
        at += c.size
    }
    all
}

actual fun hourNow(): Int = NSCalendar.currentCalendar.component(NSCalendarUnitHour, NSDate()).toInt()

actual class PackFile actual constructor(path: String) {
    private val file = fopen(path, "rb") ?: error("open")

    actual fun read(at: Long, count: Int): ByteArray {
        if (count == 0) return ByteArray(0)
        val out = ByteArray(count)
        check(fseek(file, at.convert(), SEEK_SET) == 0) { "seek" }
        out.usePinned { check(fread(it.addressOf(0), 1u, count.convert(), file).toInt() == count) { "read" } }
        return out
    }

    actual fun close() {
        fclose(file)
    }
}

actual object Store {
    private val d get() = NSUserDefaults.standardUserDefaults
    actual fun int(key: String, default: Int): Int = if (d.objectForKey(key) == null) default else d.integerForKey(key).toInt()
    actual fun set(key: String, value: Int) = d.setInteger(value.convert(), key)
    actual fun text(key: String, default: String): String = d.stringForKey(key) ?: default
    actual fun set(key: String, value: String) = d.setObject(value, key)
    actual fun clear(keep: Set<String>) {
        val own = d.persistentDomainForName(NSBundle.mainBundle.bundleIdentifier ?: return) ?: return
        own.keys.forEach { if (it is String && it !in keep) d.removeObjectForKey(it) }
    }
}

actual object Files {
    private val folder: String by lazy {
        val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
        val path = "$base/map"
        NSFileManager.defaultManager.createDirectoryAtPath(path, true, null, null)
        // 可以重新下載的圖資不必備份到 iCloud
        NSURL.fileURLWithPath(path).setResourceValue(true, NSURLIsExcludedFromBackupKey, null)
        path
    }

    actual fun bundled(name: String): String = "${NSBundle.mainBundle.resourcePath}/Assets/$name"
    actual fun saved(name: String): String = "$folder/$name"
    actual fun read(path: String): ByteArray? = NSData.dataWithContentsOfFile(path)?.toBytes()
    actual fun size(path: String): Long = (NSFileManager.defaultManager.attributesOfItemAtPath(path, null)?.get(NSFileSize) as? NSNumber)?.longLongValue ?: 0L
    actual fun write(path: String, data: ByteArray) {
        check(data.toData().writeToFile(path, true)) { "write" }
    }

    actual fun delete(path: String) {
        NSFileManager.defaultManager.removeItemAtPath(path, null)
    }
}

internal fun NSData.toBytes(): ByteArray {
    val out = ByteArray(length.toInt())
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
    return out
}

internal fun ByteArray.toData(): NSData = if (isEmpty()) NSData() else usePinned { NSData.dataWithBytes(it.addressOf(0), size.convert()) }

actual fun fetch(url: String, limit: Long, progress: (Long, Long) -> Unit): ByteArray {
    val done = dispatch_semaphore_create(0)
    var body: NSData? = null
    var problem = ""
    val request = NSURLRequest.requestWithURL(NSURL(string = url), NSURLRequestReloadIgnoringLocalCacheData, 30.0)
    val task = NSURLSession.sharedSession.dataTaskWithRequest(request) { data, response, error ->
        val code = (response as? NSHTTPURLResponse)?.statusCode?.toInt() ?: 0
        if (error != null) problem = "network" else if (code != 200) problem = "HTTP $code" else body = data
        dispatch_semaphore_signal(done)
    }
    task.resume()
    // 每 0.2 秒回報一次進度，順便檢查大小
    while (dispatch_semaphore_wait(done, dispatch_time(DISPATCH_TIME_NOW, 200_000_000)).toLong() != 0L) {
        val got = task.countOfBytesReceived
        if (got > limit) {
            task.cancel()
            error("too large")
        }
        if (got > 0) progress(got, task.countOfBytesExpectedToReceive.coerceAtLeast(0))
    }
    val data = body ?: error(problem)
    check(data.length.toLong() <= limit) { "too large" }
    return data.toBytes()
}

actual fun sha256(data: ByteArray): String {
    val out = UByteArray(CC_SHA256_DIGEST_LENGTH)
    val from = if (data.isEmpty()) ByteArray(1) else data
    from.usePinned { a -> out.usePinned { b -> CC_SHA256(a.addressOf(0), data.size.convert(), b.addressOf(0)) } }
    return out.joinToString("") { it.toString(16).padStart(2, '0') }
}

actual fun wallClock(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()
actual fun uptime(): Long = (NSProcessInfo.processInfo.systemUptime * 1000).toLong()

actual fun today(): String = NSDateFormatter().apply {
    locale = NSLocale("en_US_POSIX")
    timeZone = NSTimeZone.timeZoneWithName("Asia/Taipei")!!
    dateFormat = "yyyy-MM-dd"
}.stringFromDate(NSDate())

private object Link {
    var free = false
    private val monitor = nw_path_monitor_create()

    init {
        nw_path_monitor_set_queue(monitor, dispatch_get_main_queue())
        nw_path_monitor_set_update_handler(monitor) { path -> free = nw_path_get_status(path) == nw_path_status_satisfied && !nw_path_is_expensive(path) && !nw_path_is_constrained(path) }
        nw_path_monitor_start(monitor)
    }
}

actual fun unmetered(): Boolean = Link.free

private val queue = dispatch_queue_create("kanlu.data", null)
actual fun background(work: () -> Unit) = dispatch_async(queue, work)
actual fun onMain(work: () -> Unit) = dispatch_async(dispatch_get_main_queue(), work)
