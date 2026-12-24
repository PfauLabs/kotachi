package io.pfaulabs.kotachi

import io.pfaulabs.kotachi.rules.RepeatedLogic
import io.pfaulabs.kotachi.rules.SemanticClone
import java.nio.file.Path
import java.util.TreeMap
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertEquals

/** What `semantic-clone` and `repeated-logic` say about the files in `tests/clones`, one case each. */
class ClonesTest {
    @Test
    fun `finds copies and stays silent on code that only looks like one`() {
        val root = Fixtures.repoRoot.resolve("tests/clones")
        val program = extractMultiUnitProgram(
            root,
            listOf(
                TestUnitSpec(id = ":/main", kotlinRoots = listOf("found", "none")),
                module("core"),
                module("models"),
                module("first", listOf("core", "models")),
                module("second", listOf("core", "models")),
            ),
        )
        val byFile = TreeMap<String, ArrayList<String>>()
        for (finding in SemanticClone.check(program) + RepeatedLogic.check(program)) {
            val lines = listOf("${finding.rule.name}: ${finding.message}") + finding.evidence + "fix: ${finding.fix}"
            byFile.getOrPut(finding.pos.file) { ArrayList() } += lines.joinToString("\n    ")
        }

        val actual = byFile.entries.joinToString("\n") { [file, findings] ->
            "== $file\n" + findings.sorted().joinToString("\n")
        } + "\n"
        Fixtures.compare(root.resolve("expected.txt"), actual)
        assertEquals(emptyList(), byFile.keys.filter { Path.of(it).parent.name == "none" })
        val cases = root.resolve("found").listDirectoryEntries("*.kt").map { "found/${it.name}" }.sorted()
        assertEquals(emptyList(), cases.filter { it !in actual })
    }

    private fun module(name: String, dependencies: List<String> = emptyList()) = TestUnitSpec(
        id = ":$name/main",
        projectPath = ":$name",
        kotlinRoots = listOf("modules/$name"),
        dependencies = dependencies.map { ":$it/main" },
    )
}
