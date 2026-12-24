package com.emptor.engine.view

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.Material
import java.io.File

/**
 * 接口② 的入口：一份材料 → 一份 View。
 *
 * 分工只有一句：**D 把材料里的字变成可引用的 item，模型和校验器只认这份 View**。
 * 三条路径共用同一套输出口径（`contracts/schemas/view.schema.json`），差别只在于字从哪来：
 * - `TEXT`：文件本身就是字，一行一条；
 * - `A11Y_TREE`：C 的读屏树，先序压平，保留 vid 与 depth；
 * - `IMAGE`：没有现成的字，必须过 [OcrEngine]（依赖注入，单测可换假实现）。
 *
 * @param materialsDir 与 `MaterialStore` 同一个目录（`<files>/emptor/materials` 这类），
 *   用来按 [Material.rawPath] 找原文件。
 * @param ocr 图片材料需要；只做 TEXT/A11Y 时可以传 null，但遇到图片会报 `E_NO_IMAGE`。
 */
class ViewBuilder(
    private val materialsDir: File,
    private val ocr: OcrEngine? = null,
    /** 页型由 D 判出来之后回写材料（P23）；不接也不影响建 View。 */
    private val onPageKind: ((String, String) -> Unit)? = null,
) {

    suspend fun build(material: Material): ViewDoc {
        val raw = File(materialsDir, material.rawPath)
        if (!raw.isFile) {
            throw EngineFailure(ErrorCode.NOT_FOUND, "材料的原文件不存在：${material.rawPath}")
        }
        val pageKind = material.pageKind
        // B04：来源身份由材料决定，三个 builder 都不需要知道它
        val doc = when (material.sourceKind) {
            Kind.TEXT -> TextViewBuilder.build(
                materialId = material.materialId,
                pageKind = pageKind,
                text = raw.readText(Charsets.UTF_8),
            )

            Kind.A11Y_TREE -> {
                val tree = A11yTreeParser.parse(raw.readText(Charsets.UTF_8))
                // 树被截断不是错误，但下游必须知道「可能漏看」
                A11yViewBuilder.build(
                    materialId = material.materialId,
                    pageKind = pageKind,
                    width = material.width ?: 0,
                    height = material.height ?: 0,
                    tree = tree,
                ).copy(truncated = tree.truncated)
            }

            Kind.IMAGE -> {
                val engine = ocr ?: throw EngineFailure(
                    ErrorCode.NO_IMAGE,
                    "图片材料需要 OCR 引擎：ViewBuilder 没有配置 OcrEngine",
                )
                val built = ImageViewBuilder.build(
                    materialId = material.materialId,
                    pageKind = pageKind,
                    ocr = engine.recognize(raw),
                )
                val visual = ImageSelectionDetector.detect(
                    materialId = material.materialId,
                    imageFile = raw,
                    items = built.items,
                )
                built.copy(visualSelection = visual)
            }

            else -> throw EngineFailure(
                ErrorCode.SCHEMA_INVALID,
                "未知的 source_kind：${material.sourceKind}（只认 IMAGE / TEXT / A11Y_TREE）",
            )
        }.copy(provenance = material.provenance)
        // 页型：材料带了就用；没带就由 D 判（C 已经不写 page_kind，见 P23）
        if (doc.pageKind != null) return doc
        // 读屏树的左右两列是网页布局，不是对话双方：结构判据对它必须关掉（P50）。
        // 截图 OCR 也一样：整页商品的左标签右价格，会被「左右都有短句」判成聊天（P61）。
        val allowStructural = material.sourceKind != Kind.A11Y_TREE && material.sourceKind != Kind.IMAGE
        val judged = PageKindJudge.judge(items = doc.items, allowStructural = allowStructural)
        onPageKind?.invoke(material.materialId, judged)
        return doc.copy(pageKind = judged)
    }
}