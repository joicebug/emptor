package com.emptor.collect.capture

/**
 * Host-side selection of already ingested materials. The C → D handoff is still CaptureBundle.
 * Never expose file paths or bytes to the UI. D validates ownership again before encoding.
 */
data class MaterialAttachment(
    val materialId: String,
    val hasImage: Boolean,
)

/** Input is the current session in chronological order, excluding deleted rows. Newest page first. */
fun attachmentPages(rows: List<MaterialAttachment>): List<List<MaterialAttachment>> {
    val seen = HashSet<String>()
    val pages = mutableListOf<List<MaterialAttachment>>()
    var page = mutableListOf<MaterialAttachment>()
    var images = 0
    for (row in rows.asReversed()) {
        if (row.materialId.isBlank() || !seen.add(row.materialId)) continue
        if (page.size == 12 || (row.hasImage && images == 6)) {
            pages.add(page.asReversed())
            page = mutableListOf()
            images = 0
        }
        page.add(row)
        if (row.hasImage) images++
    }
    if (page.isNotEmpty()) pages.add(page.asReversed())
    return pages
}
