package com.emptor.engine

import android.content.Context
import android.net.Uri
import com.emptor.engine.api.AnchorImage
import com.emptor.engine.api.ConfirmPoint
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.JobState
import com.emptor.engine.api.JobStatus
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.SessionSummary
import com.emptor.engine.api.SubmitItem
import com.emptor.engine.api.SummaryState
import com.emptor.engine.store.CaptureBundle
import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 第一步的引擎实现：只打通 ① ingest 与 A 需要的读接口，全部走内存索引。
 *
 * 已实现：createSession / setScreenRead / getMaterials / getAnchorImage(IMAGE 材料) /
 * submitMaterials（A 送料 → D 自己落盘 → 生成 CaptureBundle → 入库）/ getJobStatus。
 * 未实现（第二步）：View 组装（②）、模型分析（③）、校验（④）、比对（⑤）、确认点（⑥）——
 * 因此 getSessionSummary 恒为 EMPTY，getPointDetail / recordAction 报 E_NOT_FOUND。
 *
 * 线程：除 submitMaterials（suspend，内部做文件 IO）外都是内存操作。
 */
class InMemoryEngineApi(
    context: Context,
    private val rootDir: File = File(context.filesDir, "emptor"),
) : EngineApi {

    private val appContext: Context = context.applicationContext
    private val store = MaterialStore(File(rootDir, "materials"))

    private val titles = mutableMapOf<String, String>()
    private val screenRead = mutableMapOf<String, Boolean>()
    private val jobs = mutableMapOf<String, JobStatus>()
    private var sessionCounter = 0
    private var jobCounter = 0

    // ---- 会话 ----

    override fun createSession(title: String): EngineResult<String> = guard {
        val sessionId = "ses_%s_%04x".format(
            SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()),
            ++sessionCounter,
        )
        titles[sessionId] = title
        screenRead[sessionId] = false
        store.createSession(sessionId)
        sessionId
    }

    override fun setScreenRead(sessionId: String, enabled: Boolean): EngineResult<Unit> = guard {
        requireSession(sessionId)
        screenRead[sessionId] = enabled
        Unit
    }

    override fun getMaterials(sessionId: String): EngineResult<List<MaterialInfo>> = guard {
        requireSession(sessionId)
        store.of(sessionId).map { it.toInfo() }
    }

    // ---- 读 ----

    override fun getSessionSummary(sessionId: String): EngineResult<SessionSummary> = guard {
        requireSession(sessionId)
        // ⑥ present 未实现前：确认点恒为空，A 拿到的是合法空态而不是错误
        SessionSummary(
            sessionId = sessionId,
            state = SummaryState.EMPTY,
            unconfirmedCount = 0,
            hasMore = false,
            items = emptyList(),
        )
    }

    override fun getPointDetail(pointId: String): EngineResult<ConfirmPoint> =
        EngineResult.Err(ErrorCodes.NOT_FOUND, "确认点尚未生成（⑥ present 未实现）：$pointId")

    override fun getAnchorImage(materialId: String, box: List<Double>?): EngineResult<AnchorImage> = guard {
        val material = store.byId(materialId)
            ?: throw EngineException(ErrorCodes.NOT_FOUND, "材料不存在：$materialId")
        if (material.sourceKind == "TEXT") {
            throw EngineException(ErrorCodes.NO_IMAGE, "TEXT 材料没有底图，A 只渲染 quote")
        }
        AnchorImage(
            imagePath = File(rootDir, material.rawPath).absolutePath,
            rect = box,
        )
    }

    // ---- 写 ----

    override suspend fun submitMaterials(sessionId: String, items: List<SubmitItem>): EngineResult<String> {
        val jobId = "job_%04d".format(++jobCounter)
        if (!store.hasSession(sessionId)) {
            return EngineResult.Err(
                ErrorCodes.SESSION_MISSING,
                "会话不存在：$sessionId（先 createSession）",
            )
        }
        jobs[jobId] = JobStatus(jobId, JobState.RUNNING)
        val inbox = File(rootDir, "inbox").also { it.mkdirs() }
        return try {
            items.forEachIndexed { index, item ->
                val (bytes, ext) = readItem(item)
                val temp = File(inbox, "${jobId}_$index.$ext")
                temp.writeBytes(bytes)
                try {
                    // 与 C 采集侧同一套规则：D 自己组 bundle、自己落盘，不调 C 的 writer
                    store.ingest(
                        CaptureBundle(
                            sessionId = sessionId,
                            sourceApp = "local",
                            capturedAt = System.currentTimeMillis(),
                            sourceKind = item.kind,
                            trigger = item.trigger,
                            rawPath = "",
                            masked = 0,
                        ),
                        temp,
                    )
                } finally {
                    temp.delete()
                }
            }
            jobs[jobId] = JobStatus(jobId, JobState.DONE)
            EngineResult.Ok(jobId)
        } catch (e: EngineException) {
            jobs[jobId] = JobStatus(jobId, JobState.FAILED, e.code)
            EngineResult.Err(e.code, e.message ?: e.code)
        } catch (e: Exception) {
            jobs[jobId] = JobStatus(jobId, JobState.FAILED, ErrorCodes.SCHEMA_INVALID)
            EngineResult.Err(ErrorCodes.SCHEMA_INVALID, e.message ?: "送料失败")
        }
    }

    override fun recordAction(pointId: String, action: String): EngineResult<ConfirmPoint> =
        EngineResult.Err(ErrorCodes.NOT_FOUND, "确认点尚未生成（⑥ present 未实现）：$pointId/$action")

    // ---- job ----

    override fun getJobStatus(jobId: String): EngineResult<JobStatus> =
        jobs[jobId]?.let { EngineResult.Ok(it) }
            ?: EngineResult.Err(ErrorCodes.NOT_FOUND, "任务不存在：$jobId")

    // ---- 内部 ----

    private fun requireSession(sessionId: String) {
        if (!store.hasSession(sessionId)) {
            throw EngineException(ErrorCodes.SESSION_MISSING, "会话不存在：$sessionId")
        }
    }

    private fun Material.toInfo() = MaterialInfo(
        materialId = materialId,
        kind = sourceKind,
        pageKind = pageKind,
        capturedAt = capturedAt,
        seq = seq,
        state = state,
    )

    /** A 只给来源：TEXT 用 text，IMAGE 用 content:// 或 file://。D 负责读字节与落盘。 */
    private fun readItem(item: SubmitItem): Pair<ByteArray, String> {
        if (item.kind == "TEXT") {
            val text = item.text ?: throw EngineException(ErrorCodes.SCHEMA_INVALID, "TEXT 材料缺 text")
            return text.toByteArray(Charsets.UTF_8) to "txt"
        }
        val uri = item.uri ?: throw EngineException(ErrorCodes.SCHEMA_INVALID, "${item.kind} 材料缺 uri")
        val parsed = Uri.parse(uri)
        val ext = (parsed.lastPathSegment ?: "img").substringAfterLast('.', "img").lowercase()
        val stream = appContext.contentResolver.openInputStream(parsed)
            ?: File(parsed.path ?: "").takeIf { it.isFile }?.inputStream()
            ?: throw EngineException(ErrorCodes.NOT_FOUND, "读不到材料：$uri")
        stream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_RAW_BYTES) {
                    throw EngineException(ErrorCodes.TOO_LARGE, "材料超过 ${MAX_RAW_BYTES} 字节")
                }
                out.write(buffer, 0, read)
            }
            return out.toByteArray() to ext
        }
    }

    private inline fun <T> guard(block: () -> T): EngineResult<T> =
        try {
            EngineResult.Ok(block())
        } catch (e: EngineException) {
            EngineResult.Err(e.code, e.message ?: e.code)
        } catch (e: Exception) {
            // 契约：A 永远收不到异常，兜底成错误码
            EngineResult.Err(ErrorCodes.SCHEMA_INVALID, e.message ?: "引擎内部错误")
        }

    private companion object {
        const val MAX_RAW_BYTES = 20L * 1024 * 1024
    }
}