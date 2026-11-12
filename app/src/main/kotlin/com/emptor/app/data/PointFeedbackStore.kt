package com.emptor.app.data

import android.content.Context
import java.io.File
import java.util.UUID

/**
 * S13：用户点击确认点之后，前端只追加一条**行为记录**喂画像。
 *
 * 边界（照《分工》与《项目约定》，不越权）：
 * - 只记「点了哪条、哪个维度、什么动作、什么时间」，不记自由文本，不推断任何结论；
 * - 证据链（finding / material 的版本变化）由 D 负责，A 一个字节都不写；
 * - 数据只落在 App 私有目录，不上传、不联网（《项目约定》§7.2：不做无提示采集）；
 *   正式聚合表（user_event）归属待定，D 定表结构后由 A 把这里换成写库入口。
 *
 * 记录形状照《技术框架》S13 的 user_event 字段：
 * {event_id, session_id, target_id, target_kind, dim, action, at}。
 */
enum class PointAction { CONFIRMED, SKIPPED, FALSE_POSITIVE, SUPPLEMENTED }

class PointFeedbackStore(context: Context) {

    private val file = File(context.filesDir, "point_feedback.jsonl")

    /** 追加一条行为；时间统一毫秒时间戳（《项目约定》§4.5）。 */
    fun append(
        sessionId: String,
        pointId: String,
        dim: String,
        action: PointAction,
        at: Long = System.currentTimeMillis(),
    ) {
        val record = PointFeedbackRecord(
            eventId = "ev_${UUID.randomUUID()}",
            sessionId = sessionId,
            targetId = pointId,
            targetKind = TARGET_KIND,
            dim = dim,
            action = action.name,
            at = at,
        )
        file.appendText(record.toJsonLine() + "\n")
    }

    /** 只给本地调试与自检用；顺序即写入顺序。 */
    fun readAll(): List<PointFeedbackRecord> =
        if (!file.isFile) {
            emptyList()
        } else {
            file.readLines().filter { it.isNotBlank() }.mapNotNull { line ->
                runCatching { PointFeedbackRecord.fromJsonLine(line) }.getOrNull()
            }
        }

    private companion object {
        const val TARGET_KIND = "CONFIRM_POINT"
    }
}

data class PointFeedbackRecord(
    val eventId: String,
    val sessionId: String,
    val targetId: String,
    val targetKind: String,
    val dim: String,
    val action: String,
    val at: Long,
) {
    /** 手写 JSON：字段顺序固定，方便人眼比对；值全部转义。 */
    fun toJsonLine(): String = buildString {
        append('{')
        jsonField("event_id", eventId)
        jsonField("session_id", sessionId)
        jsonField("target_id", targetId)
        jsonField("target_kind", targetKind)
        jsonField("dim", dim)
        jsonField("action", action)
        append("\"at\":").append(at)
        append('}')
    }

    private fun StringBuilder.jsonField(key: String, value: String) {
        append('"').append(key).append("\":\"").append(value.escapeJson()).append("\",")
    }

    companion object {
        /**
         * 只解析本文件写出的那种一行一个对象的形状：字符串或整数十进制。
         * 手写扫描器而不是正则——值里带引号、换行、反斜杠时正则最容易错位。
         */
        fun fromJsonLine(line: String): PointFeedbackRecord {
            val fields = readJsonObject(line)
            return PointFeedbackRecord(
                eventId = requireNotNull(fields["event_id"]?.stringValue) { "缺少 event_id" },
                sessionId = requireNotNull(fields["session_id"]?.stringValue) { "缺少 session_id" },
                targetId = requireNotNull(fields["target_id"]?.stringValue) { "缺少 target_id" },
                targetKind = requireNotNull(fields["target_kind"]?.stringValue) { "缺少 target_kind" },
                dim = requireNotNull(fields["dim"]?.stringValue) { "缺少 dim" },
                action = requireNotNull(fields["action"]?.stringValue) { "缺少 action" },
                at = requireNotNull(fields["at"]?.numberValue) { "缺少 at" },
            )
        }

        private sealed interface JsonValue {
            val stringValue: String?
            val numberValue: Long?
        }

        private data class JsonString(val value: String) : JsonValue {
            override val stringValue: String? get() = value
            override val numberValue: Long? get() = null
        }

        private data class JsonNumber(val value: Long) : JsonValue {
            override val stringValue: String? get() = null
            override val numberValue: Long? get() = value
        }

        private fun readJsonObject(line: String): Map<String, JsonValue> {
            var i = line.indexOf('{')
            require(i >= 0) { "不是 JSON 对象" }
            i++
            val out = LinkedHashMap<String, JsonValue>()
            while (true) {
                i = skipSpace(line, i)
                require(i < line.length) { "JSON 提前结束" }
                when (line[i]) {
                    '}' -> return out
                    ',' -> i++
                    '"' -> {
                        val key = readString(line, i)
                        i = skipSpace(line, key.second)
                        require(line.getOrNull(i) == ':') { "键后缺冒号" }
                        i = skipSpace(line, i + 1)
                        val value =
                            if (line[i] == '"') {
                                val parsed = readString(line, i)
                                i = parsed.second
                                JsonString(parsed.first)
                            } else {
                                val start = i
                                while (i < line.length && (line[i].isDigit() || line[i] == '-')) i++
                                JsonNumber(line.substring(start, i).toLong())
                            }
                        out[key.first] = value
                    }
                    else -> i++
                }
            }
        }

        private fun skipSpace(line: String, from: Int): Int {
            var i = from
            while (i < line.length && line[i].isWhitespace()) i++
            return i
        }

        /** 从 [from] 处的引号开始读一个字符串，返回内容与结束位置（引号后一位）。 */
        private fun readString(line: String, from: Int): Pair<String, Int> {
            val out = StringBuilder()
            var i = from + 1
            while (i < line.length) {
                val ch = line[i]
                if (ch == '"') return out.toString() to (i + 1)
                if (ch != '\\') {
                    out.append(ch)
                    i++
                    continue
                }
                require(i + 1 < line.length) { "转义不完整" }
                when (val esc = line[i + 1]) {
                    '\\' -> out.append('\\')
                    '"' -> out.append('"')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    't' -> out.append('\t')
                    '/' -> out.append('/')
                    'u' -> {
                        val hex = line.substring(i + 2, minOf(i + 6, line.length))
                        out.append(hex.toIntOrNull(16)?.toChar() ?: '\\')
                        i += 4
                    }
                    else -> out.append(esc)
                }
                i += 2
            }
            error("字符串未闭合")
        }



        private fun String.escapeJson(): String = buildString {
            this@escapeJson.forEach { ch ->
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch < ' ') append("\\u").append(ch.code.toString(16).padStart(4, '0')) else append(ch)
                }
            }
        }
    }
}
