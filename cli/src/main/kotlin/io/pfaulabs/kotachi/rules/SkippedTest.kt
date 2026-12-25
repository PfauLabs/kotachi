package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind

/**
 * JUnit Jupiter runs a `@Test` method only if it returns `void` and is not private, and passes over any other one
 * without failing the build. In Kotlin the result type is mostly inferred: `@Test fun x() = runBlocking { ... }`
 * returns whatever its last call does, as `assertFailsWith` returns the exception.
 */
internal object SkippedTest : Rule {
    override val meta = RuleMeta(
        name = "skipped-test",
        category = "Tests",
        profile = Profile.EXPERIMENTAL,
        severity = Severity.ERROR,
        summary = "JUnit Jupiter tests that never run, because they return a value or are private.",
        fix = "declare the result type `: Unit`, or use a block body, and make the test non-private",
    )

    private val JUPITER_TESTS = setOf(
        "org.junit.jupiter.api.RepeatedTest",
        "org.junit.jupiter.api.Test",
        "org.junit.jupiter.params.ParameterizedTest",
    )
    private val KOTLIN_PACKAGES = Regex("""\bkotlin\.(collections\.)?(?=[A-Z])""")

    override fun check(program: Program): List<Finding> = program.decls.values.mapNotNull { decl ->
        val reason = if (program.isTestFunction(decl, JUPITER_TESTS)) reasonSkipped(decl) else null
        reason?.let { finding(program, decl, it) }
    }

    private fun reasonSkipped(decl: Decl): String? = when {
        decl.isPrivate -> "it is private"
        "returns-value" in decl.flags -> "it returns `${decl.returnType.orEmpty().replace(KOTLIN_PACKAGES, "")}`"
        else -> null
    }

    private fun finding(program: Program, decl: Decl, reason: String): Finding = Finding(
        rule = meta,
        key = decl.key,
        message = "JUnit never runs `${program.displayName(decl)}`: $reason",
        pos = decl.pos,
        evidence = listOf("JUnit Jupiter passes over private `@Test` methods and those that do not return `void`"),
        fix = if (decl.isPrivate) "remove `private`" else "declare the result type `: Unit` or use a block body",
        legitIf = "another engine runs it; then say so with `// kotachi-ignore[skipped-test]: <which engine>`",
    )
}

/** A function that a test framework runs for one of [annotations]. */
internal fun Program.isTestFunction(decl: Decl, annotations: Set<String>): Boolean = decl.kind == DeclKind.FUN &&
    isTest(decl) &&
    !isGenerated(decl) &&
    decl.annotationUses.any { it.fqName in annotations }
