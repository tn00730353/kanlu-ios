package kanlu

import java.io.*
import java.util.zip.*

private const val MAGIC = 0x4B4C5244
private const val VERSION = RoadPack.VERSION

    /** 依序寫入各格，最後 [finish] 補上索引。 */
    class PackWriter(private val file: File) {
        private val out = RandomAccessFile(file, "rw").apply {
            setLength(0)
            write(ByteArray(32))
        }
        private val index = ArrayList<IntArray>()
        val tileCount get() = index.size

        fun add(key: Int, lines: List<String>) {
            val bytes = ByteArrayOutputStream()
            val deflater = Deflater(9)
            DeflaterOutputStream(bytes, deflater).use { it.write(lines.joinToString("\n").toByteArray()) }
            deflater.end()
            index += intArrayOf(key, out.filePointer.toInt(), bytes.size())
            out.write(bytes.toByteArray())
        }

        fun finish(date: Long, roads: Int) {
            val at = out.filePointer
            val buffer = java.nio.ByteBuffer.allocate(index.size * 12)
            index.sortedBy { it[0] }.forEach { row -> row.forEach(buffer::putInt) }
            out.write(buffer.array())
            out.seek(0)
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeLong(date)
            out.writeInt(roads)
            out.writeInt(index.size)
            out.writeLong(at)
            out.close()
        }

        fun abort() {
            out.close()
            file.delete()
        }
    }

