package com.emptor.app.domain

import android.content.Context
import com.emptor.engine.api.SubmitItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** A local intake record, not a D material or job ID. Only D assigns business IDs. */
data class IntakeBatch(
    val localId: String,
    val sessionId: String,
    val items: List<SubmitItem>,
    val jobId: String? = null,
    val failed: Boolean = false,
)

data class PendingMaterials(
    val drafts: List<SubmitItem> = emptyList(),
    val batches: List<IntakeBatch> = emptyList(),
) {
    fun retryable(sessionId: String?) = batches.filter {
        it.sessionId == sessionId && (it.failed || it.jobId == null)
    }
    fun visible(sessionId: String?) = (drafts + retryable(sessionId).flatMap { it.items }).distinct()
    fun allItems() = drafts + batches.flatMap { it.items }

    /** Only editable local items, never an active accepted batch or another transaction's record. */
    fun withoutVisibleItem(sessionId: String?, item: SubmitItem): PendingMaterials {
        val editable = retryable(sessionId).toSet()
        return copy(drafts=drafts.filterNot { it==item }, batches=batches.mapNotNull { batch ->
            if(batch !in editable) batch
            else batch.copy(items=batch.items.filterNot { it==item }).takeIf { it.items.isNotEmpty() }
        })
    }
}

interface PendingMaterialStore {
    fun load(): PendingMaterials
    fun save(state: PendingMaterials)
}

class MemoryPendingMaterialStore : PendingMaterialStore {
    private var state = PendingMaterials()
    override fun load() = state
    override fun save(state: PendingMaterials) { this.state = state }
}

/** App-private, excluded from backups. Atomic replacement survives process interruption.
 *  No raw material or credentials in the recovery preferences. No network access here.
 */
class PrivatePendingMaterialStore(context: Context) : PendingMaterialStore by
    FilePendingMaterialStore(File(context.applicationContext.filesDir, "pending_intake_v1.json"))

internal class FilePendingMaterialStore(private val file: File) : PendingMaterialStore {
    override fun load(): PendingMaterials {
        if (!file.exists()) return PendingMaterials()
        require(file.isFile && file.length() in 1L..MAX_BYTES.toLong())
        val bytes = file.readBytes()
        require(bytes.size <= MAX_BYTES)
        val root = JSONObject(bytes.toString(Charsets.UTF_8))
        // v1 只存 kind/uri/text/trigger；v2 起补 provenance 与 groupKey。
        require(root.getInt("version") in 1..2)
        fun items(array: JSONArray) = (0 until array.length()).map { i ->
            val row = array.getJSONObject(i)
            SubmitItem(kind = row.getString("kind"),
                uri = row.optString("uri").takeIf { it.isNotEmpty() },
                text = row.optString("text").takeIf { it.isNotEmpty() },
                trigger = row.getString("trigger"),
                // v1 的待提交项从未显式带 provenance，落库时按 USER_NOTE 处理；
                // v2 一定写了这个字段，空值只可能是旧文件。
                provenance = row.optString("provenance").takeIf { it.isNotEmpty() } ?: "USER_NOTE",
                groupKey = row.optString("groupKey").takeIf { it.isNotEmpty() })
        }
        val rows = root.getJSONArray("batches")
        return PendingMaterials(items(root.getJSONArray("drafts")),
            (0 until rows.length()).map { i ->
                val row = rows.getJSONObject(i)
                IntakeBatch(row.getString("localId"), row.getString("sessionId"),
                    items(row.getJSONArray("items")), row.optString("jobId").takeIf { it.isNotEmpty() },
                    row.optBoolean("failed"))
            })
    }
    override fun save(state: PendingMaterials) {
        fun items(rows: List<SubmitItem>) = JSONArray().apply {
            rows.forEach { row -> put(JSONObject().put("kind", row.kind)
                .put("uri", row.uri.orEmpty()).put("text", row.text.orEmpty()).put("trigger", row.trigger)
                .put("provenance", row.provenance).put("groupKey", row.groupKey.orEmpty())) }
        }
        val root = JSONObject().put("version", 2).put("drafts", items(state.drafts))
            .put("batches", JSONArray().apply {
                state.batches.forEach { row -> put(JSONObject().put("localId", row.localId)
                    .put("sessionId", row.sessionId).put("jobId", row.jobId.orEmpty())
                    .put("failed", row.failed).put("items", items(row.items))) }
            })
        val bytes = root.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES) { "待提交文字超出本机暂存容量" }
        val parent = requireNotNull(file.parentFile)
        check(parent.isDirectory || parent.mkdirs())
        val temporary = File.createTempFile("pending-intake-", ".tmp", parent)
        try {
            FileOutputStream(temporary).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            // No non-atomic fallback: if replacement fails the old file remains readable.
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
        } finally { temporary.delete() }
    }
    companion object { private const val MAX_BYTES = 24 * 1024 * 1024 }
}
