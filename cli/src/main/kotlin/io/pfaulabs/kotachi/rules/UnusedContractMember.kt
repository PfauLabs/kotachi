package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import java.util.TreeMap

/**
 * A member that implementations of a project interface have to provide and that no code, tests included, uses
 * through the interface. `unwired-code` keeps it alive with the overrides of live implementations.
 */
internal object UnusedContractMember : Rule {
    override val meta = RuleMeta(
        name = "unused-contract-member",
        category = "Overwide interfaces",
        profile = Profile.EXPERIMENTAL,
        severity = Severity.WARNING,
        summary = "Interface members that are implemented but never used through the interface.",
        fix = "remove the member from the interface, and from the implementations that nothing calls directly",
    )

    private val MEMBER_KINDS = setOf(DeclKind.FUN, DeclKind.PROPERTY)
    private val FIXED_FLAGS = setOf("override", "expect", "actual", "operator")

    private class Unused(val decl: Decl, val implementations: List<Decl>)

    override fun check(program: Program): List<Finding> {
        val unusedByContract = TreeMap<String, ArrayList<Unused>>()
        for (decl in program.decls.values) {
            val contract = program.parentOf(decl) ?: continue
            if (!isCandidate(program, decl, contract)) {
                continue
            }

            val implementations = program.overriders[decl.key].orEmpty().mapNotNull { program.decls[it] }
            val used = program.incoming[decl.key].orEmpty().any { program.isUse(it) }
            if (!used && staysAlive(program, decl, implementations)) {
                unusedByContract.getOrPut(contract.key) { ArrayList() } += Unused(decl, implementations)
            }
        }

        return unusedByContract.flatMap { [key, unused] ->
            val contract = program.decls.getValue(key)
            val members = program.childDecls(key).count { it.kind in MEMBER_KINDS }
            if (unused.size == members && members > 1 && contract.supertypes.isEmpty()) {
                listOf(contractFinding(program, contract, unused))
            } else {
                unused.map { finding(program, it.decl, contract, it.implementations) }
            }
        }
    }

    /**
     * A production class has to implement [decl], and `unwired-code` does not report it: either an override in live
     * code keeps it alive, or the override of a test double does.
     */
    private fun staysAlive(program: Program, decl: Decl, implementations: List<Decl>): Boolean {
        val [doubles, production] = implementations.partition { program.isTest(it) }
        val implemented = production.any { !program.isGenerated(it) && it.parent in program.productionLive }
        return implemented && (decl.key in program.productionLive || doubles.isNotEmpty())
    }

    private fun isCandidate(program: Program, decl: Decl, contract: Decl): Boolean {
        if (contract.kind != DeclKind.INTERFACE || decl.kind !in MEMBER_KINDS || decl.flags.any { it in FIXED_FLAGS }) {
            return false
        }

        if (!program.isProduction(decl) || program.isOutsideApi(decl) || contract.key !in program.productionLive) {
            return false
        }

        if (program.isBytecodeReferenced(decl) || program.isJavaPropertyReferenced(decl)) {
            return false
        }

        val framework = listOf(decl, contract).any { program.hasFrameworkAnnotation(it) }
        // Subtypes of a sealed interface are told apart by `when`, and share its members for uniformity.
        val plain = "fun-interface" !in contract.flags && contract.modality != "sealed"
        return !framework && plain && !program.hasProxyTypeAnnotation(contract)
    }

    /** No member is used through [contract]: one finding for the interface instead of one for each member. */
    private fun contractFinding(program: Program, contract: Decl, unused: List<Unused>): Finding {
        val owners = unused.flatMap { it.implementations }.map { ownerName(program, it) }.distinct().sorted()
        return Finding(
            rule = meta,
            key = contract.key,
            message = "nothing uses any member of `${contract.name}` through `${contract.name}`",
            pos = contract.pos,
            evidence = listOf(
                "its ${plural(unused.size, "member")}: ${listed(unused.map { it.decl.name })}",
                "implemented by ${listed(owners)}; no code, tests included, uses a member through `${contract.name}`",
            ),
            fix = "delete `${contract.name}` and use the implementation as the type where something names it",
            legitIf = "code kotachi cannot see uses it (reflection, a proxy, another build); " +
                "then say so with `// kotachi-ignore[unused-contract-member]: <who uses it>`",
        )
    }

    private fun ownerName(program: Program, member: Decl): String = program.parentOf(member)?.name ?: member.name

    private fun finding(program: Program, decl: Decl, contract: Decl, implementations: List<Decl>): Finding {
        val name = program.displayName(decl)
        val owners = implementations.map { ownerName(program, it) }.distinct().sorted()
        val direct = implementations.flatMap { program.incoming[it.key].orEmpty() }.filter { program.isUse(it) }
        val [evidence, fix] = if (direct.isEmpty()) {
            "nothing uses the implementations directly either" to "delete `$name` and its implementations"
        } else {
            val first = direct.minOf { it.pos }
            "${plural(direct.size, "use", "go")} to an implementation directly, first at $first" to
                "remove `${decl.name}` from `${contract.name}` and drop `override` where it is still used"
        }
        return Finding(
            rule = meta,
            key = decl.key,
            message = "nothing uses `$name` through `${contract.name}`",
            pos = decl.pos,
            evidence = listOf(
                "implemented by ${listed(owners)}; no code, tests included, uses it through `${contract.name}`",
                evidence,
            ),
            fix = fix,
            legitIf = "code kotachi cannot see uses it (reflection, a proxy, another build); " +
                "then say so with `// kotachi-ignore[unused-contract-member]: <who uses it>`",
        )
    }
}
