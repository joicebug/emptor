package com.emptor.engine.group

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SOURCE_AUTO
import com.emptor.engine.store.SOURCE_MANUAL
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 一次人工组操作（建组/改归属）的返回：只带 A 需要立即用的新组号与是否有改动。 */
internal data class GroupEditOutcome(
    val groupKey: String? = null,
    val changed: Boolean = false,
)

/** 材料原归属的一份精确快照；撤销时要一起恢复来源（AUTO/MANUAL），不能只恢复 groupKey。 */
internal data class GroupAssignmentState(
    val productKey: String?,
    val productKeySource: String,
)

/**
 * 最近一次人工归属修改的落盘记录。一次只保留最近一步，避免「撤销」后又产生新撤销记录。
 *
 * 只记录成员归属和本次新建的组；不存整张组表，撤销不会误删此后自动生成的新组。
 * 报价、订单和履约记录**不在**这份快照里：撤销只恢复归属，不回写交易事实。
 */
internal data class GroupEditRecord(
    val action: String,
    val createdGroupKey: String? = null,
    val beforeAssignments: Map<String, GroupAssignmentState>,
    val afterAssignments: Map<String, GroupAssignmentState>,
)

/**
 * 人工拆组事务：校验 → 写组表 → 写材料归属 → 写撤销记录；任何一步失败都回滚前序写入。
 *
 * `afterStep` 是内部故障注入点：单测在 `groups` / `materials` / `journal` 任一步抛错，
 * 验证不会留下「组表已建、材料没迁」或「材料已迁、没有撤销记录」的半状态。生产默认空实现。
 */
internal class GroupEditService(
    private val materials: MaterialStore,
    private val groups: GroupStore,
    private val journal: GroupEditJournal,
    private val afterStep: (String) -> Unit = {},
) {

    /**
     * 从已有组或未归类材料里新建一个 MANUAL 独立组，服务端分配 `g_NNNN`。
     *
     * - 跨会话/已删除材料报 E_NOT_FOUND，且校验发生在任何写入前；
     * - 材料已经是同一个 MANUAL 组（且该组没有别的成员）时，重复提交直接返回该组，幂等；
     * - 新组记录和材料 `productKeySource=MANUAL` 一起落盘；组名缺省取首份材料标题。
     */
    @Synchronized
    fun createGroup(sessionId: String, materialIds: List<String>, title: String?): GroupEditOutcome {
        val ids = materialIds.distinct()
        if (ids.isEmpty()) throw EngineFailure(ErrorCode.INVALID_ACTION, "至少选择一份材料才能新建商品组")
        val allRows = materials.bySession(sessionId)
        val byId = allRows.associateBy { it.materialId }
        ids.firstOrNull { it !in byId }?.let {
            throw EngineFailure(ErrorCode.NOT_FOUND, "材料不存在或不属于本会话：$it")
        }

        val current = ids.map { byId.getValue(it) }
        val currentKey = current.first().productKey
        val idSet = ids.toSet()
        if (currentKey != null &&
            current.all { it.productKey == currentKey && it.productKeySource == SOURCE_MANUAL } &&
            allRows.filter { it.productKey == currentKey }.map { it.materialId }.toSet() == idSet
        ) {
            // 同一材料集合（与顺序无关）已经在同一人工组里：重复点击/重试不再建第二个组。
            return GroupEditOutcome(groupKey = currentKey, changed = false)
        }

        val newKey = nextGroupKey(sessionId)
        val cleanTitle = title?.trim()?.replace(Regex("\\s+"), " ")?.take(24).orEmpty()
            .ifEmpty { ids.firstNotNullOfOrNull { byId[it]?.let(materials::titleOf)?.take(24) }.orEmpty() }
        val beforeGroups = groups.load(sessionId)
        val beforeUsed = allRows.mapNotNull { it.productKey }.toSet()
        val afterUsed = allRows.filter { it.materialId !in idSet }.mapNotNull { it.productKey }.toSet() + newKey
        val afterGroups = withVacatedGroups(beforeGroups, beforeUsed, afterUsed) + GroupRecord(
            groupKey = newKey,
            title = cleanTitle,
            createdAt = System.currentTimeMillis(),
            source = GroupRecord.SOURCE_MANUAL,
        )
        val before = ids.associateWith { id ->
            byId.getValue(id).let { GroupAssignmentState(it.productKey, it.productKeySource) }
        }
        val after = ids.associateWith { GroupAssignmentState(newKey, SOURCE_MANUAL) }
        write(
            sessionId = sessionId,
            beforeGroups = beforeGroups,
            afterGroups = afterGroups,
            beforeAssignments = before,
            afterAssignments = after,
            beforeRecord = journal.load(sessionId),
            afterRecord = GroupEditRecord("CREATE_GROUP", newKey, before, after),
        )
        return GroupEditOutcome(groupKey = newKey, changed = true)
    }

    /**
     * 把指定材料迁到已有组，或 `groupKey=null` 迁回未归类。等价于既有 setMaterialGroup 的
     * 写入，但把原归属/来源记进单步撤销记录。无实际变化时不写盘、也不覆盖上一条撤销。
     */
    @Synchronized
    fun moveMaterials(sessionId: String, materialIds: List<String>, groupKey: String?): GroupEditOutcome {
        val ids = materialIds.distinct()
        if (ids.isEmpty()) return GroupEditOutcome(changed = false)
        val allRows = materials.bySession(sessionId)
        val byId = allRows.associateBy { it.materialId }
        ids.firstOrNull { it !in byId }?.let {
            throw EngineFailure(ErrorCode.NOT_FOUND, "材料不存在或不属于本会话：$it")
        }
        val target = groupKey?.takeIf { it.isNotBlank() }
        if (target != null && target !in existingGroupKeys(sessionId)) {
            throw EngineFailure(ErrorCode.NOT_FOUND, "商品组不存在：$target")
        }
        val changed = ids.map { byId.getValue(it) }
            .filter { it.productKey != target || it.productKeySource != SOURCE_MANUAL }
        if (changed.isEmpty()) return GroupEditOutcome(groupKey = target, changed = false)

        val before = changed.associate { it.materialId to GroupAssignmentState(it.productKey, it.productKeySource) }
        val after = changed.associate { it.materialId to GroupAssignmentState(target, SOURCE_MANUAL) }
        val groupSnapshot = groups.load(sessionId)
        val beforeUsed = allRows.mapNotNull { it.productKey }.toSet()
        val changedIds = changed.map { it.materialId }.toSet()
        val afterUsed = allRows.mapNotNull { row ->
            if (row.materialId in changedIds) target else row.productKey
        }.toSet()
        write(
            sessionId = sessionId,
            beforeGroups = groupSnapshot,
            afterGroups = withVacatedGroups(groupSnapshot, beforeUsed, afterUsed),
            beforeAssignments = before,
            afterAssignments = after,
            beforeRecord = journal.load(sessionId),
            afterRecord = GroupEditRecord("MOVE_MATERIALS", null, before, after),
        )
        return GroupEditOutcome(groupKey = target, changed = true)
    }

    /**
     * 撤销最近一次人工建组/迁移：恢复被改材料的原 groupKey 与原 AUTO/MANUAL 来源，
     * 移除本次新建的组记录（只移这一个 key），清空撤销记录。
     *
     * 没有记录报 E_NOT_FOUND；撤销本身不写新的撤销记录，因此连续调用不会“撤回上上次”。
     * 历史报价/订单只由 JourneyService 读取时按 active group 过滤，这里不改写它们。
     */
    @Synchronized
    fun undoLastGroupChange(sessionId: String): GroupEditOutcome {
        val record = journal.load(sessionId)
            ?: throw EngineFailure(ErrorCode.NOT_FOUND, "没有可撤销的商品组修改")
        val rows = materials.bySession(sessionId).associateBy { it.materialId }
        val applicableBefore = record.beforeAssignments.filterKeys { it in rows }
        val currentForRollback = applicableBefore.keys.associateWith { id ->
            rows.getValue(id).let { GroupAssignmentState(it.productKey, it.productKeySource) }
        }
        val groupSnapshot = groups.load(sessionId)
        val afterGroups = record.createdGroupKey?.let { created ->
            groupSnapshot.filterNot { it.groupKey == created }
        } ?: groupSnapshot
        val beforeUsed = rows.values.mapNotNull { it.productKey }.toSet()
        val afterUsed = rows.keys.mapNotNull { id ->
            if (id in applicableBefore) applicableBefore.getValue(id).productKey else rows.getValue(id).productKey
        }.toSet()
        write(
            sessionId = sessionId,
            beforeGroups = groupSnapshot,
            afterGroups = withVacatedGroups(afterGroups, beforeUsed, afterUsed),
            beforeAssignments = currentForRollback,
            afterAssignments = applicableBefore,
            beforeRecord = record,
            afterRecord = null,
        )
        return GroupEditOutcome(groupKey = record.createdGroupKey, changed = true)
    }

    /**
     * 人工编辑里刚被迁空的组要保留：`listGroups` 仍返回 0 份材料的旧组（契约），重算不能
     * 把它当临时 AUTO 组清掉。已有归属的组清掉标记；原本就空着的组维持原样。
     */
    private fun withVacatedGroups(
        records: List<GroupRecord>,
        beforeUsed: Set<String>,
        afterUsed: Set<String>,
    ): List<GroupRecord> = records.map { record ->
        when {
            record.groupKey in afterUsed -> record.copy(keepEmpty = false)
            record.groupKey in beforeUsed -> record.copy(keepEmpty = true)
            else -> record
        }
    }

    private fun existingGroupKeys(sessionId: String): Set<String> {
        val used = LinkedHashSet<String>()
        groups.load(sessionId).mapTo(used) { it.groupKey }
        materials.bySession(sessionId).mapNotNullTo(used) { it.productKey }
        return used
    }

    private fun nextGroupKey(sessionId: String): String {
        // 与自动分配共用 GroupStore.nextKey：人工建组同样要绕开仍被旧报价/订单快照
        // 引用的历史组号，否则撤销后再拆组会把旧报价的 current 串到新组上。
        return groups.nextKey(sessionId, emptyList(), existingGroupKeys(sessionId))
    }

    /**
     * 三步写入事务。回滚只恢复本事务触碰的文件；故障注入点不参与回滚，避免回滚自身也被打断。
     */
    private fun write(
        sessionId: String,
        beforeGroups: List<GroupRecord>,
        afterGroups: List<GroupRecord>,
        beforeAssignments: Map<String, GroupAssignmentState>,
        afterAssignments: Map<String, GroupAssignmentState>,
        beforeRecord: GroupEditRecord?,
        afterRecord: GroupEditRecord?,
    ) {
        fun applyAssignments(states: Map<String, GroupAssignmentState>) {
            if (states.isEmpty()) return
            materials.restoreProductGroups(
                sessionId,
                states.mapValues { it.value.productKey to it.value.productKeySource },
            )
        }

        try {
            if (afterGroups != beforeGroups) {
                groups.save(sessionId, afterGroups)
                afterStep("groups")
            }
            if (afterAssignments != beforeAssignments) {
                // 正常提交路径必须让写入失败冒泡到下面的 catch：旧实现用 runCatching 包住，
                // 索引损坏被吞掉，组表已改却仍返回 changed=true。
                applyAssignments(afterAssignments)
                afterStep("materials")
            }
            journal.write(sessionId, afterRecord)
            afterStep("journal")
        } catch (failure: Throwable) {
            // 回滚三步各自兜底、互不打断；但如果哪一步回滚本身也失败，必须让调用方看见，
            // 不能静默吞掉（否则用户会以为只是普通失败，实际盘上留有半状态）。
            val rollbackFailures = ArrayList<Throwable>()
            fun rollback(block: () -> Unit) {
                try {
                    block()
                } catch (rollbackFailure: Throwable) {
                    rollbackFailures += rollbackFailure
                }
            }
            rollback { applyAssignments(beforeAssignments) }
            rollback { groups.save(sessionId, beforeGroups) }
            rollback { journal.write(sessionId, beforeRecord) }
            if (rollbackFailures.isEmpty()) throw failure
            val detail = rollbackFailures.joinToString("；") {
                it.message ?: it.javaClass.simpleName
            }
            throw EngineFailure(
                ErrorCode.STORAGE_FAILED,
                "商品组写入失败，且回滚未完整完成（$detail）；原错误：${failure.message ?: failure.javaClass.simpleName}",
                failure,
            ).also { out -> rollbackFailures.forEach(out::addSuppressed) }
        }
    }
}

/**
 * `materials/<session>/group_edits.json`：人工组操作的单步撤销记录。
 *
 * 独立于 groups.json（其 schema 是既有 1.1），不改变 group schema 或任何对外 JSON 契约。
 * 材料目录随会话一起删除，因此 deleteSession 后不会留下可撤销记录。
 */
internal class GroupEditJournal(private val materialsDir: File) {

    fun load(sessionId: String): GroupEditRecord? {
        val file = file(sessionId)
        if (!file.isFile) return null
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val last = root.optJSONObject("last") ?: return null
            GroupEditRecord(
                action = last.optString("action"),
                createdGroupKey = last.optString("created_group_key").takeIf { it.isNotEmpty() },
                beforeAssignments = assignments(last.optJSONArray("before_assignments")),
                afterAssignments = assignments(last.optJSONArray("after_assignments")),
            )
        }.getOrNull()
    }

    fun write(sessionId: String, record: GroupEditRecord?) {
        val file = file(sessionId)
        if (record == null) {
            if (file.exists() && !file.delete()) {
                throw EngineFailure(ErrorCode.INVALID_ACTION, "撤销记录清理失败")
            }
            return
        }
        file.parentFile?.mkdirs()
        val last = JSONObject()
            .put("action", record.action)
            .put("created_group_key", record.createdGroupKey ?: JSONObject.NULL)
            .put("before_assignments", assignmentsJson(record.beforeAssignments))
            .put("after_assignments", assignmentsJson(record.afterAssignments))
        val payload = JSONObject().put("schema_version", "1.0").put("last", last).toString(2)
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(payload, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(payload, Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun file(sessionId: String): File =
        File(File(materialsDir, "materials"), "$sessionId/group_edits.json")

    private fun assignments(array: JSONArray?): Map<String, GroupAssignmentState> {
        if (array == null) return emptyMap()
        val out = LinkedHashMap<String, GroupAssignmentState>()
        for (i in 0 until array.length()) {
            val row = array.optJSONObject(i) ?: continue
            val id = row.optString("material_id")
            if (id.isEmpty()) continue
            val key = if (row.isNull("product_key")) null else row.optString("product_key").takeIf { it.isNotEmpty() }
            val source = row.optString("product_key_source").ifEmpty { SOURCE_AUTO }
            out[id] = GroupAssignmentState(key, source)
        }
        return out
    }

    private fun assignmentsJson(map: Map<String, GroupAssignmentState>): JSONArray {
        val array = JSONArray()
        map.forEach { (id, state) ->
            array.put(
                JSONObject()
                    .put("material_id", id)
                    .put("product_key", state.productKey ?: JSONObject.NULL)
                    .put("product_key_source", state.productKeySource),
            )
        }
        return array
    }
}
