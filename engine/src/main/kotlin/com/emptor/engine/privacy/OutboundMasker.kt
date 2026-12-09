package com.emptor.engine.privacy

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.view.ViewDoc
import com.emptor.engine.view.ViewItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 出站遮盖 + L3 拦截（A 的 P0、P12 方案 2）。
 *
 * 两道闸，缺一不可：
 * 1. **遮盖**：[prepare] 把 View 里每条 `text` 的隐私串换成 `█`，落一份遮盖副本
 *    `<materialId>.masked.view.json`，并在材料上记 `masked=1` + `masked_path`。
 *    模型看到的是遮过的字，所以它引用的 `quote` 也是遮过的——下游校验用同一份 View 就够了。
 * 2. **拦截**：[assertClean] 在真正发请求前把整段 JSON 再扫一遍，还有敏感串就
 *    报 `E_MASK_INCOMPLETE`、**不发**。遮盖是规则，规则会漏；拦截是底线。
 *
 * 为什么遮 `View` 而不是遮原文件：模型唯一能看到的材料形态就是 View，遮住 View 就等于
 * 遮住了出站面；原文件留在本地仍可给 A 展示与重看。
 */
class OutboundMasker(
    private val materialsDir: File,
    private val materials: MaterialStore,
    /**
     * 测试期开关（2026-12-08 决定）：默认开启遮盖；产品方要求先保证功能跑通、
     * 后期再补隐私处理时，把这里置 false——[prepare] 原样放行、[assertClean] 不再拦截。
     *
     * 这是「关掉过滤器」，不是「删掉过滤器」：规则、落盘副本与单测都还在，打开即可恢复。
     */
    private val enabled: Boolean = true,
) {

    /** 出站遮盖是否真的在生效。调用方据此决定能不能把未遮盖的原图送出（2026-12-09）。 */
    val isEnabled: Boolean get() = enabled

    /**
     * 返回**可以出站**的 View：没有敏感串就原样返回；有就返回遮好的那份。
     * 遮盖副本只在第一次生成，之后复用（`masked=1` 且文件还在就算已有）。
     */
    fun prepare(view: ViewDoc, material: Material): ViewDoc {
        if (!enabled) return view
        val maskedItems = view.items.map { item ->
            val safe = Redactor.redact(item.text)
            if (safe == item.text) item else item.copy(text = safe)
        }
        val changed = maskedItems != view.items || view.items.any { Redactor.hasSensitive(it.text) }
        if (!changed) return view

        val doc = view.copy(items = maskedItems)
        val path = writeCopy(material, doc)
        // 留一份「遮过的 → 原文」对照（P35）：模型引用的是遮过的字，A 要看到原文。
        // 遮盖保长度，所以同一段文字的偏移在两侧一致，回填时只换字不改位置。
        writeMap(material, view.items.zip(maskedItems).filter { (a, b) -> a.text != b.text }
            .map { (a, b) -> b.text to a.text })
        if (path != null && material.masked != 1) {
            runCatching { materials.markMasked(material.materialId, path) }
        }
        return doc
    }

    /** L3：发给模型之前对**整段 JSON** 做最后一遍扫描。 */
    fun assertClean(payload: String) {
        if (!enabled) return
        if (!Redactor.hasSensitive(payload)) return
        throw EngineFailure(
            ErrorCode.MASK_INCOMPLETE,
            "出站内容仍有未遮盖的敏感串，已拒绝发送（遮盖规则漏了，先补 Redactor 再重试）",
        )
    }

    /** `<materialId>.maskmap.json`：`items:[{masked, original}]`，只记被改过的条目，给 [QuoteRestorer] 用。 */
    private fun writeMap(material: Material, pairs: List<Pair<String, String>>) {
        if (pairs.isEmpty()) return
        val dir = File(materialsDir, MaterialStore.META_ROOT + "/" + material.sessionId)
        dir.mkdirs()
        val items = JSONArray().apply {
            pairs.forEach { (masked, original) ->
                put(JSONObject().apply { put("masked", masked); put("original", original) })
            }
        }
        val root = JSONObject().apply {
            put("material_id", material.materialId)
            put("items", items)
        }
        val target = File(dir, "${material.materialId}.maskmap.json")
        val tmp = File(dir, ".maskmap-${System.nanoTime()}.json")
        runCatching {
            tmp.writeText(root.toString(2), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }.onFailure { tmp.delete() }
    }

    private fun writeCopy(material: Material, doc: ViewDoc): String? {
        val dir = File(materialsDir, MaterialStore.META_ROOT + "/" + material.sessionId)
        if (!dir.isDirectory && !dir.mkdirs()) return null
        val name = "${material.materialId}.masked.view.json"
        val target = File(dir, name)
        val tmp = File(dir, ".masked-${System.nanoTime()}.json")
        return try {
            tmp.writeText(doc.toJsonString(), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            "${MaterialStore.META_ROOT}/${material.sessionId}/$name"
        } catch (t: Throwable) {
            tmp.delete()
            null
        }
    }
}