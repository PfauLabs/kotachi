package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.clones.Cluster
import io.pfaulabs.kotachi.clones.Difference
import io.pfaulabs.kotachi.clones.Family
import io.pfaulabs.kotachi.clones.Need
import io.pfaulabs.kotachi.clones.Node
import io.pfaulabs.kotachi.clones.Place
import io.pfaulabs.kotachi.clones.Repeat
import io.pfaulabs.kotachi.clones.Tree
import io.pfaulabs.kotachi.clones.byFunctions
import io.pfaulabs.kotachi.clones.canExtendOne
import io.pfaulabs.kotachi.clones.candidates
import io.pfaulabs.kotachi.clones.differenceOf
import io.pfaulabs.kotachi.clones.findBlocks
import io.pfaulabs.kotachi.clones.findFamilies
import io.pfaulabs.kotachi.clones.findRepeat
import io.pfaulabs.kotachi.clones.isGuard
import io.pfaulabs.kotachi.clones.isUseful
import io.pfaulabs.kotachi.clones.params
import io.pfaulabs.kotachi.clones.setState
import io.pfaulabs.kotachi.clones.short
import io.pfaulabs.kotachi.semantic.CodeKind
import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import io.pfaulabs.kotachi.semantic.Pos
import java.util.TreeMap
import java.util.TreeSet

/** Code that was copied and then changed: look-alike functions, rewritten helpers and blocks that functions share. */
internal object RepeatedLogic : Rule {
    override val meta = RuleMeta(
        name = "repeated-logic",
        category = "Duplication",
        profile = Profile.EXPERIMENTAL,
        severity = Severity.WARNING,
        summary = "Functions that are the same but for a few places, and blocks or whole functions written out again.",
        fix = "write the shared code once, with a parameter for each difference, and call it from each place",
    )

    /** The expressions of a helper that is worth a call, and how many of them do something. */
    private const val MIN_NEAR = 6
    private const val MIN_NEAR_LOGIC = 2
    private const val MIN_FAR = 9
    private const val MIN_FAR_LOGIC = 3

    /** What a call has to save, for each argument and for the call itself. */
    private const val PER_ARGUMENT = 2
    private const val PER_CALL = 3
    private const val MIN_IN_OTHER_MODULE = 30

    override fun check(program: Program): List<Finding> {
        val code = program.sharedCode
        // One function speaks for its exact copies, which `semantic-clone` reports.
        val copies = SemanticClone.copies(program).mapTo(TreeSet()) { it.second }
        val trees = code.withoutCopies.filter { it !in copies }
        val pairs = candidates(trees).filter { [a, b] -> code.canShare(listOf(a, b)) }
        val repeats = repeats(program, pairs)
        val explained = repeats.filter { it.host.root.size <= it.size * 2 }.mapTo(TreeSet()) { it.host }
        val rest = pairs.filter { [a, b] ->
            a !in explained && b !in explained && repeats.none { setOf(it.host, it.helper) == setOf(a, b) }
        }
        val families = findFamilies(rest, code::canShare)
            .filter { it.isUseful && isWorthAPlace(program, it.trees, it.shared) }
            .filterNot { setState(it.center.statements, it.differences) }
        val inFamilies = families.flatMapTo(TreeSet()) { family -> family.others.map { it.tree } }
        val apart = rest.filter { [a, b] -> a !in inFamilies && b !in inFamilies }
        val blocks = findBlocks(apart + trees.map { it to it }, code::canShare)
            .filter { cluster ->
                cluster.isUseful && isWorthAPlace(program, cluster.places.map { it.tree }, cluster.best.shared.size) &&
                    !setState(cluster.best.a.statements, cluster.differences)
            }
        return buildList {
            repeats.groupBy { it.helper }.values.mapTo(this) { ofRepeats(program, it) }
            // What two classes share is one thing to do, however many functions it is.
            families.groupBy { ownersOf(it) ?: it }.values
                .mapTo(this) { if (it.size == 1) ofFamily(program, it.single()) else ofClasses(program, it) }
            blocks.byFunctions().mapTo(this) { ofBlocks(program, it.first(), it.drop(1)) }
        }
    }

    private fun repeats(program: Program, pairs: List<Pair<Tree, Tree>>): List<Repeat> {
        val hosts = TreeSet<Tree>()
        val helpers = TreeSet<Tree>()
        val places = TreeMap<Tree, ArrayList<Place>>()
        return pairs.mapNotNull { [a, b] ->
            listOf(a to b, b to a).firstNotNullOfOrNull { [host, helper] ->
                val isKnown = helper in hosts || (host in helpers && host.root.size <= helper.root.size)
                val repeat = if (isKnown || !canCall(program, host, helper)) null else findRepeat(host, helper)
                repeat?.takeIf { isWorthIt(it) && places.getOrPut(host) { ArrayList() }.none(it.place::isSame) }?.also {
                    hosts += host
                    helpers += helper
                    places.getValue(host) += it.place
                }
            }
        }
    }

    /** Public code in one more module takes more than a few lines to be worth it. */
    private fun isWorthAPlace(program: Program, trees: List<Tree>, size: Int): Boolean =
        size >= MIN_IN_OTHER_MODULE || !program.modules.needsOtherModule(trees)

    /** A short helper is only worth a call when it is close by. */
    private fun isWorthIt(repeat: Repeat): Boolean {
        val isNear = repeat.host.decl.pos.file == repeat.helper.decl.pos.file
        val isEnough = if (isNear) {
            repeat.size >= MIN_NEAR && repeat.logic >= MIN_NEAR_LOGIC
        } else {
            repeat.size >= MIN_FAR && repeat.logic >= MIN_FAR_LOGIC
        }
        return isEnough && repeat.size >= repeat.arguments.size * PER_ARGUMENT + PER_CALL
    }

    /** `val names = store.list()`: each instance has a value of its own, which is none for another property. */
    private fun isOfInstance(helper: Tree): Boolean = helper.decl.kind == DeclKind.PROPERTY &&
        "custom-getter" !in helper.decl.flags && helper.nodes.any { it.kind == CodeKind.THIS }

    fun canCall(program: Program, host: Tree, helper: Tree): Boolean {
        val decl = helper.decl
        val isInside = program.ancestors(host.decl).any { it.key == decl.parent }
        val usesInstance = helper.nodes.any { it.kind == CodeKind.THIS && it.name == helper.owner?.key }
        // An extension in a class takes the class and the receiver: a call from elsewhere names only one.
        val isExtension = decl.parent != null && helper.params.any { it.name == "receiver" }
        val isReachable = if (program.needsInstance(decl)) {
            host.decl.parent == decl.parent || (usesInstance && !isExtension)
        } else {
            isInside || !isExtension
        }
        // In a class that nothing extends, a call of its own member runs that member.
        val isOwnFinal = host.decl.parent == decl.parent && program.parentOf(decl)?.modality == "final"
        val isFixed = isOwnFinal || (decl.modality == "final" && "override" !in decl.flags)
        return isReachable && isFixed && !isOfInstance(helper) && "operator" !in decl.flags &&
            decl.unit in program.modules.visible(host.decl.unit)
    }
}

private const val MAX_EVIDENCE = 8

/** The classes or objects that have the functions of [family], when each has another. */
private fun ownersOf(family: Family): List<String>? = family.trees.mapNotNull { it.decl.parent }
    .distinct().sorted().takeIf { it.size == family.trees.size }

private fun ofRepeats(program: Program, repeats: List<Repeat>): Finding {
    val first = repeats.first()
    val [host, helper] = program.namesOf(listOf(first.host.decl, first.helper.decl))
    val call = first.arguments.filterKeys { it != "this" }.map { "${it.key} = ${short(it.value)}" }
    val receiver = first.arguments["this"]?.takeIf { it != "this" }?.let { "${short(it)}." }.orEmpty()
    val owner = program.parentOf(first.helper.decl)?.takeIf { !program.needsInstance(first.helper.decl) }
    val scope = if (owner?.kind == DeclKind.COMPANION) owner.parent else owner?.key
    val isInside = program.ancestors(first.host.decl).any { it.key == owner?.key || it.key == scope }
    val isPlain = owner == null || isInside || receiver.isNotEmpty()
    val name = if (isPlain) first.helper.decl.name else program.displayName(first.helper.decl)
    val condition = when {
        !program.canReach(first.host.decl, first.helper.decl) -> " (move it to a package that both can use first)"
        !program.canName(first.host.decl, first.helper.decl) -> " (make it visible there first)"
        else -> ""
    }
    val others = if (repeats.size > 1) " and ${plural(repeats.size - 1, "more function")}" else ""
    return finding(
        key = "${first.host.decl.key}|repeat:${first.helper.decl.key}",
        pos = first.place.pos,
        message = "$host$others ${if (repeats.size > 1) "write" else "writes"} out what $helper does",
        evidence = listOf("$helper at ${first.helper.decl.pos} has the same ${first.size} expressions") +
            repeats.drop(1).map { "so does `${program.displayName(it.host.decl)}` at ${it.place.pos}" },
        fix = if (first.helper.decl.kind == DeclKind.PROPERTY) {
            "use `$receiver$name`$condition"
        } else {
            "call `$receiver$name(${call.joinToString(", ")})`$condition"
        },
    )
}

private fun ofFamily(program: Program, family: Family): Finding {
    val places = family.differences.shown
    val same = when {
        places.isEmpty() && family.differences.any { it.need == Need.MEMBER } ->
            "do the same with the members of their classes"

        places.isEmpty() -> "do the same"

        else -> "are the same code but for ${plural(places.size, "place")}"
    }
    return finding(
        key = "${family.center.decl.key}|family:${family.trees.map { it.decl.key }.sorted().take(2)}",
        pos = family.center.decl.pos,
        message = "${listed(program.namesOf(family.trees.map { it.decl }))} $same",
        evidence = listOf("they share ${family.shared} of ${family.center.root.size} expressions") +
            family.others.map { "`${program.displayName(it.tree.decl)}` at ${it.tree.decl.pos} ${differencesOf(it)}" },
        fix = "write the code once, ${home(program, family.trees.map { it.nodes }, family.differences)}" +
            "${taking(family.differences)}, and call it from each",
    )
}

/** What the reader has to know: members of another class follow from the class. */
private val List<Difference>.shown: List<String>
    get() = params.filterNot { it.isImplied }.map { differenceOf(it) }.distinct()

private fun differencesOf(member: Family.Member): String {
    val differences = member.differences.shown
    return if (differences.isEmpty()) "has the same body" else "has ${listed(differences)}"
}

/** Several functions of the same classes, for a class that all of them extend. */
private fun ofClasses(program: Program, families: List<Family>): Finding {
    val largest = families.maxBy { it.shared }
    val classes = largest.trees.mapNotNull { program.parentOf(it.decl) }.distinct()
    val names = families.map { "`${it.center.decl.name}`" }
    return finding(
        key = classes.map { it.key }.sorted().joinToString("|", prefix = "classes:"),
        pos = largest.center.decl.pos,
        message = "${listed(program.namesOf(classes))} share ${families.size} functions: ${listed(names)}",
        evidence = families.sortedByDescending { it.shared }.map { family ->
            val others = family.others.joinToString("; ") { "the one at ${it.tree.decl.pos} ${differencesOf(it)}" }
            "`${family.center.decl.name}` at ${family.center.decl.pos}, ${family.shared} expressions: $others"
        },
        fix = "write them once, ${home(
            program,
            families.flatMap { family -> family.trees.map { it.nodes } },
            families.flatMap { it.differences }.distinctBy { it.meaning },
        )}, with a parameter for each difference",
    )
}

private fun ofBlocks(program: Program, cluster: Cluster, others: List<Cluster>): Finding {
    val best = cluster.best
    val names = program.namesOf(cluster.places.map { it.tree.decl }.distinct())
    val verb = if (names.size == 1) "repeats" else "share"
    val inputs = best.shared.inputs.map { best.a.tree.localName(it.first) }.distinct()
    val takes = if (inputs.isEmpty()) "" else " that takes ${inputs.joinToString(", ") { "`$it`" }}"
    val isGuard = isGuard(best.a)
    val gives = when {
        best.outputs.isNotEmpty() ->
            " and returns ${listed(best.outputs.map { "`$it`" })}" + if (isGuard) " or null to stop" else ""

        isGuard -> " and tells whether to go on"

        best.givesResult -> " and returns the result"

        else -> ""
    }
    val pos = best.a.pos
    return finding(
        key = "${best.a.tree.decl.key}|block:${cluster.places.map { it.tree.decl.key }.distinct().sorted()}",
        pos = pos,
        message = "${listed(names)} $verb a block of ${best.shared.size} expressions",
        evidence = buildList {
            add("lines ${pos.line}-${pos.endLine} of ${pos.file}")
            (listOf(best) + cluster.others).mapTo(this) { run ->
                val differences = run.shared.differences.shown
                "the same at ${run.b.pos}" +
                    if (differences.isEmpty()) "" else ", with ${listed(differences)}"
            }
            cluster.parts.mapTo(this) { run ->
                "`${program.displayName(run.b.tree.decl)}` has ${run.shared.size} of them at ${run.b.pos}"
            }
            others.mapTo(this) { other ->
                "another block of ${other.best.shared.size}: ${other.places.joinToString(", ") { "${it.pos}" }}"
            }
        },
        fix = existing(program, cluster)
            ?: (
                "move it into a function ${home(program, cluster.places.map { it.nodes }, cluster.differences)}" +
                    "$takes$gives" + taking(cluster.differences)
                ),
    )
}

/** One of the places is all that a function does: the others can call it. */
private fun existing(program: Program, cluster: Cluster): String? {
    val whole = cluster.places.firstOrNull { it.tree.decl.kind == DeclKind.FUN && it.isWhole }?.tree
    val others = cluster.places.map { it.tree }.filter { it != whole }
    if (whole == null || others.any { !RepeatedLogic.canCall(program, it, whole) }) {
        return null
    }

    val name = "`${program.displayName(whole.decl)}`"
    val takes = cluster.differences.params
    return if (takes.isEmpty()) {
        "call $name from the other places"
    } else {
        "let $name serve the other places too${taking(takes)}, and call it there"
    }
}

private fun finding(key: String, pos: Pos, message: String, evidence: List<String>, fix: String): Finding = Finding(
    rule = RepeatedLogic.meta,
    key = key,
    message = message,
    pos = pos,
    evidence = evidence.take(MAX_EVIDENCE) +
        listOfNotNull("and ${evidence.size - MAX_EVIDENCE} more".takeIf { evidence.size > MAX_EVIDENCE }),
    fix = fix,
    legitIf = "they are alike by chance and will change for different reasons; " +
        "then say so with `// kotachi-ignore[repeated-logic]: <why they will differ>`",
)

/** A member of a companion, which needs no instance. */
private val Difference.isStatic: Boolean get() = ".Companion." in a?.name.orEmpty()

/** The classes that have to extend one for the shared [code], as it uses `this`; null when any function can hold it. */
private fun classesOf(program: Program, code: List<List<Node>>, differences: List<Difference>): List<Decl>? {
    val trees = code.map { it.first().tree }.distinct()
    val owners = trees.mapNotNull { program.parentOf(it.decl) }.distinct()
    val usesInstance = code.any { nodes -> nodes.any { it.kind == CodeKind.THIS && it.name == it.tree.owner?.key } }
    // Without members of the same names, all that the copies share of `this` is what they inherit.
    val extendOne = trees.all { it.owner?.base != null } && canExtendOne(trees)
    val isInherited = usesInstance && (extendOne || program.sharedCode.commonBase(owners) != null)
    val needsClass = differences.any { it.need == Need.MEMBER && !it.isStatic } || isInherited
    return owners.sortedBy { it.pos }.takeIf { all ->
        all.size > 1 && needsClass && all.any { it.kind == DeclKind.CLASS }
    }
}

/** Where the shared [code] goes: into a class of its own, or the one that has its members, when it uses `this`. */
private fun home(program: Program, code: List<List<Node>>, differences: List<Difference>): String {
    val nested = differences.filter { it.need == Need.CLASS }.map { "`${it.textA}`" }
    val withNested = if (nested.isEmpty()) "" else ", with one ${listed(nested)} for all"
    val members = differences.filter { it.need == Need.MEMBER }.map { "`${it.textA}`" }
    val classes = classesOf(program, code, differences)
    if (classes == null) {
        // Members of two objects by one name are two things: each caller has its own.
        val withOwn = if (members.isEmpty()) "" else ", taking ${listed(members)} of each"
        val trees = code.map { it.first().tree }.distinct()
        return (program.sharedCode.home(trees) ?: "where all can see it") + withOwn + withNested
    }

    val withMembers = if (members.isEmpty()) "" else ", with ${listed(members)} as its members"
    // Other classes that extend the base may have members of these names.
    val base = program.sharedCode.commonBase(classes)?.takeIf { members.isEmpty() || it in classes }
        ?.let { "`${program.displayName(it)}`" }
        ?: "a class that ${listed(classes.map { "`${program.displayName(it)}`" })} extend"
    return "in $base$withMembers$withNested"
}

private fun taking(params: List<Difference>): String {
    val texts = params.params.map { param ->
        val what = short(param.textA.ifEmpty { param.textB })
        when (param.need) {
            Need.VALUE -> "`$what` (`${param.type}`)"
            Need.TYPE -> if (param.isReified) "the type `$what` (`reified`)" else "the type `$what`"
            Need.FUNCTION -> "a function for `$what`"
            Need.STEP, Need.MEMBER, Need.CLASS, Need.IMPOSSIBLE -> "an optional step for `$what`"
        }
    }
    return if (texts.isEmpty()) "" else ", taking ${listed(texts)}"
}
