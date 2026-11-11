package com.emptor.app.ui

import androidx.compose.runtime.Composable
import com.emptor.engine.api.SessionSummary

/**
 * 首屏：还有 N 件事没确认。
 * 数据只来自 EngineApi.getSessionSummary；不许在这里算风险、也不许读数据库。
 */
@Composable
fun HomeScreen(summary: SessionSummary, onOpenPoint: (String) -> Unit) {
    // TODO(A)：
    // 1. 标题「还有 N 件事没确认」；列表按 severity 降序
    // 2. 超过 10 条分组折叠，默认展开前 3 条
    // 3. 空态：本次未发现需要确认的问题 + 回看材料
    // 4. 错误态：给重试，并说明材料还在本地
}