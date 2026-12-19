package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.semantic.BoundMethodArg
import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import io.pfaulabs.kotachi.semantic.RefKind
import io.pfaulabs.kotachi.semantic.UnitFacts
import java.util.TreeMap
import java.util.TreeSet

/**
 * Flags constructors where two or more function-typed parameters always receive bound instance methods
 * (or pure forwarding lambdas) of the same collaborator instance at every production call site.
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

    private data class ReceiverGroup(
        val receiverTypeFq: String,
        val paramIndices: List<Int>,
        val methodNames: Set<String>,
    )

    override fun check(program: Program): List<Finding> {
        val findings = ArrayList<Finding>()
        var unitTransDeps: Map<String, Set<String>>? = null

        for (decl in program.decls.values) {
            if (!isEligibleClass(program, decl)) {
                continue
            }

            val prodCalls = collectProductionCalls(program, decl.key)
            if (prodCalls.isEmpty()) {
                continue
            }

            val groups = findBoundReceiverGroups(decl, prodCalls)
            if (groups.isEmpty()) {
                continue
            }

            val deps = unitTransDeps ?: computeUnitTransDeps(program.facts.units).also { unitTransDeps = it }
            for (group in groups) {
                findings += buildFinding(program, decl, group, prodCalls.size, deps)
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

        if (decl.params.count { it.isFunctional } < 2) {
            return false
        }

        return program.incoming[decl.key].orEmpty().none { it.kind == RefKind.CALLABLE_REF && program.isUse(it) }
    }

    private fun collectProductionCalls(program: Program, classKey: String): List<Map<Int, BoundMethodArg>> {
        val calls = program.incoming[classKey].orEmpty()
        val prodCalls = ArrayList<Map<Int, BoundMethodArg>>()
        for (ref in calls) {
            if (ref.kind != RefKind.CALL || !program.isUse(ref)) {
                continue
            }

            if (program.isTestRef(ref) || "generated" in ref.flags) {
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

    private fun findBoundReceiverGroups(decl: Decl, prodCalls: List<Map<Int, BoundMethodArg>>): List<ReceiverGroup> {
        val first = prodCalls.first()
        val bySignature = TreeMap<String, MutableList<Int>>()
        val typeBySignature = TreeMap<String, String>()
        val methodsByParam = TreeMap<Int, Set<String>>()

        for ((paramIdx, baseArg) in first) {
            val match = matchParamAcrossCalls(decl, paramIdx, baseArg, prodCalls) ?: continue
            bySignature.getOrPut(match.signature) { ArrayList() } += paramIdx
            typeBySignature[match.signature] = baseArg.receiverTypeFq
            methodsByParam[paramIdx] = match.methods
        }

        return bySignature.entries.mapNotNull { (sig, indices) ->
            if (indices.size < 2) {
                return@mapNotNull null
            }

            val methods = TreeSet<String>()
            for (idx in indices) {
                methods += methodsByParam[idx].orEmpty()
            }

            val typeFq = typeBySignature[sig] ?: return@mapNotNull null
            ReceiverGroup(typeFq, indices, methods)
        }
    }

    private data class ParamMatch(val signature: String, val methods: Set<String>)

    private fun matchParamAcrossCalls(
        decl: Decl,
        paramIdx: Int,
        baseArg: BoundMethodArg,
        prodCalls: List<Map<Int, BoundMethodArg>>,
    ): ParamMatch? {
        if (paramIdx !in decl.params.indices || !decl.params[paramIdx].isFunctional) {
            return null
        }

        val receiverTypeFq = baseArg.receiverTypeFq
        if (isFunctionalReceiverType(receiverTypeFq)) {
            return null
        }

        val signature = StringBuilder(receiverTypeFq)
        val methods = TreeSet<String>()
        for (call in prodCalls) {
            val arg = call[paramIdx] ?: return null
            if (arg.receiverTypeFq != receiverTypeFq) {
                return null
            }

            signature.append('\u0000').append(arg.receiverKey)
            methods += arg.methodName
        }

        return ParamMatch(signature.toString(), methods)
    }

    private fun buildFinding(
        program: Program,
        decl: Decl,
        group: ReceiverGroup,
        callSiteCount: Int,
        unitTransDeps: Map<String, Set<String>>,
    ): Finding {
        val paramNames = group.paramIndices.map { idx -> decl.params[idx].name }
        val formattedParams = paramNames.joinToString(", ") { "`$it`" }
        val formattedMethods = group.methodNames.joinToString(", ") { "`$it`" }
        val simpleCollab = group.receiverTypeFq.substringAfterLast('.')
        val collabDecls = program.declsByFqName[group.receiverTypeFq].orEmpty()
            .filter { it.isType && !program.isGenerated(it) }
        val accessible = collabDecls.isEmpty() ||
            collabDecls.any { isUnitAccessible(decl.unit, it.unit, unitTransDeps) }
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

private fun isFunctionalReceiverType(fqName: String): Boolean = fqName.startsWith("kotlin.Function") ||
    fqName.startsWith("kotlin.coroutines.SuspendFunction") ||
    fqName.startsWith("kotlin.reflect.KFunction") ||
    fqName.startsWith("java.util.function.")

private fun computeUnitTransDeps(units: List<UnitFacts>): Map<String, Set<String>> {
    val direct = TreeMap<String, List<String>>()
    for (unit in units) {
        direct[unit.id] = unit.dependencies
    }

    val trans = TreeMap<String, Set<String>>()
    for (unit in units) {
        val reachable = TreeSet<String>()
        val queue = ArrayDeque(unit.dependencies)
        while (queue.isNotEmpty()) {
            val dep = queue.removeFirst()
            if (reachable.add(dep)) {
                queue.addAll(direct[dep].orEmpty())
            }
        }

        trans[unit.id] = reachable
    }

    return trans
}

private fun isUnitAccessible(
    fromUnitId: String,
    targetUnitId: String,
    unitTransDeps: Map<String, Set<String>>,
): Boolean = fromUnitId == targetUnitId || targetUnitId in unitTransDeps[fromUnitId].orEmpty()
