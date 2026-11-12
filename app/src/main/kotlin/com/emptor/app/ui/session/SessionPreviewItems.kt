package com.emptor.app.ui.session

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Modifier
import com.emptor.app.ui.DesignPage
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction

/** Session preview content only: permissions, disabled capture and generic empty/error states. */
fun LazyListScope.sessionPreviewItems(
    page: DesignPage,
    onOpen: (DesignPage) -> Unit,
    onBack: () -> Unit,
    onSession: () -> Unit,
) {
    when (page) {
        DesignPage.SCREEN_PERMISSION -> {
            item {
                CalmSection("读屏状态")
                CalmNote("默认关闭",
                    "由 C 组负责权限申请、采集和 10 分钟无操作自动停止；D 组提供读屏控制接口。")
            }
            item {
                EditAction("开启读屏 · 待接入", {}, Modifier.fillMaxWidth(), enabled = false)
                CalmMeta("尚未连接采集服务，不会发起实际屏幕读取。")
            }
            item {
                CalmRow("授权失败与低版本降级", "查看错误及权限提示页面",
                    { onOpen(DesignPage.ERROR_STATE) }, leading = "!")
                CalmRow("返回会话页", "查看会话管理", onSession, leading = "▤")
            }
        }
        DesignPage.EMPTY_STATE, DesignPage.ERROR_STATE -> {
            item {
                CalmSection("状态说明")
                CalmNote(
                    if (page == DesignPage.EMPTY_STATE) "暂时没有可展示的业务内容" else "目前无法完成此操作",
                    page.responsibility,
                )
            }
            item {
                CalmRow(
                    if (page == DesignPage.EMPTY_STATE) "查看错误状态" else "查看空状态",
                    "切换不同的状态设计",
                    { onOpen(if (page == DesignPage.EMPTY_STATE) DesignPage.ERROR_STATE else DesignPage.EMPTY_STATE) },
                    leading = "◌",
                )
            }
            item { EditAction("返回上一页", onBack, Modifier.fillMaxWidth()) }
        }
        else -> Unit
    }
}
