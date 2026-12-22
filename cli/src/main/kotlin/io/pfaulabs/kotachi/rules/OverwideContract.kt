package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import io.pfaulabs.kotachi.semantic.RECEIVER_ARG
import io.pfaulabs.kotachi.semantic.Ref
import java.util.TreeSet

/**
 * A nullable parameter (`T?`) that no call in the whole program, tests included, ever passes
 * `null` or a nullable value to: the contract admits a case that never happens, and every
 * `?.`/`?:`/null check on it inside the function is dead. The same goes for a nullable extension
 * receiver and for the constructor parameters of a final class.
 */
internal object OverwideContract : Rule {
    override val meta = RuleMeta(
        name = "overwide-contract",
        category = "Overwide interfaces",
        profile = Profile.SLOP,
        severity = Severity.ERROR,
        summary = "Nullable parameters (`T?`) of internal functions " +
            "that no call, tests included, passes null or a nullable value to.",
        fix = "make the parameter non-nullable and delete the null handling inside the function",
    )

    private const val MAX_SHOWN_CALLS = 4

    private val KOTLIN_PACKAGES = Regex("""\bkotlin\.(collections\.)?(?=[A-Z])""")

    private class Candidate(val decl: Decl, val calls: List<Ref>, val slots: List<Int>)

    private data class SlotKey(val declKey: String, val slot: Int) : Comparable<SlotKey> {
        override fun compareTo(other: SlotKey): Int = compareValuesBy(this, other, { it.declKey }, { it.slot })
    }

    override fun check(program: Program): List<Finding> {
        val candidates = collectCandidates(program)
        val overwide = propagateOverwide(candidates)
        return candidates.flatMap { candidate ->
            candidate.slots
                .filter { SlotKey(candidate.decl.key, it) in overwide }
                .map { finding(program, candidate.decl, it, candidate.calls) }
        }
    }

    private fun collectCandidates(program: Program): List<Candidate> {
        val candidates = ArrayList<Candidate>()
        for (decl in program.decls.values) {
            if (!isCandidate(program, decl)) {
                continue
            }

            val calls = program.allCalls(decl) ?: continue
            if (calls.none { !program.isTestRef(it) }) {
                continue
            }

            val nullableSlots = slots(program, decl)
            if (nullableSlots.isNotEmpty()) {
                candidates += Candidate(decl, calls, nullableSlots)
            }
        }

        return candidates
    }

    // A parameter that only forwards one already found overwide is non-null once that one is fixed,
    // so the function holding the null handling is found too: repeat until nothing changes.
    private fun propagateOverwide(candidates: List<Candidate>): Set<SlotKey> {
        val overwide = TreeSet<SlotKey>()
        do {
            val before = overwide.size
            for (candidate in candidates) {
                for (slot in candidate.slots) {
                    val key = SlotKey(candidate.decl.key, slot)
                    if (key !in overwide && neverPassedNull(candidate.calls, slot, overwide)) {
                        overwide += key
                    }
                }
            }
        } while (overwide.size > before)

        return overwide
    }

    /** Nullable parameters, by index, and [RECEIVER_ARG] for a nullable extension receiver. */
    private fun slots(program: Program, decl: Decl): List<Int> {
        val params = decl.params.withIndex().filter { [_, param] ->
            param.nullable && !param.isVararg && !isMutableProperty(program, decl, param.name)
        }

        return params.map { it.index } + listOfNotNull(RECEIVER_ARG.takeIf { decl.receiver?.nullable == true })
    }

    /** A `var` constructor property may be set to null after construction. */
    private fun isMutableProperty(program: Program, decl: Decl, name: String): Boolean =
        program.childDecls(decl.key).any { it.name == name && it.isCtorProperty && "var" in it.flags }

    private fun neverPassedNull(calls: List<Ref>, slot: Int, overwide: Set<SlotKey>): Boolean {
        val passed = calls.map { call -> call.args.filter { it.param == slot } }
        // A call that leaves out the parameter uses its default, which may be null.
        return passed.none { it.isEmpty() } && calls.zip(passed).all { [call, args] ->
            val from = call.from
            args.none { (val nullable, val nullLiteral, val forwards) ->
                val forwardedOverwide = from != null && forwards != null && SlotKey(from, forwards) in overwide
                nullLiteral || (nullable && !forwardedOverwide)
            }
        }
    }

    private fun isCandidate(program: Program, decl: Decl): Boolean {
        val function = decl.kind == DeclKind.FUN
        val construction = decl.kind == DeclKind.CLASS && decl.modality == "final" && "data" !in decl.flags
        if (!function && !construction) {
            return false
        }

        if (decl.params.none { it.nullable } && decl.receiver?.nullable != true) {
            return false
        }

        return program.ownsSignature(decl)
    }

    private fun finding(program: Program, decl: Decl, slot: Int, calls: List<Ref>): Finding {
        (val paramName = name, val rawType = type, val pos, val typePos) = if (slot == RECEIVER_ARG) {
            checkNotNull(decl.receiver)
        } else {
            decl.params[slot]
        }
        val name = program.displayName(decl)
        val type = rawType.replace(KOTLIN_PACKAGES, "")
        val production = calls.count { !program.isTestRef(it) }
        val tests = calls.size - production
        val shown = listed(calls.sortedBy { it.pos }.map { it.pos.toString() }, MAX_SHOWN_CALLS)
        val counted = buildString {
            append(plural(production, "production call"))
            if (tests > 0) {
                append(" and ${plural(tests, "test call")}")
            }
        }
        val [subject, change] = if (slot == RECEIVER_ARG) {
            "the receiver" to "change the receiver `$type` to `${type.removeSuffix("?")}`"
        } else {
            "`$paramName`" to "change `$paramName: $type` to `$paramName: ${type.removeSuffix("?")}`"
        }
        val closed = if (decl.kind == DeclKind.CLASS) {
            "`$name` is final, not a data class, has one constructor, is not handed to a call as a type, " +
                "and is not public API of a published module"
        } else {
            "`$name` is not overridable, not passed around as a value, and not public API of a published module"
        }
        return Finding(
            rule = meta,
            key = "${decl.key}#$paramName",
            message = "$subject of `$name` admits `null`, but no call passes it",
            pos = pos,
            evidence = listOf("$counted pass a value whose type rules out `null`: $shown", closed),
            fix = "$change and delete the null handling of ${if (slot == RECEIVER_ARG) "`this`" else subject} " +
                "in `$name`",
            legitIf = "callers kotachi cannot see (Java, reflection, another build) pass null; " +
                "then say so with `// kotachi-ignore[overwide-contract]: <who passes null>`",
            autofix = Autofix.NonNull(decl.key, slot).takeIf { typePos != null },
        )
    }
}
