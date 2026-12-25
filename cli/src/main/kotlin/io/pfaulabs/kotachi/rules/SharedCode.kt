package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.clones.Owner
import io.pfaulabs.kotachi.clones.Tree
import io.pfaulabs.kotachi.clones.identity
import io.pfaulabs.kotachi.clones.libraryPackages
import io.pfaulabs.kotachi.clones.shortType
import io.pfaulabs.kotachi.semantic.CodeKind
import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import java.util.HashMap // determinism: lookup only
import java.util.TreeMap
import java.util.TreeSet

/** The end of a word that names a version: `v2`, `ParserV2`, `ipv6`. */
private val VERSION = Regex("""v\d+$""")
private val WORD = Regex("""[A-Z]?[a-z]+\d*|[A-Z]+(?![a-z])\d*|\d+""")

private val EXTENDING = setOf(DeclKind.CLASS, DeclKind.OBJECT, DeclKind.COMPANION)

/** `:app/main` in `+ :app/main|fun|demo.plus`. */
private val UNIT_ID = Regex("""(:[^|\s]*)\|""")
private val CLASS_NAME = Regex("""[\w.]+""")

/** Everyone writes them alike. */
private val BOILERPLATE = setOf("equals", "hashCode", "toString")
private const val INTERNAL = ".internal."
private val APART = setOf("expect", "actual", "external")

/** The quoted names of [decls], each with as much of its path, parameters or module as tells it from the others. */
internal fun Program.namesOf(decls: List<Decl>): List<String> {
    val withParams = { decl: Decl -> decl.params.joinToString(", ", "(", ")") { shortType(it.type) } }
    val ways = listOf<(Decl) -> String>(
        { displayName(it) },
        { it.fqName },
        { displayName(it) + withParams(it) },
        { "${units[it.unit]?.projectPath ?: it.unit} ${it.fqName}${withParams(it)}" },
        { "${it.name}${withParams(it)} of ${it.pos.file.substringAfterLast('/')}" },
    )
    val way = ways.firstOrNull { way -> decls.map(way).let { it.distinct().size == it.size } } ?: ways.last()
    return decls.map { "`${way(it)}`" }
}

/** [from] can call the function [to]: it is in a module that is visible, and not private to another file or class. */
internal fun Program.canName(from: Decl, to: Decl): Boolean =
    to.unit in modules.visible(from.unit) && (listOf(to) + ancestors(to)).all { isVisible(from, it) }

/** [from] can call [to] without a new cycle between packages, and [to] is not in the `internal` package of others. */
internal fun Program.canReach(from: Decl, to: Decl): Boolean {
    val [user, used] = listOf(from, to).map { files[it.pos.file]?.packageName.orEmpty() }
    val graph = packageGraphs[from.unit].orEmpty()
    val makesCycle = from.unit == to.unit && user in graph[used].orEmpty() && used !in graph[user].orEmpty()
    val isInternal = INTERNAL in "$used." && !user.startsWith(used.substringBefore(INTERNAL.dropLast(1)))
    return !makesCycle && !isInternal
}

private fun Program.isVisible(from: Decl, to: Decl): Boolean {
    val isInClass = ancestors(from).any { it.key == to.parent }
    return when (to.visibility) {
        "internal" -> from.unit == to.unit || to.unit in units[from.unit]?.friends.orEmpty()
        "private" -> isInClass || (to.parent == null && from.pos.file == to.pos.file)
        "protected" -> isInClass
        else -> true
    }
}

/** The modules of a program, by what their code can see. */
internal class Modules(private val program: Program) {
    private val visibleUnits = HashMap<String, Set<String>>() // determinism: lookup only

    private val unitsByClass: Map<String, String> by lazy {
        program.decls.values.filter { it.kind != DeclKind.FUN && it.kind != DeclKind.PROPERTY }
            .associateTo(TreeMap()) { (val fqName, val unit) -> fqName to unit }
    }

    private val packagesByUnit: Map<String, Set<String>> by lazy {
        val packages = TreeMap<String, TreeSet<String>>()
        for (tree in program.sharedCode.trees) {
            packages.getOrPut(tree.decl.unit) { TreeSet() } += tree.libraryPackages()
        }

        packages
    }

    /** The shared code would be public in a module that has none of the copies. */
    fun needsOtherModule(trees: List<Tree>): Boolean {
        val units = trees.map { it.decl.unit }.distinct()
        return units.none { home -> units.all { home in visible(it) } }
    }

    /** One of [units] that the others depend on, or else the closest module that all of them depend on. */
    fun homeOf(units: List<String>, trees: List<Tree>): String? {
        val used = trees.map { usedUnits(it) }.reduce { known, next -> known intersect next }
        val common = units.map { visible(it) }.reduce { known, next -> known intersect next }
            .filter { visible(it).containsAll(used) }
        return units.firstOrNull { it in common }
            ?: common.filter { program.units[it]?.isTest == false && hasLibraries(it, trees) }
                .maxByOrNull { visible(it).size }
    }

    /** The modules whose declarations and classes the function uses. */
    private fun usedUnits(tree: Tree): Set<String> {
        val names = tree.ownLabels.filter { CodeKind.of(it) != CodeKind.LITERAL }
        val types = tree.nodes.mapNotNull { if (it.kind == CodeKind.TYPE) it.name else it.type }.distinct()
        return names.flatMap { name -> UNIT_ID.findAll(name).map { it.groupValues[1] } }.filter { it in program.units }
            .plus(types.flatMap { type -> CLASS_NAME.findAll(type).mapNotNull { unitsByClass[it.value] } })
            .toCollection(TreeSet())
    }

    /** Every library that the code uses is one that the module uses too. */
    private fun hasLibraries(unit: String, trees: List<Tree>): Boolean {
        val known = visible(unit).flatMapTo(TreeSet()) { packagesByUnit[it].orEmpty() }
        return trees.all { tree -> tree.libraryPackages().all { it in known } }
    }

    /** [from] itself and the units it compiles against. */
    fun visible(from: String): Set<String> = visibleUnits.getOrPut(from) {
        TreeSet(program.units[from]?.dependencies.orEmpty()) + from
    }
}

/** The functions of a program that may share code, and where the shared code could go. */
internal class SharedCode(private val program: Program) {
    /** Code that people maintain and that runs: functions, properties and what classes do in `init`. */
    val trees: List<Tree> = program.decls.values.filter { isCandidate(it) }
        .mapNotNull { decl -> decl.code?.let { Tree(decl, it, owner(decl)) } }
        .sorted()

    private val functions: List<Tree> get() = trees.filter { it.decl.kind == DeclKind.FUN }

    /** Files with a deprecated declaration: in another module they keep an old API as it was. */
    private val deprecatedFiles: Set<String> by lazy {
        program.decls.values.filter { it.isDeprecated }.mapTo(TreeSet()) { it.pos.file }
    }

    private fun owner(decl: Decl): Owner? {
        (val key, val kind, val flags, val supertypes) = program.parentOf(decl) ?: return null
        val base = supertypes.map { it.substringBefore('<') }.firstOrNull { !isInterface(it) }
        val canExtend = kind in EXTENDING && flags.none { it == "value" || it == "inline" }
        return Owner(key, base, canExtend)
    }

    /** As far as kotachi knows: a library type may be a class. */
    private fun isInterface(type: String): Boolean = program.decls[type]?.kind == DeclKind.INTERFACE

    private fun isCandidate(decl: Decl): Boolean = decl.flags.none { it in APART } &&
        !decl.isDeprecated &&
        !(decl.name in BOILERPLATE && "override" in decl.flags) &&
        program.isProduction(decl) &&
        decl.key in program.productionLive

    /** The [trees] in which a call of a copy of a function is a call of that function. */
    val withoutCopies: List<Tree> by lazy {
        val copies = copiesOf(functions.filter { it.root.logic > 0 }).second
        trees.map { tree -> tree.decl.code?.let { Tree(tree.decl, it, tree.owner, copies) } ?: tree }
    }

    /** Copies: groups of functions with the same signature and body, those that call copies of each other included. */
    fun copies(isCopy: (Tree) -> Boolean): List<List<Tree>> = copiesOf(functions.filter(isCopy)).first

    /** One function can serve all of [trees] and there is a place for it. */
    fun canShare(trees: List<Tree>): Boolean {
        val decls = trees.map { it.decl }
        val pairs = decls.flatMapIndexed { index, a -> decls.drop(index + 1).map { b -> a to b } }
        return pairs.none { [a, b] -> (a.unit != b.unit && isKeptApart(a, b)) || areVersions(a, b) } &&
            home(trees) != null
    }

    /** Variants of one function (`java16`, a target), or what an old API was when it froze. */
    private fun isKeptApart(a: Decl, b: Decl): Boolean = a.fqName == b.fqName ||
        (program.ancestors(a) + program.ancestors(b)).any { it.isDeprecated } ||
        (a.name == b.name && listOf(a, b).any { it.pos.file in deprecatedFiles })

    /** Where code that all of [trees] can call would go, in words, or null when there is no such place. */
    fun home(trees: List<Tree>): String? {
        val decls = trees.map { it.decl }.distinct()
        val owners = decls.map { it.parent }.distinct()
        val files = decls.map { it.pos.file }.distinct()
        val units = decls.map { it.unit }.distinct()
        val outer =
            trees.map { it.outerClasses() }.reduce { known, next -> known intersect next }.maxByOrNull { it.length }
        val owner = (owners.singleOrNull() ?: outer)?.let { program.decls[it] }
        return when {
            owner != null -> "in `${program.displayName(owner)}`"
            files.size == 1 -> "in `${files.single().substringAfterLast('/')}`"
            units.size == 1 -> commonPackage(decls).let { if (it.isEmpty()) "where all can see it" else "in `$it`" }
            else -> program.modules.homeOf(units, trees)?.let { "in `${program.units[it]?.projectPath ?: it}`" }
        }
    }

    private fun commonPackage(decls: List<Decl>): String {
        val packages = decls.map { program.files[it.pos.file]?.packageName.orEmpty().split('.') }
        val common = packages.reduce { known, next ->
            known.zip(next).takeWhile { [a, b] -> a == b }.map { it.first }
        }
        return common.joinToString(".")
    }

    /** The class of the project that all of [owners] extend, the closest one, or else an interface of all. */
    fun commonBase(owners: List<Decl>): Decl? {
        val bases = owners.map { owner -> generateSequence(owner) { baseOf(it) }.toList() }
        return bases.first().firstOrNull { base -> bases.all { base in it } }
            ?: owners.map { interfacesOf(it) }.reduce { known, next -> known intersect next }.firstOrNull()
    }

    private fun interfacesOf(owner: Decl): Set<Decl> {
        val direct = owner.supertypes.mapNotNull { program.decls[it.substringBefore('<')] }
        return direct.filter { it.kind == DeclKind.INTERFACE }.toSet() + direct.flatMap { interfacesOf(it) }
    }

    private fun baseOf(decl: Decl): Decl? = decl.supertypes.mapNotNull { program.decls[it.substringBefore('<')] }
        .firstOrNull { it.kind == DeclKind.CLASS }
}

/** The groups of copies among [functions], and the first function of its group by each other's key. */
private fun copiesOf(functions: List<Tree>): Pair<List<List<Tree>>, Map<String, String>> {
    var names = emptyMap<String, String>()
    while (true) {
        val known = names
        val groups = functions.groupByTo(TreeMap()) { tree -> tree.root.identity { known[it] ?: it } }
            .values.filter { it.size > 1 }
        // A call of an `open` copy may run another body.
        names = groups.map { group -> group.filter { it.decl.modality == "final" } }.filter { it.isNotEmpty() }
            .flatMap { group -> group.map { it.decl.key to group.first().decl.key } }.toMap(TreeMap())
        if (names == known) {
            return groups to names
        }
    }
}

/** The classes around the function's own whose instance it uses; the instance of a class has its companion too. */
private fun Tree.outerClasses(): Set<String> {
    val names = nodes.filter { it.kind == CodeKind.THIS && it.name != owner?.key }.mapTo(TreeSet()) { it.name }
    return names.filterTo(TreeSet()) { it.removeSuffix(".Companion") == it || it.removeSuffix(".Companion") !in names }
}

/** `v1.parse` and `v2.parse`: each version of a format has to stay as it is. */
private fun areVersions(a: Decl, b: Decl): Boolean {
    val wordsA = words(a)
    val wordsB = words(b)
    return wordsA.size == wordsB.size && wordsA.zip(wordsB).any { [x, y] ->
        x != y && VERSION.containsMatchIn(x) && VERSION.containsMatchIn(y)
    }
}

private val Decl.isDeprecated: Boolean get() = annotationUses.any { it.simpleName == "Deprecated" }

private fun words(decl: Decl): List<String> = WORD.findAll(decl.fqName).map { it.value.lowercase() }.toList()
