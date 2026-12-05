"""Run the production refresh policy and log parser on the JVM (no Android UI emulation).

Requires the Kotlin 2.4.0 compiler cached by the project's Gradle build.
"""
from pathlib import Path
import os
import re
import subprocess
import sys
import tempfile

# Kotlin 版本跟项目 build.gradle 的 kotlinVersion 对齐，避免升版后检查脚本找不到 jar。
KOTLIN_VERSION = re.search(r"kotlinVersion\s*=\s*'([^']+)'",
    (Path(__file__).resolve().parents[1] / "build.gradle").read_text(encoding="utf-8")).group(1)

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).parent / "audit_regressions"))
from run import method, SOURCE

source_path = "ui/miuix/MiuixLogViewerActivity.kt"
source = (SOURCE / source_path).read_text(encoding="utf-8")
cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1"
coordinates = [
    ("org.jetbrains.kotlin", name, KOTLIN_VERSION) for name in
    ("kotlin-compiler-embeddable", "kotlin-build-tools-api", "kotlin-stdlib", "kotlin-script-runtime", "kotlin-daemon-embeddable")
] + [("org.jetbrains.kotlin", "kotlin-reflect", "1.6.10"),
     ("org.jetbrains.kotlinx", "kotlinx-coroutines-core-jvm", "1.8.0"),
     ("org.jetbrains", "annotations", "13.0")]
jars = [str(next((cache / group / name / version).glob(f"*/{name}-{version}.jar")))
        for group, name, version in coordinates]
classpath = os.pathsep.join(jars)
model = re.search(r"data class LogEntry\([\s\S]*?\n\)", source)[0]
code = "import java.io.*\n" + model + "\n"
limits = re.findall(r"^private const val MAX_(?:TAIL_BYTES|LOG_ENTRIES) = .+$", source, re.MULTILINE)
assert len(limits) == 2
code += "\n".join(limits) + "\n"
code += method(source_path, "private fun readTailText(") + "\n"
code += re.search(r"^private val TIME_REGEX = .+$", source, re.MULTILINE)[0] + "\n"
code += method(source_path, "private class LogTailReader") + "\n"
code += "fun loadLogEntries(file: File): List<LogEntry> = LogTailReader().poll(file)\n"
code += re.search(r"data class LogRunEntry\([\s\S]*?\n\)", source)[0] + "\n"
code += re.search(r"^private val RUN_START_REGEX = .+$", source, re.MULTILINE)[0] + "\n"
code += re.search(r"^private val INIT_START_REGEX = .+$", source, re.MULTILINE)[0] + "\n"
code += re.search(r"^private const val INIT_BOUNDARY_WINDOW_MS = .+$", source, re.MULTILINE)[0] + "\n"
code += method(source_path, "private fun timeToMillis(") + "\n"
code += method(source_path, "private fun effectiveRunStarts(") + "\n"
code += method(source_path, "private fun readRuntimeAnchors(") + "\n"
code += method(source_path, "private fun aggregateByRun(") + "\n"

code += method("ui/miuix/MiuixMainActivity.kt", "private fun accountDisplayName(") + "\n"
code += '''
// Account I/O and JSON boundary doubles; run the production label/fallback logic.
object FileUtil {
    var profile = "valid"
    // 日志目录以账号名命名（如 C176），目录里的 .uid 标记记着 uid；没有标记说明目录名本身就是 uid
    val markers = mutableMapOf<String, String>()
    fun uidOfLogFolder(folder: String?): String? = if (folder == null) null else markers[folder] ?: folder
    fun getSelfIdFile(uid: String) = File(uid)
    fun readFromFile(file: File): String = profile
}
class UserEntity(val showName: String, val account: String) {
    class UserDto { fun toEntity() = UserEntity("测试账号", "test@example.com") }
}
object JsonUtil {
    fun parseObject(body: String, type: Class<UserEntity.UserDto>): UserEntity.UserDto? = when (body) {
        "valid" -> UserEntity.UserDto()
        "null" -> null
        else -> throw IllegalArgumentException("Invalid profile")
    }
}
class ListState {
    var canScrollBackward = false
    var requests = 0
    fun requestScrollToItem(index: Int) { check(index == 0); requests++ }
}
fun main() {
    check(accountDisplayName("20880001") == "测试账号(test@example.com)")
    for (profile in listOf("", "broken", "null")) {
        FileUtil.profile = profile
        check(accountDisplayName("20880001") == "20880001")
    }
    // 目录名是账号名：靠 .uid 标记找回 uid，仍显示“名字(账号)”；读不到账号信息时显示目录名而不是空
    FileUtil.profile = "valid"
    FileUtil.markers["C176"] = "20880001"
    check(accountDisplayName("C176") == "测试账号(test@example.com)")
    for (profile in listOf("", "broken", "null")) {
        FileUtil.profile = profile
        check(accountDisplayName("C176") == "C176")
    }
    println("PASS: account label and missing/invalid profile UID fallback")
    val file = File.createTempFile("sesame-log-follow", ".log")
    try {
        val reader = LogTailReader()
        file.writeText("20:00:00.000 I: first\\n")
        val first = reader.poll(file)
        check(first.size == 1 && reader.poll(file) === first)
        val bytes = "20:00:01.000 I: 中文\\n".toByteArray(Charsets.UTF_8)
        file.appendBytes(bytes.copyOfRange(0, bytes.size - 3))
        check(reader.poll(file) === first) { "unfinished UTF-8 line must wait" }
        file.appendBytes(bytes.copyOfRange(bytes.size - 3, bytes.size))
        val second = reader.poll(file)
        check(second.size == 2 && second.last().body == "中文" && reader.poll(file) === second)
        file.writeText("20:00:02.000 I: reset\\n")
        check(reader.poll(file).single().body == "reset")
        file.writeText("20:00:03.000 I: snapshot\\n")
        val growingFile = object : File(file.path) {
            var reads = 0
            override fun length(): Long {
                if (++reads == 3) file.appendText("20:00:04.000 I: appended during poll\\n")
                return super.length()
            }
        }
        val growingReader = LogTailReader()
        growingReader.poll(growingFile)
        growingReader.poll(growingFile)
        check(growingReader.poll(growingFile).last().body == "appended during poll") {
            "tail snapshot must not consume bytes appended after it was read"
        }
        for (category in listOf("森林", "庄园", "金豆", "其他")) {
            file.writeText("20:00:00.000 $category 旧记录\\n20:00:01.000 $category 新记录\\n续行\\n")
            val displayed = loadLogEntries(file).asReversed()
            check(displayed.size == 2) { "$category records must remain separate" }
            check(displayed[0].time == "20:00:01.000" && displayed[0].tag == null)
            check(displayed[0].body == "$category 新记录\\n续行")
            check(displayed[1].body == "$category 旧记录")
        }
        println("PASS: four untagged categories display newest first and preserve continuation lines")

        val mainStarts = listOf("[账号1]开始执行:C176", "开始执行:昵称", "[账号2]开始执行:名字:后缀",
            "[账号1]开始执行", "开始执行", "[账号1]开始执行分组【森林】任务", "开始执行分组【庄园】任务",
            "[账号1]开始执行全部任务", "开始执行全部任务")
        file.writeText(mainStarts.mapIndexed { index, body -> "19:00:0$index.000 RUNTIME: $body" }.joinToString("\\n", postfix="\\n") +
            "19:01:00.000 RUNTIME: [账号1]开始执行🚀游戏任务\\n" +
            "19:01:01.000 RUNTIME: 开始执行游戏任务\\n" +
            "19:01:02.000 FOREST: [账号1]开始执行:假的分界\\n" +
            "19:01:03.000 RUNTIME: 森林阅读开始执行\\n")
        val mainAnchors = readRuntimeAnchors(file)
        check(mainAnchors == mainStarts.indices.map { "19:00:0$it.000" }) { "M named/unnamed scheduled or manual main run was lost: $mainAnchors" }
        val scheduledRows = listOf(LogEntry(1, "19:00:00.500", "FOREST", "first"), LogEntry(2, "19:00:01.500", "FARM", "second"))
        check(aggregateByRun(scheduledRows, mainAnchors).map { it.runIndex } == listOf(1, 2)) { "scheduled rounds were not separated" }

        file.writeText("20:00:00.000 RUNTIME: [账号1]开始执行\\n" +
            "20:00:01.000 RUNTIME: [账号1]开始执行游戏任务\\n" +
            "20:00:02.000 FARM: [账号1]开始执行\\n" +
            "20:00:03.000 FOREST: 森林阅读开始执行\\n" +
            "20:10:00.000 RUNTIME: [账号1]开始执行分组【森林】任务\\n")
        var anchors = readRuntimeAnchors(file)
        check(anchors == listOf("20:00:00.000", "20:10:00.000")) { "game task was treated as a run boundary" }
        val rows = listOf(LogEntry(1, "20:00:05.000", "FOREST", "old"),
            LogEntry(2, "20:10:05.000", "FARM", "claim"), LogEntry(3, "20:10:06.000", "FOREST", "claim"))
        check(aggregateByRun(rows, anchors).map { it.entries.size } == listOf(1,2))
        val selected = rows.filter { it.tag == "FOREST" && it.body.contains("claim") }
        check(aggregateByRun(selected, anchors).single().runIndex == 2)
        check(aggregateByRun(selected, anchors).single().entries == selected)
        file.appendText("20:20:00.000 RUNTIME: [账号1]开始执行全部任务\\n")
        check(readRuntimeAnchors(file).size == 3) { "new run did not refresh anchors" }
        file.appendText("旧记录\\n".repeat(500000))
        check(file.length() > MAX_TAIL_BYTES && readRuntimeAnchors(file).first() == "20:00:00.000") { "anchors outside the tail limit were lost" }
        file.writeText("21:00:00.000 RUNTIME: [账号2]开始执行\\n")
        anchors = readRuntimeAnchors(file)
        check(anchors == listOf("21:00:00.000")) { "clearing or account change retained old anchors" }
        check(aggregateByRun(emptyList(), anchors).isEmpty())
        check(aggregateByRun(rows, emptyList()).single().entries == rows)
        println("PASS: strict run boundaries, full-file anchors, live refresh/reset, category grouping and combined filters")

        file.writeText("20:00:00.000 RUNTIME: 开始执行:旧轮\\n" +
            "20:09:58.000 RUNTIME: [账号1]模块初始化开始\\n" +
            "20:09:59.000 RUNTIME: 加载中\\n" +
            "20:10:00.000 RUNTIME: 开始执行:新轮\\n" +
            "20:15:00.000 RUNTIME: 模块初始化开始\\n" +
            "20:20:00.000 RUNTIME: 开始执行:第三轮\\n")
        val initAnchors = readRuntimeAnchors(file)
        check(initAnchors == listOf("20:00:00.000", "20:09:58.000", "20:20:00.000"))
        val loading = listOf(LogEntry(1, "20:09:57.000", null, "old"),
            LogEntry(2, "20:09:59.000", null, "loading"), LogEntry(3, "20:10:01.000", null, "new"))
        check(aggregateByRun(loading, initAnchors).map { it.entries.size } == listOf(1, 2))
        check(effectiveRunStarts(listOf("20:00:00.000", "20:10:00.000"),
            listOf("20:09:49.999", "20:09:50.000")) == listOf("20:00:00.000", "20:09:50.000"))
        check(effectiveRunStarts(listOf("20:00:00.000", "20:10:00.000"),
            listOf("20:09:49.999", "20:10:01.000")) == listOf("20:00:00.000", "20:10:00.000"))
        check(effectiveRunStarts(listOf("20:00:00.000", "20:10:00.000"),
            listOf("20:09:52.000", "20:09:59.000")) == listOf("20:00:00.000", "20:09:59.000"))
        check(timeToMillis("25:00:00.000") == null && timeToMillis("20:99:00.000") == null)
        file.writeText("20:30:00.000 RUNTIME: 模块初始化开始\\n")
        check(readRuntimeAnchors(file).isEmpty()) { "initialization alone created a false execution round" }
        file.writeText("21:00:00.000 RUNTIME: [账号2]开始执行\\n")
        check(readRuntimeAnchors(file) == listOf("21:00:00.000")) { "old account initialization survived reset" }
        println("PASS: initialization boundary window, account prefixes, nearest marker, invalid time and live reset")

        check(MAX_LOG_ENTRIES == 5000 && MAX_TAIL_BYTES == 4 * 1024 * 1024L)
        val padding = " 好家任务已完成✅".repeat(15)
        file.writeText((0..5099).joinToString("\\n", postfix="\\n") { "12:00:00.000 I: entry $it$padding" })
        check(file.length() > 1024 * 1024L && file.length() < MAX_TAIL_BYTES)
        var loaded = false
        var entries = emptyList<LogEntry>()
        val listState = ListState()
        @@UPDATE@@
        updateEntries(loadLogEntries(file))
        check(entries.size == 5000 && listState.requests == 1)
        check(entries.first().body == "entry 100$padding")
        check(entries.asReversed().first().body == "entry 5099$padding")
        file.appendText("\\n12:00:01.000 I: latest")
        updateEntries(loadLogEntries(file))
        check(entries.size == 5000 && listState.requests == 2)
        file.appendText("\\n" + "continuation\\n".repeat(100))
        updateEntries(loadLogEntries(file))
        check(entries.size == 5000 && listState.requests == 3)
        listState.canScrollBackward = true // Older log, including a partially visible last card.
        file.appendText("\\n12:00:02.000 I: newer")
        updateEntries(loadLogEntries(file))
        check(listState.requests == 3)
        listState.canScrollBackward = false
        file.appendText("\\n12:00:03.000 I: newest")
        updateEntries(loadLogEntries(file))
        check(listState.requests == 4)
        listState.canScrollBackward = true
        updateEntries(emptyList(), reset = true) // Clearing / changing account or date.
        check(listState.requests == 5 && entries.isEmpty())
        updateEntries(loadLogEntries(file))
        check(listState.requests == 6)
        file.writeText("旧记录".repeat((MAX_TAIL_BYTES / 9).toInt() + 10) + "\\n12:00:05.000 OTHER: ✅ 最新结果\\n详情\\n")
        val tail = loadLogEntries(file)
        check(tail.size == 1 && tail.single().body == "✅ 最新结果\\n详情")
        check(!tail.single().body.contains('�'))
        println("PASS: 5000-entry rollover beyond 1MiB, bounded 4MiB UTF-8 tail, multiline append, manual reading, resume and reset")
    } finally { file.delete() }
}
'''.replace("@@UPDATE@@", method(source_path, "    fun updateEntries("))
assert "reverseLayout" not in source
assert re.search(r"itemsIndexed\(\s*filteredEntries\.asReversed\(\)", source), \
    "list must render filteredEntries reversed without flipping layout direction"
assert "LaunchedEffect(entries.size)" not in source
with tempfile.TemporaryDirectory(prefix="sesame-log-check-") as temporary:
    work = Path(temporary)
    kotlin = work / "LogFollowCheck.kt"
    kotlin.write_text(code, encoding="utf-8")
    subprocess.run(["java", "-cp", classpath, "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                    "-no-stdlib", "-no-reflect", "-classpath", classpath,
                    "-d", str(work), str(kotlin)], check=True)
    subprocess.run(["java", "-cp", str(work) + os.pathsep + classpath, "LogFollowCheckKt"], check=True)
