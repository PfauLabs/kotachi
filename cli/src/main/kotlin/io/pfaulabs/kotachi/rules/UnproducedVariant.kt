package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import io.pfaulabs.kotachi.semantic.Ref
import io.pfaulabs.kotachi.semantic.RefKind

/**
 * An enum entry, class or object that production code checks for (`X ->`, `is X`, `== X`) and never produces: the
 * handling reads like supported behavior and cannot run. `unwired-code` counts the check as a use.
 */
internal object UnproducedVariant : Rule {
    override val meta = RuleMeta(
        name = "unproduced-variant",
        category = "Dead code",
        profile = Profile.SLOP,
        severity = Severity.WARNING,
        summary = "Enum entries and types that production code checks for but never produces.",
        fix = "produce the value where it was meant to come from, or remove it and the branches that handle it",
    )

    private const val MAX_SHOWN = 4
    private val CONCRETE_KINDS = setOf(DeclKind.CLASS, DeclKind.OBJECT)
    private val CONSTRUCTIONS = setOf(RefKind.CALL, RefKind.SUPERTYPE, RefKind.CALLABLE_REF)
    private val FIXED_FLAGS = setOf("expect", "actual", "external")

    override fun check(program: Program): List<Finding> {
        val findings = ArrayList<Finding>()
        for (decl in program.decls.values) {
            if (!isCandidate(program, decl)) {
                continue
            }

            val refs = program.incoming[decl.key].orEmpty().filter { program.isUse(it) }
            val checks = refs.filter { "matched" in it.flags && program.isLiveRef(it) }
            if (checks.isNotEmpty() && refs.none { program.isLiveRef(it) && produces(decl, it) }) {
                findings += finding(program, decl, checks, refs.filter { produces(decl, it) })
            }
        }

        return findings
    }

    /** A class is produced by its constructor; an object or an enum entry by any mention that is not a check. */
    private fun produces(decl: Decl, ref: Ref): Boolean =
        if (decl.kind == DeclKind.CLASS) ref.kind in CONSTRUCTIONS else "matched" !in ref.flags

    private fun isCandidate(program: Program, decl: Decl): Boolean {
        val type = producedType(program, decl) ?: return false
        val producible = !decl.isAbstract && decl.modality != "sealed" && type.flags.none { it in FIXED_FLAGS }
        return producible &&
            type.key in program.productionLive &&
            type.key !in program.materializedTypes &&
            program.isProduction(decl) &&
            !program.isOutsideApi(decl) &&
            !isNamedOutside(program, decl)
    }

    /** The type whose value [decl] is: its enum for an entry, which `entries` and `valueOf()` produce too. */
    private fun producedType(program: Program, decl: Decl): Decl? {
        if (decl.kind != DeclKind.ENUM_ENTRY) {
            return decl.takeIf { it.kind in CONCRETE_KINDS }
        }

        return program.parentOf(decl)?.takeUnless { isEnumerated(program, it) }
    }

    private fun isNamedOutside(program: Program, decl: Decl): Boolean = program.isBytecodeReferenced(decl) ||
        decl.fqName in program.resourceNames ||
        (!decl.isPrivate && decl.name in program.javaIdentifiersFor(decl.unit))

    /** `entries`, `values()` and `valueOf()` produce every entry; they resolve to the enum as generated members. */
    private fun isEnumerated(program: Program, enum: Decl): Boolean =
        program.incoming[enum.key].orEmpty().any { "generated" in it.flags && !program.isTestRef(it) }

    private fun finding(program: Program, decl: Decl, checks: List<Ref>, producers: List<Ref>): Finding {
        val name = program.displayName(decl)
        val produced = when {
            producers.isEmpty() -> "nothing produces `$name`, tests included"
            producers.all { program.isTestRef(it) } -> "only tests produce `$name`: ${listedRefs(producers)}"
            else -> "only tests and dead code produce `$name`: ${listedRefs(producers)}"
        }
        return Finding(
            rule = meta,
            key = decl.key,
            message = "production code checks for `$name` but never produces it",
            pos = decl.pos,
            evidence = listOf("${plural(checks.size, "check")} that cannot succeed: ${listedRefs(checks)}", produced),
            fix = "produce `$name` where it was meant to come from, or remove it with the branches that handle it",
            legitIf = "code kotachi cannot see produces it (reflection, a deserializer, another build); " +
                "then say so with `// kotachi-ignore[unproduced-variant]: <who produces it>`",
        )
    }

    private fun listedRefs(refs: List<Ref>): String =
        listed(refs.map { it.pos }.sorted().map { it.toString() }, MAX_SHOWN)
}
