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
    /**
     * 用户通过人工编辑把这个组迁空后置 true：它仍要出现在 `listGroups`（materialCount=0），
     * 重算不能把它当成可清理的临时 AUTO 组删掉。自动归组自己留下的空组保持 false。
     */
    val keepEmpty: Boolean = false,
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
                    keepEmpty = row.optBoolean("keep_empty", false),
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
                    .put("source", group.source)
                    .put("keep_empty", group.keepEmpty),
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

    /**
     * 下一个可用组号：`g_0001` 起步，跳过当前组表、材料归属，以及**仍被本会话的报价或
     * 订单快照引用的历史组号**。
     *
     * 为什么不能只看组表：撤销会删掉刚建的组记录、恢复材料归属，但报价与订单快照必须原样
     * 保留（不删历史）。如果下一次建组又领到同一个 `g_0002`，旧报价就会被重新当成 live，
     * 串到新组。所以历史引用和当前占用一样要绕开；人工建组与自动分配共用这里。
     */
    fun nextKey(
        sessionId: String,
        existing: Collection<GroupRecord>,
        alsoUsed: Collection<String> = emptyList(),
    ): String {
        val used = LinkedHashSet<String>()
        existing.mapTo(used) { it.groupKey }
        load(sessionId).mapTo(used) { it.groupKey }
        alsoUsed.filterTo(used) { it.isNotBlank() }
        used += historicGroupKeys(sessionId)
        return allocate(used)
    }

    /** 旧调用形态：只按传入的组记录找空号，不读会话历史。新分配请用带 sessionId 的重载。 */
    fun nextKey(existing: Collection<GroupRecord>): String =
        allocate(existing.mapTo(LinkedHashSet()) { it.groupKey })

    private fun allocate(used: Set<String>): String {
        var n = used.size + 1
        while ("g_${n.toString().padStart(4, '0')}" in used) n++
        return "g_${n.toString().padStart(4, '0')}"
    }

    /**
     * 本会话仍被报价（所有版本）或订单快照引用的组号。只读历史，不删不改任何快照。
     *
     * 旧数据没有这份「历史索引」也没关系：直接扫 journey/state.json。解析失败时退回空集，
     * 不阻塞归组（随后确认报价的人会再校验该组是否还有 active 材料）。
     */
    private fun historicGroupKeys(sessionId: String): Set<String> {
        val file = File(File(materialsDir, "journey"), "state.json")
        if (!file.isFile) return emptySet()
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val out = HashSet<String>()
            fun collect(array: org.json.JSONArray?) {
                if (array == null) return
                for (i in 0 until array.length()) {
                    val row = array.optJSONObject(i) ?: continue
                    if (row.optString("session_id") != sessionId) continue
                    row.optString("group_key").takeIf { it.isNotEmpty() }?.let(out::add)
                    row.optJSONObject("offer_snapshot")
                        ?.optString("group_key")?.takeIf { it.isNotEmpty() }?.let(out::add)
                }
            }
            collect(root.optJSONArray("offers"))
            collect(root.optJSONArray("purchases"))
            out
        }.getOrDefault(emptySet())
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
