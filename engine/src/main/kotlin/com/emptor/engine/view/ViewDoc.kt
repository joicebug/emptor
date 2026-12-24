package com.emptor.engine.view

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.round

/**
 * 接口② 的产物：材料里每一行字 + 它在哪 + 靠哪边 + 在树里多深。
 *
 * 下游（③ 模型、④ 校验、A 的高亮）**只认这份视图**，不再回头看原文件：
 * 模型输出的 `quote` 必须是某个 [ViewItem.text] 的严格子串，`box` 用来在 A 的图上画框。
 *
 * 字段与 `contracts/schemas/view.schema.json` 一一对应，序列化见 [toJson]。
 */
data class ViewItem(
    val text: String,
    /** 百分比坐标 `[x1, y1, x2, y2]`，两位小数，原点左上；TEXT 材料恒为 null。 */
    val box: List<Double>?,
    /** LEFT / RIGHT / CENTER，见 [AlignRule]。 */
    val align: String,
    val depth: Int,
    /** viewIdResourceName，拿不到就是空串。 */
    val vid: String,
)

/** 一份材料的 View；`extractor_version` 按来源分别是 text-1.0 / a11y-1.0 / ocr-1.0。 */
data class ViewDoc(
    val materialId: String,
    /** IMAGE / TEXT / A11Y_TREE */
    val kind: String,
    val width: Int,
    val height: Int,
    val extractorVersion: String,
    val pageKind: String?,
    val items: List<ViewItem>,
    /**
     * B04：这份 View 的内容**是谁给的**，D 从 `CaptureBundle` 同名字段带过来，缺省 [Provenance.OBSERVED]。
     *
     * `USER_NOTE` 的 View 只能出 `UNVERIFIABLE`，不许产生 `VALUE`——用户说明是
     * 「用户的理解」，不是材料事实。见 `prompts/rules/source-authorship.md`。
     */
    val provenance: String = Provenance.OBSERVED,
    /**
     * 读屏树被采集侧截断过（超过 5000 节点 / 60 层）。不写进 JSON——View 契约没有这个字段，
     * 只在引擎内部往下传：⑤ 据此在摘要里注明「可能漏看」，失败与否不受影响。
     */
    val truncated: Boolean = false,
    /**
     * 截图原图单选/勾选视觉选档证据（引擎内部伴随字段）。不写进 `view.json`、不污染 OCR 原文，
     * 由 Pipeline 单独落盘至 `views/<session>/<id>.selection.json` 供归组与追溯读取。
     */
    val visualSelection: VisualSelectionEvidence? = null,
) {

    fun toJson(): JSONObject {
        val root = JSONObject()
            .put("material_id", materialId)
            .put("kind", kind)
            .put("width", width)
            .put("height", height)
            .put("extractor_version", extractorVersion)
        if (pageKind != null) root.put("page_kind", pageKind)
        root.put("provenance", provenance)
        val array = JSONArray()
        for (item in items) {
            val json = JSONObject().put("text", item.text)
            val box = item.box
            if (box == null) json.put("box", JSONObject.NULL) else json.put("box", JSONArray(box))
            json.put("align", item.align)
                .put("depth", item.depth)
                .put("vid", item.vid)
            array.put(json)
        }
        root.put("items", array)
        return root
    }

    fun toJsonString(): String = toJson().toString(2)
}

object Kind {
    const val IMAGE = "IMAGE"
    const val TEXT = "TEXT"
    const val A11Y_TREE = "A11Y_TREE"
}

object Align {
    const val LEFT = "LEFT"
    const val RIGHT = "RIGHT"
    const val CENTER = "CENTER"
}

object ExtractorVersion {
    const val TEXT = "text-1.0"
    const val A11Y = "a11y-1.0"
    const val OCR = "ocr-1.0"
}

/**
 * B04 的来源身份。与 `BundleMeta.PROVENANCE_*` 同值——`store` 不该反向依赖 `view`，
 * 所以两处各写一份常量，改值时必须同时改（由 `check_contracts.py` 的一致性断言兜住）。
 */
object Provenance {
    /** 用户自己写的说明／补充，不是从对方那里采到的。 */
    const val USER_NOTE = "USER_NOTE"

    /** 从页面／聊天读屏采集到的原文。 */
    const val OBSERVED = "OBSERVED"

    /** 从别处分享或转发进来的原文。 */
    const val SHARED = "SHARED"
}

/**
 * 对齐判定。聊天里“谁说的”只能靠左右位置判断，所以这条规则直接影响 ③ 抽点和 ④ 措辞。
 *
 * 规则（可调，改动前先跑 `ViewBuildersTest`）：
 * 1. 没有 box（TEXT 材料）→ LEFT；
 * 2. `x1 >= 50`（从右半屏起笔）→ RIGHT，对应“我发出去的”气泡；
 * 3. 宽度 ≥ 50% 且中心离中线 ≤ 15% → CENTER，对应通栏的系统提示、区块标题；
 * 4. 其余 LEFT。
 *
 * 已知不完美：OCR 出来的商品长描述经常 5%–95% 通栏，会被判成 CENTER；
 * `contracts/fixtures/used-camera/views/mt_0002.view.json` 是手写的理想样本，那里全写 LEFT，
 * 与这条规则不一致——见 `docs/plan/待决问题.md` P19，改用真实 OCR 结果重出 fixture 之前，
 * 别拿 mt_0002 当对齐的验收基准。
 */
object AlignRule {

    fun of(box: List<Double>?): String {
        if (box == null || box.size < 4) return Align.LEFT
        val left = box[0]
        val right = box[2]
        val center = (left + right) / 2.0
        val width = right - left
        if (left >= 50.0) return Align.RIGHT
        if (width >= 50.0 && abs(center - 50.0) <= 15.0) return Align.CENTER
        return Align.LEFT
    }
}

/** 百分比坐标保留两位小数；验收口径与契约一致。 */
internal fun percent(value: Double): Double = round(value * 100.0) / 100.0