#!/usr/bin/env python3
"""把安卓版的測速核心轉成兩邊共用的 Kotlin。安卓版改了規則之後重跑一次，兩邊播報才會一致。

python3 scripts/sync_core.py <安卓專案的 app/src>
"""
import re, sys
from pathlib import Path

SRC = Path(sys.argv[1]); MAIN = SRC / 'main/java/com/dylan/bandnav'; TEST = SRC / 'test/java/com/dylan/bandnav'
ROOT = Path(__file__).resolve().parent.parent / 'shared/src'
CORE = ROOT / 'commonMain/kotlin/kanlu'


def swap(s, *pairs):
    for a, b in pairs:
        assert s.count(a) == 1, (s.count(a), a)
        s = s.replace(a, b)
    return s


def cut(s, start, end):
    i = s.index(start); j = s.index(end, i)
    return s[:i] + s[j:]


def common(s):
    s = s.replace('package com.dylan.bandnav', 'package kanlu', 1)
    s = re.sub(r'^import (java|android)\..*\n', '', s, flags=re.M)
    s = re.sub(r'"([^"]*)%\.1f([^"]*)"\.format\(java\.util\.Locale\.US, ([^)]+)\)', lambda m: f'"{m[1]}" + oneDecimal({m[3]})' + (f' + "{m[2]}"' if m[2] else ''), s)
    s = s.replace('"" + oneDecimal', 'oneDecimal')
    for a, b in (('Math.round(', 'round('), ('Math.floor(', 'kotlin.math.floor('), ('Math.toRadians(', 'toRadians('), ('Math.toDegrees(', 'toDegrees(')): s = s.replace(a, b)
    return s


def put(name, s):
    left = re.findall(r'.*(?:java\.|android\.|\bMath\.|R\.drawable|Hud\.).*', s)
    assert not left, (name, left[:3])
    (CORE / name).write_text('// 由 scripts/sync_core.py 產生，請改安卓版的原始檔\n' + s)


def read(name): return common((MAIN / name).read_text())


s = read('SpeedCameras.kt')
s = s.replace('input: InputStream', 'input: ByteArray').replace('GZIPInputStream(input).bufferedReader().useLines { lines -> lines.mapNotNull(::parseLine).toList() }', 'gunzip(input).decodeToString().lineSequence().mapNotNull(::parseLine).toList()')
s = swap(s, ('GZIPInputStream(input).bufferedReader().forEachLine { line ->', 'gunzip(input).decodeToString().lineSequence().filter { it.isNotEmpty() }.forEach { line ->'))
put('SpeedCameras.kt', s)
put('AlertPlanner.kt', read('AlertPlanner.kt'))
put('RouteFinder.kt', read('RouteFinder.kt'))
put('Sounds.kt', read('Sounds.kt'))

s = read('Sign.kt').replace('val icon: Int, val color: Int', 'val icon: String, val color: Int')
s = re.sub(r'R\.drawable\.ic_(\w+)', r'"\1"', s)
hud = (MAIN / 'Ui.kt').read_text()
s = re.sub(r'Hud\.(\w+)', lambda m: re.search(rf'const val {m[1]} = (0x\w+\.toInt\(\))', hud)[1], s)
put('Sign.kt', s)

s = read('RouteSign.kt')
s = cut(s, '\n        /** 並排的標誌', '\n    fun draw(').replace('\n    fun draw(', '    }\n    fun draw(', 1)
s = s[:s.index('    fun draw(')] + '}\n'
s = re.sub(r'^import .*\n', '', s, flags=re.M)
put('RouteSign.kt', s)

s = read('Roads.kt')
s = cut(s, '    /** 依序寫入各格', '    class Reader(')
s = swap(s, ('class Reader(file: File) {\n        private val input = RandomAccessFile(file, "r")', 'class Reader(path: String) {\n        private val input = PackFile(path)'),
         ('            check(input.readInt() == MAGIC && input.readInt() == VERSION) { "format" }\n            date = input.readLong()\n            count = input.readInt()\n            val n = input.readInt()\n            input.seek(input.readLong())\n            val raw = ByteArray(n * 12)\n            input.readFully(raw)\n            val buffer = java.nio.ByteBuffer.wrap(raw)\n',
          '            val head = input.read(0, 32)\n            check(head.intAt(0) == MAGIC && head.intAt(4) == VERSION) { "format" }\n            date = head.longAt(8)\n            count = head.intAt(16)\n            val n = head.intAt(20)\n            val raw = input.read(head.longAt(24), n * 12)\n'),
         ('keys[i] = buffer.getInt()', 'keys[i] = raw.intAt(i * 12)'), ('offsets[i] = buffer.getInt()', 'offsets[i] = raw.intAt(i * 12 + 4)'), ('sizes[i] = buffer.getInt()', 'sizes[i] = raw.intAt(i * 12 + 8)'),
         ('object : LinkedHashMap<Int, Tile>(8, .75f, true) {\n            override fun removeEldestEntry(eldest: Map.Entry<Int, Tile>) = size > 16\n        }', 'Recent<Tile>(16)'),
         ('val i = keys.binarySearch(key)', 'val i = search(keys, key)'),
         ('                val raw = ByteArray(sizes[i])\n                input.seek(offsets[i].toLong())\n                input.readFully(raw)\n                InflaterInputStream(raw.inputStream()).bufferedReader().useLines { lines ->', '                inflate(input.read(offsets[i].toLong(), sizes[i])).decodeToString().lineSequence().let { lines ->'),
         ('{ java.time.LocalTime.now().hour }', '{ hourNow() }'))
put('Roads.kt', s)

put('HookTurn.kt', read('HookTurn.kt'))

# 打包程式只有測試用得到
w = (MAIN / 'Roads.kt').read_text()
w = w[w.index('    /** 依序寫入各格'):w.index('    class Reader(')].replace('class Writer(', 'class PackWriter(')
(ROOT / 'jvmTest/kotlin/kanlu/PackWriter.kt').write_text('package kanlu\n\nimport java.io.*\nimport java.util.zip.*\n\nprivate const val MAGIC = 0x4B4C5244\nprivate const val VERSION = RoadPack.VERSION\n\n' + w)

for name in ('AlertPlannerTest.kt', 'SpeedCamerasTest.kt', 'RoadsTest.kt', 'RouteFinderTest.kt', 'HookTurnTest.kt'):
    t = (TEST / name).read_text().replace('package com.dylan.bandnav', 'package kanlu', 1).replace('src/main/assets', '../iosApp/Assets')
    t = re.sub(r'((?:java\.io\.)?File\("[^"]*"\))\.inputStream\(\)\.use\((SpeedCameras::\w+)\)', r'\1.readBytes().let(\2)', t)
    t = re.sub(r'RoadPack\.Reader\((File\("[^"]*"\)|file)\)', r'RoadPack.Reader(\1.path)', t).replace('RoadPack.Writer(', 'PackWriter(')
    # 自訂測速點還沒搬到 iPhone
    t = re.sub(r'\n    @Test fun \w+\(\) \{\n(?:(?!\n    \}\n).)*UserPoints\..*?\n    \}\n', '\n', t, flags=re.S)
    (ROOT / 'jvmTest/kotlin/kanlu' / name).write_text(t)
