package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import java.util.TreeMap
import java.util.TreeSet

/**
 * Functions in different files with the same signature and body once locals are renamed and every other name is
 * replaced by the declaration it resolves to: not similar text, the same behavior written twice.
 */
internal object SemanticClone : Rule {
    override val meta = RuleMeta(
        name = "semantic-clone",
        category = "Duplication",
        profile = Profile.SLOP,
        severity = Severity.WARNING,
        summary = "Functions in different files whose bodies do exactly the same, name for resolved name.",
        fix = "keep one copy where both callers can see it and call it from the other place",
    )

    /** Shorter functions coincide by chance, or cost less than sharing them. */
    private const val MIN_TOKENS = 50
    private val FIXED_FLAGS = setOf("override", "expect", "actual", "external", "main")

    /** The copy to keep: the one most code can see already, then the first. */
    private val CANONICAL_ORDER = compareBy<Decl>(
        { listOf("public", "internal").indexOf(it.visibility).let { rank -> if (rank < 0) 2 else rank } },
        { it.pos },
    )

    override fun check(program: Program): List<Finding> {
        val groups = TreeMap<String, ArrayList<Decl>>()
        for (decl in program.decls.values) {
            decl.body?.takeIf { isCandidate(program, decl) }?.let { groups.getOrPut(it.hash) { ArrayList() } += decl }
        }

        return groups.values.flatMap { copies(program, it.sortedWith(CANONICAL_ORDER)) }
    }

    private fun isCandidate(program: Program, decl: Decl): Boolean = decl.kind == DeclKind.FUN &&
        (decl.body?.tokens ?: 0) >= MIN_TOKENS &&
        decl.flags.none { it in FIXED_FLAGS } &&
        program.isProduction(decl) &&
        decl.key in program.productionLive

    private fun copies(program: Program, group: List<Decl>): List<Finding> {
        val kept = ArrayList<Decl>()
        val findings = ArrayList<Finding>()
        for (decl in group) {
            val original = kept.firstOrNull { canShare(program, it, decl) }
            when {
                original == null -> kept += decl

                // Users of a published module call the copy too: it has to stay.
                !program.isOutsideApi(decl) -> findings += finding(program, original, decl)
            }
        }

        return findings
    }

    /** One of the two modules sees the other. Two files of one name are variants of each other (`java16`, a target). */
    private fun canShare(program: Program, a: Decl, b: Decl): Boolean {
        if (a.pos.file == b.pos.file || a.fqName == b.fqName) {
            return false
        }

        return a.unit == b.unit || sees(program, a.unit, b.unit) || sees(program, b.unit, a.unit)
    }

    private fun sees(program: Program, from: String, to: String): Boolean {
        val seen = TreeSet<String>()
        val queue = ArrayDeque(listOf(from))
        while (queue.isNotEmpty()) {
            val unit = program.units[queue.removeFirst()] ?: continue
            for (dependency in unit.dependencies) {
                if (dependency == to) {
                    return true
                }

                if (seen.add(dependency)) {
                    queue.addLast(dependency)
                }
            }
        }

        return false
    }

    private fun finding(program: Program, original: Decl, copy: Decl): Finding {
        val name = program.displayName(copy)
        val originalName = program.displayName(original)
        val share = if (original.isPrivate) {
            "move `$originalName` to where both files can see it and call it from both"
        } else {
            "call `$originalName` instead and delete `$name`"
        }
        return Finding(
            rule = meta,
            key = copy.key,
            message = "`$name` does exactly what `$originalName` does",
            pos = copy.pos,
            evidence = listOf(
                "the same parameters and body (${copy.body?.tokens ?: 0} tokens) at ${original.pos}",
                "apart from the names of locals, every name in both resolves to the same declaration",
            ),
            fix = share,
            legitIf = "the two are meant to change independently; " +
                "then say so with `// kotachi-ignore[semantic-clone]: <why they will differ>`",
        )
    }
}
