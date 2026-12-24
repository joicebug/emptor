package com.emptor.engine.group

import com.emptor.engine.store.MaterialStore
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Test-only source mounted on :engine. Never import engine internals into :collect. */
class SelectionFactsReplay {
    @get:Rule val temporary = TemporaryFolder()
    private val sprint = File(requireNotNull(System.getenv("EMPTOR_REPLAY_DIR")))

    @Test fun replayChannels() {
        val evidence = sprint.resolve("../results/20261223-c-review/candidate-2d7afdb")
        val rows = evidence.resolve("index.tsv").readLines().drop(1).map { it.split('\t') }
        val output = mutableListOf("id\tchannel\tcase\tpage\tgroup\tselected")
        for ((session, batch) in rows.groupBy { it[3] }) {
            val root = temporary.newFolder(session)
            val store = MaterialStore(root) { true }
            val staged = batch.mapIndexed { index, row ->
                val raw = evidence.resolve(row[5])
                val kind = when (row[0]) {
                    "read" -> MaterialStore.KIND_A11Y_TREE
                    "share" -> MaterialStore.KIND_TEXT
                    "image" -> MaterialStore.KIND_IMAGE
                    else -> error(row[0])
                }
                val material = store.stageBytes(
                    session, "com.example.shop", kind, raw.extension, raw.readBytes(),
                    if (row[0] == "share") "USER_SHARE" else "USER_CAPTURE",
                    capturedAt = 1797919300000L + index * 1000,
                )
                if (row[0] == "image") {
                    val dir = root.resolve("views/$session").apply { mkdirs() }
                    evidence.resolve(row[6]).copyTo(dir.resolve("${material.materialId}.view.json"))
                }
                val lines = store.linesOf(material)
                check(lines.isNotEmpty())
                val facts = PageFactsExtractor.extract(lines)
                if (row[0] == "image" && row[2] == "030") check(store.titleOf(material) == "周末写作课")
                if (row[0] == "image" && row[2] in setOf("034", "035")) {
                    check(facts.awaitingSelection && facts.selected == null)
                }
                Triple(row, material.materialId, facts.selected.orEmpty())
            }
            val groups = ProductGrouper(store, GroupStore(root)).assign(session).materialGroups
            for ((row, id, selected) in staged.distinctBy { it.second }) {
                output += listOf(row[4], row[0], row[1], row[2], groups[id] ?: "-", selected).joinToString("\t")
            }
        }
        File(requireNotNull(System.getenv("EMPTOR_REPLAY_OUT"))).writeText(output.joinToString("\n", postfix = "\n"))
    }

    @Test fun syntheticTreesAndSharesExposeSameLines() {
        val store = MaterialStore(temporary.root) { true }
        for (page in 401..416) {
            val text = sprint.resolve("inputs/$page.txt").readLines()
            for ((ext, kind) in listOf("json" to MaterialStore.KIND_A11Y_TREE, "txt" to MaterialStore.KIND_TEXT)) {
                val material = store.stageBytes(
                    "ses_20261224_abc123", "com.example.shop", kind, ext,
                    sprint.resolve("inputs/$page.$ext").readBytes(),
                    if (ext == "txt") "USER_SHARE" else "USER_CAPTURE",
                )
                check(store.linesOf(material) == text) { "$page $ext" }
            }
        }
    }
}
