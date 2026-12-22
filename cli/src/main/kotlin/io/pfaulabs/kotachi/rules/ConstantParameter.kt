package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import io.pfaulabs.kotachi.semantic.Pos
import io.pfaulabs.kotachi.semantic.Ref
import java.util.TreeMap

/**
 * A parameter that has the same constant value at every call in the program, tests included, while the function
 * or class branches on it: one side of the branch never runs. `overwide-contract` finds the parameter that is
 * never null; this is the one that always is, or the flag nobody turns on.
 */
internal object ConstantParameter : Rule {
    override val meta = RuleMeta(
        name = "constant-parameter",
        category = "Overwide interfaces",
        profile = Profile.SLOP,
        severity = Severity.WARNING,
        summary = "Parameters a function branches on that have the same value at every call, tests included.",
        fix = "remove the parameter and the branch that never runs, or pass the value the branch was written for",
    )

    private const val MAX_SHOWN_CALLS = 4

    private class Candidate(val decl: Decl, val calls: List<Ref>) {
        /** Parameters whose arguments the facts hold; of these, those with a `branch` are reported. */
        val slots: List<Int> = decl.params.indices.filter { index ->
            (val type, val nullable, val isVararg, val branch) = decl.params[index]
            !isVararg && (branch != null || nullable || type == "kotlin.Boolean")
        }
    }

    private data class Slot(val declKey: String, val index: Int) : Comparable<Slot> {
        override fun compareTo(other: Slot): Int = compareValuesBy(this, other, { it.declKey }, { it.index })
    }

    override fun check(program: Program): List<Finding> {
        val candidates = program.decls.values.mapNotNull { candidate(program, it) }
        val constants = findConstants(candidates)
        return candidates.flatMap { candidate ->
            candidate.slots.mapNotNull { index ->
                val branch = candidate.decl.params[index].branch
                val value = constants[Slot(candidate.decl.key, index)]
                if (branch != null && value != null) finding(program, candidate, index, value, branch) else null
            }
        }
    }

    // A parameter that only forwards one already found constant is constant too: repeat until nothing changes.
    private fun findConstants(candidates: List<Candidate>): Map<Slot, String> {
        val constants = TreeMap<Slot, String>()
        do {
            val before = constants.size
            for (candidate in candidates) {
                candidate.slots.forEach { index ->
                    val value = valueAtEveryCall(candidate, index, constants)
                    value?.let { constants.putIfAbsent(Slot(candidate.decl.key, index), it) }
                }
            }
        } while (constants.size > before)

        return constants
    }

    private fun candidate(program: Program, decl: Decl): Candidate? {
        // `copy()` passes other values to the constructor of a data class.
        val construction = decl.kind == DeclKind.CLASS && decl.modality == "final" && "data" !in decl.flags
        val callable = decl.kind == DeclKind.FUN || construction
        if (!callable || decl.params.isEmpty() || !program.ownsSignature(decl)) {
            return null
        }

        val calls = program.allCalls(decl).orEmpty()
        return if (calls.any { it.from != decl.key && program.isLiveRef(it) }) Candidate(decl, calls) else null
    }

    private fun valueAtEveryCall(candidate: Candidate, index: Int, constants: Map<Slot, String>): String? {
        // A recursive call that passes the parameter on as it is adds no value.
        val telling = candidate.calls.filterNot { (val from, val args) ->
            from == candidate.decl.key && args.any { (val param, val forwards) -> param == index && forwards == index }
        }
        val values = telling.map { (val from, val args) ->
            val arg = args.firstOrNull { it.param == index }
            val forwards = arg?.forwards
            when {
                arg == null -> candidate.decl.params[index].defaultConstant
                forwards != null && from != null -> constants[Slot(from, forwards)]
                else -> arg.constant
            }
        }

        return values.distinct().singleOrNull()
    }

    private fun finding(program: Program, candidate: Candidate, index: Int, value: String, branch: Pos): Finding {
        val decl = candidate.decl
        (val paramName = name, val pos) = decl.params[index]
        val name = program.displayName(decl)
        val shown = value.substringAfterLast('.')
        val omitted = candidate.calls.count { call -> call.args.none { it.param == index } }
        val how = when (omitted) {
            0 -> "all pass `$shown`"
            candidate.calls.size -> "all leave it at its default, `$shown`"
            else -> "all pass `$shown` or leave it at that default"
        }
        val tests = candidate.calls.count { program.isTestRef(it) }
        val counted = plural(candidate.calls.size - tests, "production call") +
            if (tests > 0) " and ${plural(tests, "test call")}" else ""
        val positions = listed(candidate.calls.map { it.pos }.sorted().map { it.toString() }, MAX_SHOWN_CALLS)
        return Finding(
            rule = meta,
            key = "${decl.key}#$paramName",
            message = "`$paramName` of `$name` is `$shown` at every call",
            pos = pos,
            evidence = listOf(
                "$counted, $how: $positions",
                "`$name` branches on it at $branch, so the other side never runs",
            ),
            fix = "remove `$paramName` and the branch for any other value, " +
                "or pass the value that branch was written for",
            legitIf = "callers kotachi cannot see (Java, reflection, another build) pass another value; " +
                "then say so with `// kotachi-ignore[constant-parameter]: <who passes it>`",
        )
    }
}
