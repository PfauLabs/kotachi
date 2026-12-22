package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import io.pfaulabs.kotachi.semantic.Ref
import io.pfaulabs.kotachi.semantic.RefKind

/**
 * A constructor property that production code fills in and never reads: the value is computed, passed along and
 * lost. `unwired-code` keeps such properties alive with their data class, and `write-only-state` looks at `var`s.
 */
internal object UnreadProperty : Rule {
    override val meta = RuleMeta(
        name = "unread-property",
        category = "State",
        profile = Profile.EXPERIMENTAL,
        severity = Severity.WARNING,
        summary = "Constructor properties that production code fills in but never reads.",
        fix = "read the value where it was meant to matter, or remove the property and stop computing it",
    )

    private const val MAX_SHOWN = 3
    private val OWNER_KINDS = setOf(DeclKind.CLASS, DeclKind.ENUM_CLASS)
    private val FIXED_FLAGS = setOf("value", "inline", "expect", "actual", "external")

    override fun check(program: Program): List<Finding> {
        val findings = ArrayList<Finding>()
        for (decl in program.decls.values) {
            val owner = program.parentOf(decl) ?: continue
            if (!isCandidate(program, decl, owner)) {
                continue
            }

            val constructions = program.incoming[owner.key].orEmpty().filter { constructs(owner, it) }
            if (constructions.none { program.isLiveRef(it) }) {
                continue
            }

            val reads = program.reads(decl)
            if (reads.none { program.isLiveRef(it) }) {
                findings += finding(program, decl, owner, constructions.filter { !program.isTestRef(it) }, reads)
            }
        }

        return findings
    }

    private fun constructs(owner: Decl, ref: Ref): Boolean =
        ref.kind == RefKind.CALL || (owner.kind == DeclKind.ENUM_CLASS && ref.kind != RefKind.IMPORT)

    private fun isCandidate(program: Program, decl: Decl, owner: Decl): Boolean {
        val visible = !decl.isPrivate && !decl.isOverride
        if (!decl.isCtorProperty || !visible || owner.kind !in OWNER_KINDS) {
            return false
        }

        // Properties of plain classes are dead code to `unwired-code`; a value class is its property.
        val reportedElsewhere = decl.key in program.unwiredRoots.plainCtorProperties
        if (reportedElsewhere || owner.flags.any { it in FIXED_FLAGS } || owner.key !in program.productionLive) {
            return false
        }

        if (!program.isProduction(decl) || program.isOutsideApi(decl) || program.isJavaPropertyReferenced(decl)) {
            return false
        }

        return program.overriders[decl.key].orEmpty().isEmpty() &&
            owner.key !in program.wholeValueTypes &&
            !program.hasFrameworkAnnotation(decl)
    }

    private fun finding(
        program: Program,
        decl: Decl,
        owner: Decl,
        constructions: List<Ref>,
        reads: List<Ref>,
    ): Finding {
        val name = program.displayName(decl)
        val built = plural(constructions.size, "production reference")
        val readers = when {
            reads.isEmpty() -> "nothing reads `$name` by name, tests included"
            reads.all { program.isTestRef(it) } -> "only tests read `$name`: ${listedRefs(reads)}"
            else -> "only tests and dead code read `$name`: ${listedRefs(reads)}"
        }
        return Finding(
            rule = meta,
            key = decl.key,
            message = if (isFilledIn(decl, owner, constructions)) {
                "production code fills in `$name` but never reads it"
            } else {
                "production code never sets or reads `$name`, which always keeps its default"
            },
            pos = decl.pos,
            evidence = listOf(
                "`${owner.name}` is built by $built: ${listedRefs(constructions)}",
                readers,
                "production code does not log, serialize or compare values of the class, or use them as keys",
            ),
            fix = "read `${decl.name}` where it was meant to matter, or remove it and the code that computes it",
            legitIf = "something kotachi cannot see reads it (reflection, a template, another build); " +
                "then say so with `// kotachi-ignore[unread-property]: <who reads it>`",
        )
    }

    /** True unless every construction leaves [decl] at its default; a use whose arguments are unknown counts as one. */
    private fun isFilledIn(decl: Decl, owner: Decl, constructions: List<Ref>): Boolean {
        val index = owner.params.indexOfFirst { it.name == decl.name }
        val hasDefault = owner.params.getOrNull(index)?.hasDefault == true
        return !hasDefault || constructions.any { (val kind, val args) ->
            kind != RefKind.CALL || args.any { it.param == index }
        }
    }

    private fun listedRefs(refs: List<Ref>): String =
        listed(refs.map { it.pos }.sorted().map { it.toString() }, MAX_SHOWN)
}
