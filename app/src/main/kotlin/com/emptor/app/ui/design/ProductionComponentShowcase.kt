package com.emptor.app.ui.design

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.DesignPage
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.BackRow
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.decision.PointDetailScreen
import com.emptor.app.ui.materials.MaterialPreviewScreen
import com.emptor.app.ui.session.ScreenPermissionScreen
import com.emptor.app.ui.session.SessionControls
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.ConfirmPoint
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.AnchorImage

/**
 * Development-only storybook. All samples are local composable state:
 * no ViewModel, EngineApi, fake persisted session, or business writes.
 * Every case renders its REAL production screen.
 */
@Composable
internal fun ProductionComponentShowcase(
    page: DesignPage,
    onBack: () -> Unit,
    onOpen: (DesignPage) -> Unit,
) {
    var uiStatus by remember(page) { mutableStateOf(UiStatus.READY) }
    var pointStatus by remember(page) { mutableStateOf("PENDING") }
    var screenRead by remember(page) { mutableStateOf(false) }
    var recoveredSession by remember(page) { mutableStateOf(false) }
    val context = LocalContext.current

    Column(Modifier.fillMaxSize()) {
        BackRow("页面设计工作台", onBack)
        CalmMeta("设计样例 · 仅调试版 · 不会连接业务接口")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            UiStatus.entries.forEach { stage ->
                TextButton(
                    onClick = { uiStatus = stage },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        when (stage) {
                            UiStatus.LOADING -> "加载"
                            UiStatus.EMPTY -> "空态"
                            UiStatus.ERROR -> "失败"
                            UiStatus.READY -> "正常"
                        },
                    )
                }
            }
        }
        when (page) {
            DesignPage.POINT_DETAIL -> {
                val point = ConfirmPoint(
                    pointId = "preview-point",
                    sessionId = "preview-session",
                    title = "交易条款需要进一步确认",
                    dim = "COND", risk = "MONEY", severity = 2,
                    suggestion = "请问这项条件可以提供书面说明吗？",
                    status = pointStatus,
                    anchors = listOf(
                        Anchor("preview-image", listOf(11.0, 20.0, 72.0, 40.0), "交易条款"),
                        Anchor("preview-text", null, "具体内容以沟通为准"),
                    ),
                )
                PointDetailScreen(
                    detail = when (uiStatus) {
                        UiStatus.READY -> DataState(UiStatus.READY, point)
                        UiStatus.ERROR -> DataState(UiStatus.ERROR, message = "暂时无法获取详情，请重试。")
                        UiStatus.EMPTY -> DataState(UiStatus.EMPTY)
                        UiStatus.LOADING -> DataState(UiStatus.LOADING)
                    },
                    actionNotice = if (pointStatus == "PENDING") null else "已切换预览状态（没有实际提交）",
                    onOpenAnchor = { anchor ->
                        onOpen(if (anchor.box == null) DesignPage.TEXT_ANCHOR else DesignPage.IMAGE_ANCHOR)
                    },
                    onCopySuggestion = {
                        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                            ClipData.newPlainText("建议问法（设计预览）", it),
                        )
                    },
                    onRecordAction = { pointStatus = it.name },
                    onAddMaterial = { onOpen(DesignPage.MATERIAL_IMAGE) },
                    onBackToList = onBack,
                )
            }
            DesignPage.MATERIAL_IMAGE, DesignPage.MATERIAL_TEXT -> {
                val isImage = page == DesignPage.MATERIAL_IMAGE
                val sample = MaterialInfo(
                    materialId = "preview-material",
                    kind = if (isImage) "IMAGE" else "TEXT",
                    pageKind = "CHAT",
                    capturedAt = 0L,
                    seq = 1,
                    state = "PROMOTED",
                )
                if (uiStatus == UiStatus.READY) {
                    MaterialPreviewScreen(
                        material = sample,
                        image = DataState(UiStatus.EMPTY, message = "暂无图片：设计预览不使用实际交易截图。"),
                        onBack = onBack,
                        onDecisions = { onOpen(DesignPage.POINT_DETAIL) },
                    )
                } else {
                    com.emptor.app.ui.components.CalmNote(
                        when (uiStatus) {
                            UiStatus.LOADING -> "正在读取材料"
                            UiStatus.EMPTY -> "没有材料"
                            UiStatus.ERROR -> "材料暂时无法打开"
                            UiStatus.READY -> ""
                        },
                        "此状态仅用于检查界面排版，不代表真实材料。",
                    )
                }
            }
            DesignPage.SESSION_RECOVERY -> {
                SessionControls(
                    sessionId = if (recoveredSession) "preview-session" else null,
                    sessionNotice = if (recoveredSession)
                        "设计预览：仅改变本地界面，没有调用任何正式接口" else null,
                    recoverableSessionId = if (recoveredSession) null else "preview-session",
                    screenReadEnabled = false,
                    screenReadNotice = null,
                    onCreateSession = { recoveredSession = true },
                    onRestoreSavedSession = { recoveredSession = true },
                    onToggleScreenRead = {},
                    onOpenMaterials = { onOpen(DesignPage.MATERIAL_IMAGE) },
                    onOpenDecisions = { onOpen(DesignPage.POINT_DETAIL) },
                    onOpenPermissions = { onOpen(DesignPage.SCREEN_PERMISSION) },
                    onOpenDesignTools = null,
                )
            }
            DesignPage.SCREEN_PERMISSION -> {
                ScreenPermissionScreen(
                    screenReadEnabled = uiStatus == UiStatus.READY && screenRead,
                    screenReadNotice = when (uiStatus) {
                        UiStatus.ERROR -> "暂时无法开启屏幕读取，请检查权限。"
                        UiStatus.LOADING -> "正在等待系统响应。"
                        else -> null
                    },
                    canToggle = uiStatus == UiStatus.READY,
                    onToggle = { screenRead = !screenRead },
                    onBack = onBack,
                )
            }
            else -> Unit
        }
    }
}
