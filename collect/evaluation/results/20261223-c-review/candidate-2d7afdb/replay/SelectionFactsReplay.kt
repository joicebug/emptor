package com.emptor.engine.group

import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.view.A11yControlState
import com.emptor.engine.view.A11yTreeParser
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File

/** Replays the captured inputs through the same fact extraction used by rule-based grouping. */
class SelectionFactsReplay {
    @get:Rule
    val temporary = TemporaryFolder()

    @Test
    fun exportPageFacts() {
        val evidence = File(requireNotNull(System.getenv("EMPTOR_C_REVIEW_EVIDENCE")))
        val files = temporary.newFolder("replay")
        val store = MaterialStore(files)
        val records = evidence.resolve("index.tsv").readLines().drop(1).map { line ->
            val columns = line.split('\t')
            val (channel, case, page, session, materialId) = columns
            val input = evidence.resolve(columns[5])
            val view = evidence.resolve(columns[6])
            val kind = when (channel) {
                "read" -> MaterialStore.KIND_A11Y_TREE
                "share" -> MaterialStore.KIND_TEXT
                "image" -> MaterialStore.KIND_IMAGE
                else -> error("Unknown channel $channel")
            }
            val rawDir = files.resolve("raw").apply { mkdirs() }
            val raw = rawDir.resolve(input.name)
            input.copyTo(raw, overwrite = true)
            if (channel == "image") {
                val viewDir = files.resolve("views/$session").apply { mkdirs() }
                val target = viewDir.resolve("$materialId.view.json")
                view.copyTo(target, overwrite = true)
            }
            val material = Material(
                materialId = materialId,
                sessionId = session,
                rawPath = raw.relativeTo(files).invariantSeparatorsPath,
                sourceKind = kind,
                state = "STAGING",
                seq = 1,
                sha256 = "",
            )
            val control = if (channel == "read") {
                A11yControlState.selectedLabel(A11yTreeParser.parse(raw.readText()))
            } else {
                null
            }
            val lines = store.linesOf(material)
            check(lines.isNotEmpty()) { "Missing input lines for $materialId" }
            val facts = PageFactsExtractor.extract(lines)
            listOf(channel, case, page, session, materialId, control.orEmpty(),
                facts.selected.orEmpty(), facts.awaitingSelection, columns[7]).joinToString("\t")
        }
        val header = "channel\tcase\tpage\tsession\tmaterial\tcontrol_selected\tpage_facts_selected\tawaiting_selection\tdevice_group_key"
        val output = File(requireNotNull(System.getenv("EMPTOR_C_REVIEW_FACTS_OUTPUT")))
        output.writeText((listOf(header) + records).joinToString("\n", postfix = "\n"))
    }
}
