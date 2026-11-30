package com.emptor.engine.group

import com.emptor.engine.store.MaterialStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 一个商品组：`group_key` 稳定、`title` 是给用户看的组名、`source` 记 AUTO/MANUAL。
 *
 * 存在 `<materialsDir>/materials/<session_id>/groups.json`，和材料索引同目录。
 * 分组器每次重算都会整表重写，但保留用户手动改过的组（见 GroupRecorder）。
 */
data class GroupRecord(
    val groupKey: String,
    val title: String,
    val createdAt: Long = 0L,
    val source: String = SOURCE_AUTO,
) {
    companion object {
        const val SOURCE_AUTO = "AUTO"
        const val SOURCE_MANUAL = "MANUAL"
    }
}

/** 会话级商品组表的读写；文件坏了按空表处理（重算会补）。 */
class GroupStore(private val materialsDir: File) {

    fun load(sessionId: String): List<GroupRecord> {
        val file = file(sessionId)
        if (!file.isFile) return emptyList()
        return runCatching {
            val array = JSONObject(file.readText()).optJSONArray("groups") ?: JSONArray()
            (0 until array.length()).map { i ->
                val row = array.getJSONObject(i)
                GroupRecord(
                    groupKey = row.optString("group_key"),
                    title = row.optString("title"),
                    createdAt = row.optLong("created_at"),
                    source = row.optString("source").ifEmpty { GroupRecord.SOURCE_AUTO },
                )
            }.filter { it.groupKey.isNotEmpty() }
        }.getOrDefault(emptyList())
    }

    fun save(sessionId: String, groups: List<GroupRecord>) {
        val file = file(sessionId)
        file.parentFile?.mkdirs()
        val array = JSONArray()
        groups.forEach { group ->
            array.put(
                JSONObject()
                    .put("group_key", group.groupKey)
                    .put("title", group.title)
                    .put("created_at", group.createdAt)
                    .put("source", group.source),
            )
        }
        val payload = JSONObject().put("schema_version", "1.1").put("groups", array).toString(2)
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(payload, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(payload, Charsets.UTF_8)
            tmp.delete()
        }
    }

    /** 下一个可用组号：`g_0001` 起步，跳过已有 key（用户手动建过也不会撞）。 */
    fun nextKey(existing: Collection<GroupRecord>): String {
        val used = existing.map { it.groupKey }.toHashSet()
        var n = existing.size + 1
        while ("g_${n.toString().padStart(4, '0')}" in used) n++
        return "g_${n.toString().padStart(4, '0')}"
    }

    private fun file(sessionId: String): File =
        File(File(materialsDir, "materials"), "$sessionId/groups.json")

    companion object {
        /** 组表文件名，和材料索引同目录。 */
        const val GROUPS_FILE = "groups.json"

        /** 未归类在 `listGroups` 里的固定 key，与契约一致。 */
        const val UNGROUPED = "UNGROUPED"
    }
}