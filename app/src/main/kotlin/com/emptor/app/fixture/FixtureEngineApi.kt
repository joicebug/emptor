package com.emptor.app.fixture

import android.content.Context
import android.graphics.BitmapFactory
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.AnchorImage
import com.emptor.engine.api.ConfirmPoint
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.JobStatus
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.SessionSummary
import com.emptor.engine.api.SubmitItem
import com.emptor.engine.api.SummaryItem
import com.emptor.engine.api.SummaryState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/** D 的明示 Demo 替身；Fixture 状态只在内存更新，不伪造提交或读屏。 */
class FixtureEngineApi(private val context: Context) : EngineApi {
    companion object {
        const val READY_SESSION = "ses_20261111_a1"
        const val EMPTY_SESSION = "ses_20261111_b2"
        const val ERROR_SESSION = "ses_20261111_error"
    }
    private val nextSession = AtomicInteger(1)
    private val demoSessions = mutableSetOf(READY_SESSION, EMPTY_SESSION)
    private val points = linkedMapOf(
        "cp_0001" to ConfirmPoint(
            "cp_0001", READY_SESSION, "包邮和运费到付两种说法对不上",
            "MONEY", "MONEY", 3, "前面说 4500 包邮，后面又说运费到付，到底是哪一种？", "PENDING",
            listOf(
                Anchor("mt_0001", listOf(50.0, 63.5, 70.0, 67.2), "4500包邮的"),
                Anchor("mt_0003", null, "运费到付"),
            ),
        ),
        "cp_0002" to ConfirmPoint(
            "cp_0002", READY_SESSION, "保修只剩口头说法，商品页写无发票",
            "BASIS", "REFUND", 3, "保修是走官方还是店保？没有发票还能保吗？", "PENDING",
            listOf(
                Anchor("mt_0003", null, "保修剩三个月"),
                Anchor("mt_0002", listOf(30.0, 56.0, 50.0, 60.0), "无发票"),
            ),
        ),
        "cp_0003" to ConfirmPoint(
            "cp_0003", READY_SESSION, "发货时间没有约定",
            "UNTIL", "USAGE", 1, "付款后多久发货？发什么快递？", "PENDING",
            listOf(Anchor("mt_0001", listOf(50.0, 63.5, 96.0, 67.2), "4500包邮的，七天可退")),
        ),
    )

    override fun createSession(title: String): EngineResult<String> {
        if (title.isBlank()) return EngineResult.Err("E_SCHEMA_INVALID", "请填写会话名称")
        val date = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        val id = "ses_" + date + "_demo" + nextSession.getAndIncrement().toString(36)
        synchronized(demoSessions) { demoSessions.add(id) }
        return EngineResult.Ok(id)
    }

    override fun setScreenRead(sessionId: String, enabled: Boolean): EngineResult<Unit> =
        EngineResult.Err("E_NOT_CONNECTED", "演示模式未接入 C 的读屏服务，未开启实际采集")

    override fun getMaterials(sessionId: String): EngineResult<List<MaterialInfo>> {
        if (sessionId == ERROR_SESSION) return EngineResult.Err("E_NOT_FOUND", "演示用错误会话")
        if (!isValidSession(sessionId)) return EngineResult.Err("E_SESSION_MISSING", "会话不存在")
        val items = if (sessionId == READY_SESSION) {
            listOf(
                MaterialInfo("mt_0001", "A11Y_TREE", "CHAT", 1762848000000L, 1, "PROMOTED"),
                MaterialInfo("mt_0002", "IMAGE", "PRODUCT", 1762848001000L, 2, "PROMOTED"),
                MaterialInfo("mt_0003", "TEXT", "CHAT", 1762848002000L, 3, "PROMOTED"),
            )
        } else emptyList()
        return EngineResult.Ok(items)
    }

    override fun getSessionSummary(sessionId: String): EngineResult<SessionSummary> {
        if (sessionId == ERROR_SESSION) return EngineResult.Err("E_NOT_FOUND", "演示错误：结果暂不可用")
        if (!isValidSession(sessionId)) return EngineResult.Err("E_SESSION_MISSING", "请先创建会话")
        val pending = synchronized(points) {
            points.values.filter { it.sessionId == sessionId && it.status == "PENDING" }
        }
        return EngineResult.Ok(SessionSummary(
            sessionId,
            if (pending.isEmpty()) SummaryState.EMPTY else SummaryState.READY,
            pending.size,
            false,
            pending.map { SummaryItem(it.pointId, it.title, it.risk, it.severity, it.suggestion) },
        ))
    }

    override fun getPointDetail(pointId: String): EngineResult<ConfirmPoint> =
        synchronized(points) {
            points[pointId]?.let { EngineResult.Ok(it) }
                ?: EngineResult.Err("E_NOT_FOUND", "确认点不存在")
        }

    override fun listPoints(sessionId: String): EngineResult<List<ConfirmPoint>> {
        if (!isValidSession(sessionId)) return EngineResult.Err("E_SESSION_MISSING", "会话不存在")
        return EngineResult.Ok(synchronized(points) {
            points.values.filter { it.sessionId == sessionId }.sortedByDescending { it.severity }
        })
    }

    override fun getMaterialText(materialId: String): EngineResult<String> = when (materialId) {
        "mt_0001" -> EngineResult.Ok(
            "标题：iPhone 13 Pro 256G\n内容：4500包邮的，七天可退\n内容：保修剩三个月，验货宝走平台",
        )
        "mt_0003" -> EngineResult.Ok("卖家：4500包邮的，七天可退\n卖家：运费到付\n卖家：保修剩三个月，验货宝走平台")
        else -> EngineResult.Err("E_NO_IMAGE", "图片材料没有可读原文，请开原图看")
    }

    override fun getAnchorImage(materialId: String, box: List<Double>?): EngineResult<AnchorImage> {
        if (materialId == "mt_0003") return EngineResult.Err("E_NO_IMAGE", "文字材料没有截图")
        if (materialId != "mt_0001" && materialId != "mt_0002") {
            return EngineResult.Err("E_NOT_FOUND", "材料不存在")
        }
        if (box != null && (box.size != 4 || box.any { it !in 0.0..100.0 })) {
            return EngineResult.Err("E_SCHEMA_INVALID", "图片坐标无效")
        }
        return try {
            val file = File(context.cacheDir, "fixture/" + materialId + ".png")
            if (!file.exists()) {
                file.parentFile?.mkdirs()
                context.assets.open("fixture/" + materialId + ".png").use { src ->
                    file.outputStream().use(src::copyTo)
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val rect = box?.takeIf { bounds.outWidth > 0 && bounds.outHeight > 0 }?.let {
                listOf(
                    it[0] * bounds.outWidth / 100.0,
                    it[1] * bounds.outHeight / 100.0,
                    it[2] * bounds.outWidth / 100.0,
                    it[3] * bounds.outHeight / 100.0,
                )
            }
            EngineResult.Ok(AnchorImage(file.absolutePath, rect))
        } catch (failure: Exception) {
            EngineResult.Err("E_NOT_FOUND", failure.message ?: "原文图片不可用")
        }
    }

    override suspend fun submitMaterials(sessionId: String, items: List<SubmitItem>): EngineResult<String> {
        if (!isValidSession(sessionId)) return EngineResult.Err("E_SESSION_MISSING", "请先创建会话")
        return EngineResult.Err("E_NOT_CONNECTED", "D 尚未接入材料落盘与分析；文件没有提交，也没有生成任务号")
    }

    override fun recordAction(pointId: String, action: String): EngineResult<ConfirmPoint> = synchronized(points) {
        val current = points[pointId] ?: return@synchronized EngineResult.Err("E_NOT_FOUND", "确认点不存在")
        if (action !in setOf("CONFIRMED", "SKIPPED", "FALSE_POSITIVE", "SUPPLEMENTED") || current.status != "PENDING") {
            return@synchronized EngineResult.Err("E_INVALID_ACTION", "当前确认点已处理或操作无效")
        }
        val updated = current.copy(status = action)
        points[pointId] = updated
        EngineResult.Ok(updated)
    }

    override fun getJobStatus(jobId: String): EngineResult<JobStatus> =
        EngineResult.Err("E_NOT_FOUND", "演示环境没有真实提交任务")

    private fun isValidSession(id: String): Boolean =
        synchronized(demoSessions) { id in demoSessions }
}
