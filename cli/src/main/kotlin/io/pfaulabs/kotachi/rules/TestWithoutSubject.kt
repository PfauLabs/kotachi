package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import io.pfaulabs.kotachi.semantic.RefKind
import java.util.TreeMap
import java.util.TreeSet

/**
 * Tests that reach no production code: they check a copy of the logic kept in the test, a constant or nothing, so
 * they stay green whatever happens to the code they are named after.
 */
internal object TestWithoutSubject : Rule {
    override val meta = RuleMeta(
        name = "test-without-subject",
        category = "Tests",
        profile = Profile.EXPERIMENTAL,
        severity = Severity.ERROR,
        summary = "Tests that never reach production code, so no change to it can make them fail.",
        fix = "call the production code the test is named after instead of a copy of it, or delete the test",
    )

    private const val MAX_SHOWN_TESTS = 5
    private val TEST_ANNOTATIONS = setOf(
        "kotlin.test.Test",
        "org.junit.Test",
        "org.junit.jupiter.api.RepeatedTest",
        "org.junit.jupiter.api.Test",
        "org.junit.jupiter.params.ParameterizedTest",
        "org.testng.annotations.Test",
    )

    /** Annotations through which a runner, an extension or a container brings production code into the test. */
    private val WIRING_ANNOTATIONS = setOf(
        "org.junit.runner.RunWith",
        "org.junit.jupiter.api.extension.ExtendWith",
        "org.junit.jupiter.api.extension.RegisterExtension",
    )

    /** What a test uses to check something else; a call to any other library may be what the test is about. */
    private val TOOLING = listOf(
        "app.cash.turbine.",
        "com.google.common.truth.",
        "io.kotest.",
        "io.mockk.",
        "java.lang.",
        "java.math.",
        "java.time.",
        "java.util.",
        "kotlin.",
        "kotlinx.coroutines.",
        "org.assertj.",
        "org.hamcrest.",
        "org.junit.",
        "org.mockito.",
        "strikt.",
    )

    /** Ways to reach files, classes or processes by name: the test may check a manifest, a schema or a binary. */
    private val INDIRECT =
        Regex("""kotlin\.(io|reflect|script)\..*|java\.lang\.(Class|ClassLoader|Process\w*|reflect)\b.*""")
    private val CONSOLE = setOf("kotlin.io.println", "kotlin.io.print")

    override fun check(program: Program): List<Finding> {
        val testsByClass = TreeMap<String, ArrayList<Decl>>()
        val detached = TreeMap<String, ArrayList<Decl>>()
        for (decl in program.decls.values) {
            if (!isTestFunction(program, decl)) {
                continue
            }

            val owner = decl.parent ?: decl.pos.file
            testsByClass.getOrPut(owner) { ArrayList() } += decl
            if (reachesOnlyItself(program, decl)) {
                detached.getOrPut(owner) { ArrayList() } += decl
            }
        }

        return detached.map { [owner, tests] ->
            finding(program, owner, tests.sortedBy { it.pos }, testsByClass.getValue(owner).size)
        }
    }

    private fun isTestFunction(program: Program, decl: Decl): Boolean = decl.kind == DeclKind.FUN &&
        program.isTest(decl) &&
        !program.isGenerated(decl) &&
        decl.annotationUses.any { it.fqName in TEST_ANNOTATIONS } &&
        hasProductionToTest(program, decl.unit)

    private fun hasProductionToTest(program: Program, unitId: String): Boolean {
        (val dependencies, val friends) = program.units[unitId] ?: return false
        return (dependencies + friends).any { program.units[it]?.isTest == false }
    }

    private fun reachesOnlyItself(program: Program, test: Decl): Boolean {
        val seen = TreeSet<String>()
        val queue = ArrayDeque<Decl>()

        fun reach(key: String) {
            program.decls[key]?.takeIf { seen.add(key) }?.let { queue.addLast(it) }
        }

        reach(test.key)
        while (queue.isNotEmpty()) {
            val decl = queue.removeFirst()
            if (!program.isTest(decl) || mayReachOutside(program, decl)) {
                return false
            }

            decl.parent?.let(::reach)
            decl.supertypes.forEach { reach(it.rawTypeFqName()) }
            program.outgoing[decl.key].orEmpty().filter { program.isUse(it) }.forEach { reach(it.to) }
            // A class runs its initializers and overrides, and JUnit its lifecycle methods, around every test.
            program.childDecls(decl.key).filter { it.key != test.key && !isSiblingTest(it) }.forEach { member ->
                if (decl.isType && (member.kind != DeclKind.FUN || runsWithClass(member))) {
                    reach(member.key)
                }
            }
        }

        return true
    }

    private fun isSiblingTest(member: Decl): Boolean =
        member.isType || member.annotationUses.any { it.fqName in TEST_ANNOTATIONS }

    private fun runsWithClass(member: Decl): Boolean = member.isOverride || member.annotationUses.isNotEmpty()

    /** [decl] is wired by a framework, extends a library class, or calls a library that is not a testing tool. */
    private fun mayReachOutside(program: Program, decl: Decl): Boolean {
        val annotations = decl.annotationUses.map { it.fqName } + decl.annotationUses.flatMap { it.metaAnnotations }
        if (annotations.any { it in WIRING_ANNOTATIONS || !isTooling(it) }) {
            return true
        }

        val external = program.outgoing[decl.key].orEmpty().filter { it.isExternal && it.kind == RefKind.CALL }
        return decl.supertypes.any { it.startsWith("ext|") && !isTooling(it.rawTypeFqName().removePrefix("ext|")) } ||
            external.any { !isTooling(it.externalFqName) }
    }

    private fun isTooling(fqName: String): Boolean =
        TOOLING.any { fqName.startsWith(it) } && (fqName in CONSOLE || !INDIRECT.matches(fqName))

    private fun finding(program: Program, owner: String, tests: List<Decl>, total: Int): Finding {
        val first = tests.first()
        val name = program.parentOf(first)?.name ?: first.pos.file.substringAfterLast('/')
        val count = if (tests.size == total) "none of the ${plural(total, "test")}" else "${tests.size} of $total tests"
        val verb = if (tests.size == total) "reaches" else "never reach"
        val shown = listed(tests.map { (val testName = name, val pos) -> "`$testName` at $pos" }, MAX_SHOWN_TESTS)
        return Finding(
            rule = meta,
            key = owner,
            message = "$count in `$name` $verb production code",
            pos = first.pos,
            evidence = listOf(
                "tests that cannot fail when production code breaks: $shown",
                "followed through test helpers, properties, supertypes and lifecycle methods; " +
                    "all they call is test code, the standard library and testing tools",
            ),
            fix = "call the production code the test is named after instead of a copy of it, or delete the test",
            legitIf = "the test checks the standard library or a tool on purpose; " +
                "then say so with `// kotachi-ignore[test-without-subject]: <what it checks>`",
        )
    }
}
