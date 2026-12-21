package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.semantic.BoundMethodArg
import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import io.pfaulabs.kotachi.semantic.RefKind
import java.util.TreeMap
import java.util.TreeSet

/**
 * Flags constructors where two or more function-typed parameters always receive bound members or
 * single-collaborator lambdas of the same collaborator instance or `object` at every production call site.
 */
internal object InjectedMethods : Rule {
    override val meta = RuleMeta(
        name = "injected-methods",
        category = "Hollow layers",
        profile = Profile.EXPERIMENTAL,
        severity = Severity.WARNING,
        summary = "Constructor injecting multiple methods of the same collaborator as separate function parameters",
        fix = "inject the collaborator directly (or a narrow interface across module boundaries) " +
            "instead of passing its methods as separate function parameters",
    )

    private val EXCLUDED_CLASS_FLAGS = setOf("data", "value", "inline", "sealed", "expect", "actual", "external")

    private class ReceiverGroup(
        val receiverTypeFq: String,
        val paramIndices: MutableList<Int> = ArrayList(),
        val methodNames: MutableSet<String> = TreeSet(),
    )

    override fun check(program: Program): List<Finding> {
        val findings = ArrayList<Finding>()
        for (decl in program.decls.values) {
            if (!isEligibleClass(program, decl)) {
                continue
            }

            val prodCalls = collectProductionCalls(program, decl.key)
            if (prodCalls.isEmpty()) {
                continue
            }

            for (group in findBoundReceiverGroups(prodCalls)) {
                findings += buildFinding(program, decl, group, prodCalls.size)
            }
        }

        return findings
    }

    private fun isEligibleClass(program: Program, decl: Decl): Boolean {
        if (decl.kind != DeclKind.CLASS || !program.isProduction(decl)) {
            return false
        }

        if (decl.isAbstract || decl.flags.any { it in EXCLUDED_CLASS_FLAGS }) {
            return false
        }

        val javaVisible = !decl.isPrivate && decl.name in program.javaIdentifiersFor(decl.unit)
        if (program.isOutsideApi(decl) || program.isBytecodeReferenced(decl) || javaVisible) {
            return false
        }

        if (decl.params.count { it.isFunctional } < 2 || !hasOwnBehavior(program, decl)) {
            return false
        }

        return program.incoming[decl.key].orEmpty().none { it.kind == RefKind.CALLABLE_REF }
    }

    private fun hasOwnBehavior(program: Program, decl: Decl): Boolean {
        val hasMethods = program.children[decl.key].orEmpty().any { childKey ->
            program.decls[childKey]?.kind == DeclKind.FUN
        }
        if (hasMethods) {
            return true
        }

        return program.outgoing[decl.key].orEmpty().any { it.kind == RefKind.CALL }
    }

    private fun collectProductionCalls(program: Program, classKey: String): List<Map<Int, BoundMethodArg>> {
        val calls = program.incoming[classKey].orEmpty()
        val prodCalls = ArrayList<Map<Int, BoundMethodArg>>()
        for (ref in calls) {
            if (ref.kind != RefKind.CALL || program.isTestRef(ref) || "generated" in ref.flags) {
                continue
            }

            if (ref.boundMethodArgs.size < 2) {
                return emptyList()
            }

            val byParam = TreeMap<Int, BoundMethodArg>()
            for (arg in ref.boundMethodArgs) {
                byParam[arg.param] = arg
            }

            prodCalls += byParam
        }

        return prodCalls
    }

    private fun findBoundReceiverGroups(prodCalls: List<Map<Int, BoundMethodArg>>): List<ReceiverGroup> {
        val bySignature = TreeMap<String, ReceiverGroup>()
        for ([paramIdx, baseArg] in prodCalls.first()) {
            val (signature, methods) = matchParamAcrossCalls(paramIdx, baseArg, prodCalls) ?: continue
            val group = bySignature.getOrPut(signature) { ReceiverGroup(baseArg.receiverTypeFq) }
            group.paramIndices += paramIdx
            group.methodNames += methods
        }

        return bySignature.values.filter { it.paramIndices.size >= 2 && it.methodNames.size >= 2 }
    }

    private data class ParamMatch(val signature: String, val methods: Set<String>)

    private fun matchParamAcrossCalls(
        paramIdx: Int,
        baseArg: BoundMethodArg,
        prodCalls: List<Map<Int, BoundMethodArg>>,
    ): ParamMatch? {
        val receiverTypeFq = baseArg.receiverTypeFq
        val signature = StringBuilder(receiverTypeFq)
        val methods = TreeSet<String>()
        for (call in prodCalls) {
            (val receiverKey, val argTypeFq = receiverTypeFq, val methodName) = call[paramIdx] ?: return null
            if (argTypeFq != receiverTypeFq) {
                return null
            }

            signature.append('\u0000').append(receiverKey)
            methods += methodName
        }

        return ParamMatch(signature.toString(), methods)
    }

    private fun buildFinding(program: Program, decl: Decl, group: ReceiverGroup, callSiteCount: Int): Finding {
        val paramNames = group.paramIndices.map { idx -> decl.params[idx].name }
        val formattedParams = paramNames.joinToString(", ") { "`$it`" }
        val formattedMethods = group.methodNames.joinToString(", ") { "`$it`" }
        val simpleCollab = group.receiverTypeFq.substringAfterLast('.')
        val collabDecls = program.declsByFqName[group.receiverTypeFq].orEmpty()
            .filter { it.isType && !program.isGenerated(it) }
        val accessible = collabDecls.isEmpty() || collabDecls.any { isUnitAccessible(program, decl.unit, it.unit) }
        val projectPath = program.units[decl.unit]?.projectPath ?: decl.unit
        val fix = if (accessible) {
            "inject `$simpleCollab` directly into `${decl.name}` instead of passing " +
                "$formattedParams as separate function parameters"
        } else {
            "extract a narrow interface in `$projectPath`, implement it on `$simpleCollab`, " +
                "and inject it instead of passing $formattedParams as separate function parameters"
        }
        val key = "${decl.key}::${group.receiverTypeFq}::${paramNames.joinToString(",")}"
        val sites = plural(callSiteCount, "production call site")
        return Finding(
            rule = meta,
            key = key,
            message = "constructor `${decl.name}` injects ${paramNames.size} methods of " +
                "`${group.receiverTypeFq}` as separate function parameters ($formattedParams)",
            pos = decl.pos,
            evidence = listOf(
                "parameters $formattedParams receive methods of the same " +
                    "`${group.receiverTypeFq}` instance at all $sites",
                "bound methods: $formattedMethods",
            ),
            fix = fix,
            legitIf = "these function parameters represent independent behaviors that vary across callers — " +
                "suppress with `${meta.suppression}`",
        )
    }
}

private fun isUnitAccessible(program: Program, fromUnitId: String, targetUnitId: String): Boolean {
    if (fromUnitId == targetUnitId) {
        return true
    }

    val seen = TreeSet<String>()
    val queue = ArrayDeque(program.units[fromUnitId]?.dependencies.orEmpty())
    while (queue.isNotEmpty()) {
        val dep = queue.removeFirst()
        if (dep == targetUnitId) {
            return true
        }

        if (seen.add(dep)) {
            queue.addAll(program.units[dep]?.dependencies.orEmpty())
        }
    }

    return false
}
