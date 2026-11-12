package com.emptor.app.ui.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.DesignPage
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.EditEyebrow
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette
import com.emptor.app.ui.decision.decisionPreviewItems
import com.emptor.app.ui.materials.materialsPreviewItems
import com.emptor.app.ui.session.sessionPreviewItems

/** Layout only; each feature owns its own preview content in its own source file. */
@Composable
fun DesignPreviewScreen(
    page: DesignPage,
    onOpen: (DesignPage) -> Unit,
    onBack: () -> Unit,
    onMaterials: () -> Unit,
    onSession: () -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(page) { listState.scrollToItem(0) }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 122.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp),
    ) {
        item {
            TextButton(onClick = onBack) {
                Text("‹  返回上一页", color = EditPalette.Forest, fontSize = 13.sp)
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                EditEyebrow("DESIGN PREVIEW  /  A TEAM", EditPalette.Forest)
                EditHeadline(page.title)
                if (page == DesignPage.CATALOG) {
                    Text("选择一个页面进入。这里只是设计目录，不是交易功能列表。",
                        color = EditPalette.Subtext, fontSize = 12.sp)
                } else {
                    CalmMeta(page.responsibility)
                    Text("设计预览 · 非实际业务结果",
                        color = EditPalette.Forest, fontSize = 11.sp)
                }
            }
        }
        when (page) {
            DesignPage.CATALOG -> catalogItems(onOpen, onMaterials, onSession)
            DesignPage.POINT_DETAIL, DesignPage.IMAGE_ANCHOR, DesignPage.TEXT_ANCHOR ->
                decisionPreviewItems(page, onOpen, onMaterials)
            DesignPage.MATERIAL_IMAGE, DesignPage.MATERIAL_TEXT, DesignPage.JOB_STATUS ->
                materialsPreviewItems(page, onOpen, onMaterials)
            DesignPage.SCREEN_PERMISSION, DesignPage.SESSION_RECOVERY,
            DesignPage.EMPTY_STATE, DesignPage.ERROR_STATE ->
                sessionPreviewItems(page, onOpen, onBack, onSession)
        }
        item { CalmMeta("开发设计预览不包含测试交易与模拟分析结论；接入正式数据后由对应接口驱动内容。") }
    }
}
