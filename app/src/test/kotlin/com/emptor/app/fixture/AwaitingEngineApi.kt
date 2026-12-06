package com.emptor.app.fixture

import com.emptor.engine.api.*

/**
 * A 端设计阶段默认数据源：不自动加载任何 Fixture，不伪造业务结果、会话 ID 或任务号。
 * 正式联调时由 D 提供真正的 EngineApi 实现并在 MainActivity 注入。
 */
class AwaitingEngineApi : EngineApi {
    private fun missing(owner: String, capability: String) =
        EngineResult.Err("E_NOT_CONNECTED", "由${owner}组负责接入${capability}，当前仅开放页面设计预览")

    override fun createSession(title: String): EngineResult<String> =
        missing("D", "创建会话接口")

    override fun setScreenRead(sessionId: String, enabled: Boolean): EngineResult<Unit> =
        missing("C / D", "读屏采集与控制接口")

    override fun getMaterials(sessionId: String): EngineResult<List<MaterialInfo>> =
        missing("D", "材料列表")

    override fun listUnverifiedLeads(
        sessionId: String,
    ): EngineResult<List<com.emptor.engine.api.UnverifiedLead>> = missing("D", "未核实线索")

    override fun getSessionSummary(sessionId: String): EngineResult<SessionSummary> =
        missing("D", "待确认清单")

    override fun getPointDetail(pointId: String): EngineResult<ConfirmPoint> =
        missing("D", "确认点详情")

    override fun listPoints(sessionId: String): EngineResult<List<ConfirmPoint>> =
        missing("D", "全部确认点")

    override fun getMaterialText(materialId: String): EngineResult<String> =
        missing("D", "材料全文")

    override fun getMaterialLines(materialId: String): com.emptor.engine.api.EngineResult<com.emptor.engine.api.MaterialLines> = com.emptor.engine.api.EngineResult.Err("E_NOT_FOUND", "")
    override fun getAnchorImage(materialId: String, box: List<Double>?): EngineResult<AnchorImage> =
        missing("C / D", "原图及定位")

    override suspend fun submitMaterials(sessionId: String, items: List<SubmitItem>): EngineResult<String> =
        missing("C / D", "材料采集与提交")

    override fun recordAction(pointId: String, action: String): EngineResult<ConfirmPoint> =
        missing("D", "用户反馈")

    override fun getJobStatus(jobId: String): EngineResult<JobStatus> =
        missing("D", "任务进度")
}
