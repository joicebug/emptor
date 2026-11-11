package com.emptor.app.ui

import androidx.compose.runtime.Composable

/**
 * 原文高亮：box 是百分比坐标，乘原图宽高画框。
 * TEXT 材料没有坐标（box = null），按 quote 在文本里定位整行。
 */
@Composable
fun HighlightBox(imagePath: String, box: List<Double>?) {
    // TODO(A)：
    // 1. 加载原图（本地文件，不走网络）
    // 2. 半透明框 + 2 秒内可见
    // 3. 点击空白处退出高亮
}