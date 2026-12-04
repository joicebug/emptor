package com.emptor.app.domain

import com.emptor.engine.api.*

/** A's receipt check uses only D's public material reads. D still owns ingestion and deduplication.
 * An unavailable or unequal original is never treated as proof of successful saving.
 */
internal fun confirmedSavedInputs(engine: EngineApi, sessionId: String, items: List<SubmitItem>,
    sameImage: (String,String)->Boolean): Set<SubmitItem> {
    val materials = (engine.getMaterials(sessionId) as? EngineResult.Ok)?.data.orEmpty()
        .filter { it.state == "STAGING" || it.state == "PROMOTED" }
    val texts = if (items.any { it.kind=="TEXT" }) materials.filter { it.kind=="TEXT" }.mapNotNull {
        (engine.getMaterialText(it.materialId) as? EngineResult.Ok)?.data
    }.toSet() else emptySet()
    val images = if(items.any{it.kind=="IMAGE"}) materials.filter { it.kind=="IMAGE" }.mapNotNull {
        (engine.getAnchorImage(it.materialId,null) as? EngineResult.Ok)?.data?.imagePath
    } else emptyList()
    return items.filter { item -> when(item.kind) {
        "TEXT" -> item.text != null && item.text in texts
        "IMAGE" -> item.uri?.let { uri -> images.any { path -> sameImage(uri,path) } } == true
        else -> false
    }}.toSet()
}

/** Only DONE with the original local batch size can establish the added count.
 * Captured/reanalysis jobs and historical jobs without a local receipt have no such count.
 */
internal fun receiptAddedCount(status: JobStatus, submittedCount: Int?): Int? =
    submittedCount?.takeIf { status.state == JobState.DONE && it >= status.duplicates.size }
        ?.minus(status.duplicates.size)

fun submissionReceiptText(status:JobStatus?, addedCount:Int?):String? {
    if(status==null || status.state!=JobState.DONE) return null
    val duplicates=status.duplicates.size
    return when {
        addedCount!=null -> "本次新增 $addedCount 份 · 已存在 $duplicates 份"
        duplicates>0 -> "引擎确认 $duplicates 份重复项未再次入库"
        else -> null
    }
}
