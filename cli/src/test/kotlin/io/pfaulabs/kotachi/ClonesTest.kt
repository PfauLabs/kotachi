package io.pfaulabs.kotachi

import io.pfaulabs.kotachi.rules.RepeatedLogic
import io.pfaulabs.kotachi.rules.SemanticClone
import java.nio.file.Path
import java.util.TreeMap
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

/** What `semantic-clone` and `repeated-logic` say about the files in `tests/clones`, one case each. */
class ClonesTest {
    @Test
    fun `finds copies and stays silent on code that only looks like one`() {
        val root = Fixtures.repoRoot.resolve("tests/clones")
        val program = extractMultiUnitProgram(
            root,
            listOf(TestUnitSpec(id = ":/main", kotlinRoots = listOf("found", "none"))),
        )
        val byFile = TreeMap<String, ArrayList<String>>()
        for (finding in SemanticClone.check(program) + RepeatedLogic.check(program)) {
            val lines = listOf("${finding.rule.name}: ${finding.message}") + finding.evidence + "fix: ${finding.fix}"
            byFile.getOrPut(finding.pos.file) { ArrayList() } += lines.joinToString("\n    ")
        }

        val actual = byFile.entries.joinToString("\n") { [file, findings] ->
            "== $file\n" + findings.sorted().joinToString("\n")
        } + "\n"
        val expected = root.resolve("expected.txt")
        if (System.getenv("KOTACHI_BLESS") == "1") {
            expected.writeText(actual)
        }

        assertEquals(expected.readText(), actual)
        assertEquals(emptyList(), byFile.keys.filter { Path.of(it).parent.name == "none" })
    }
}
