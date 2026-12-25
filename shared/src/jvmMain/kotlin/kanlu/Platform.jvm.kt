package kanlu

import java.io.File
import java.io.RandomAccessFile
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream

/** 電腦上跑測試用 */
actual fun gunzip(data: ByteArray): ByteArray = GZIPInputStream(data.inputStream()).readBytes()
actual fun inflate(data: ByteArray): ByteArray = InflaterInputStream(data.inputStream()).readBytes()
actual fun hourNow(): Int = java.time.LocalTime.now().hour

actual class PackFile actual constructor(path: String) {
    private val file = RandomAccessFile(path, "r")
    actual fun read(at: Long, count: Int): ByteArray = ByteArray(count).also { synchronized(file) { file.seek(at); file.readFully(it) } }
    actual fun close() = file.close()
}

actual object Store {
    private val map = java.util.concurrent.ConcurrentHashMap<String, Any>()
    actual fun int(key: String, default: Int): Int = map[key] as? Int ?: default
    actual fun set(key: String, value: Int) { map[key] = value }
    actual fun text(key: String, default: String): String = map[key] as? String ?: default
    actual fun set(key: String, value: String) { map[key] = value }
    actual fun clear(keep: Set<String>) { map.keys.retainAll(keep) }
}

actual object Files {
    var folder: File = kotlin.io.path.createTempDirectory("kanlu").toFile()
    var assets = "../iosApp/Assets"
    actual fun bundled(name: String): String = "$assets/$name"
    actual fun saved(name: String): String = File(folder, name).path
    actual fun read(path: String): ByteArray? = File(path).takeIf { it.isFile }?.readBytes()
    actual fun size(path: String): Long = File(path).length()
    actual fun write(path: String, data: ByteArray) = File(path).writeBytes(data)
    actual fun delete(path: String) { File(path).delete() }
}

actual fun fetch(url: String, limit: Long, progress: (Long, Long) -> Unit): ByteArray =
    java.net.URI(url).toURL().openStream().use { it.readBytes() }.also { check(it.size <= limit); progress(it.size.toLong(), it.size.toLong()) }
actual fun sha256(data: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
actual fun wallClock(): Long = System.currentTimeMillis()
actual fun uptime(): Long = System.nanoTime() / 1_000_000
actual fun today(): String = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Taipei")).toString()
actual fun unmetered(): Boolean = true
actual fun background(work: () -> Unit) = work()
actual fun onMain(work: () -> Unit) = work()
