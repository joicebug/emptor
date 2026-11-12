package com.emptor.app.fixture

import android.content.Context
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.AnchorImage
import com.emptor.engine.api.ConfirmPoint
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.SessionSummary
import com.emptor.engine.api.SummaryItem
import com.emptor.engine.api.SummaryState
import java.io.File

/**
 * A 本地演示适配器：与 contracts/fixtures/used-camera 的三条确认点保持一致。
 * 真正的 D/EngineApi 实现接入后替换本类；它不持久化材料、不分析、不产生 jobId。
 */
class FixtureEngineApi(private val context: Context) : EngineApi {
    companion object {
        const val READY_SESSION = "ses_20261111_a1"
        const val EMPTY_SESSION = "ses_20261111_b2"
        const val ERROR_SESSION = "ses_20261111_error"
    }

    private val samples = listOf(
        ConfirmPoint(
            pointId = "cp_0001",
            sessionId = READY_SESSION,
            title = "包邮和运费到付两种说法对不上",
            dim = "MONEY",
            risk = "MONEY",
            severity = 3,
            suggestion = "前面说 4500 包邮，后面又说运费到付，到底是哪一种？",
            anchors = listOf(
                Anchor("mt_0001", listOf(50.0, 63.5, 70.0, 67.2), "4500包邮的"),
                Anchor("mt_0003", null, "运费到付"),
            ),
        ),
        ConfirmPoint(
            pointId = "cp_0002",
            sessionId = READY_SESSION,
            title = "保修只剩口头说法，商品页写无发票",
            dim = "BASIS",
            risk = "REFUND",
            severity = 3,
            suggestion = "保修是走官方还是店保？没有发票还能保吗？",
            anchors = listOf(
                Anchor("mt_0003", null, "保修剩三个月"),
                Anchor("mt_0002", listOf(30.0, 56.0, 50.0, 60.0), "无发票"),
            ),
        ),
        ConfirmPoint(
            pointId = "cp_0003",
            sessionId = READY_SESSION,
            title = "发货时间没有约定",
            dim = "UNTIL",
            risk = "USAGE",
            severity = 1,
            suggestion = "付款后多久发货？发什么快递？",
            anchors = listOf(
                Anchor("mt_0001", listOf(50.0, 63.5, 96.0, 67.2), "4500包邮的，七天可退"),
            ),
        ),
    )

    override fun getSessionSummary(sessionId: String): SessionSummary =
        when (sessionId) {
            READY_SESSION -> SessionSummary(
                sessionId = sessionId,
                state = SummaryState.READY,
                unconfirmedCount = samples.size,
                items = samples.map { point ->
                    SummaryItem(point.pointId, point.title, point.risk, point.severity, point.suggestion)
                },
            )
            EMPTY_SESSION -> SessionSummary(sessionId, SummaryState.EMPTY, 0, emptyList())
            ERROR_SESSION -> error("模拟不可用：这是 A 的固定错误样例")
            else -> error("E_SESSION_MISSING：没有可用的 Fixture 会话")
        }

    override fun getPointDetail(pointId: String): ConfirmPoint =
        samples.firstOrNull { it.pointId == pointId }
            ?: error("固定样例中不存在此确认点")

    override fun getAnchorImage(materialId: String, box: List<Double>): AnchorImage {
        require(box.size == 4) { "百分比框必须有四个数字" }
        require(materialId == "mt_0001" || materialId == "mt_0002") {
            "此材料没有截图；TEXT 只能根据 quote 定位"
        }
        val file = File(context.cacheDir, "fixture/$materialId.png")
        if (!file.exists()) {
            check(file.parentFile?.mkdirs() == true || file.parentFile?.isDirectory == true)
            context.assets.open("fixture/$materialId.png").use { src ->
                file.outputStream().use(src::copyTo)
            }
        }
        return AnchorImage(file.absolutePath, box)
    }

    override suspend fun submitMaterials(sessionId: String, uris: List<String>): String =
        error("D 的 submitMaterials 尚未连接，材料没有被提交，不能生成假 jobId")
}
