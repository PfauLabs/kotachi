package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.clones.Node
import io.pfaulabs.kotachi.clones.Tree
import io.pfaulabs.kotachi.semantic.Decl

/**
 * Functions with the same signature and body once locals are renamed and every other name is
 * replaced by the declaration it resolves to: not similar text, the same behavior written twice.
 */
internal object SemanticClone : Rule {
    override val meta = RuleMeta(
        name = "semantic-clone",
        category = "Duplication",
        profile = Profile.SLOP,
        severity = Severity.WARNING,
        summary = "Functions whose bodies do exactly the same, name for resolved name.",
        fix = "keep one copy where both callers can see it and call it from the other place",
    )

    /** Shorter functions coincide by chance, or cost less than sharing them. */
    private const val MIN_SIZE = 11
    private const val MIN_LOGIC = 4

    /** Longer ones do not coincide, even when they only put values together. */
    private const val LONG_SIZE = 16
    private const val MIN_LONG_LOGIC = 2
    private val FIXED_FLAGS = setOf("override", "main")

    /** The copy to keep: the one that most code can call already. */
    private fun canonicalOrder(program: Program): Comparator<Decl> = compareBy(
        { !program.isOutsideApi(it) },
        { program.needsInstance(it) },
        { it.modality != "final" },
        ::rank,
    )

    /** How far a function can be seen; the least is the most. */
    private fun rank(decl: Decl): Int =
        listOf("public", "internal").indexOf(decl.visibility).let { if (it < 0) 2 else it }

    override fun check(program: Program): List<Finding> =
        copies(program).map { [original, copy] -> finding(program, original, copy) }

    /** The functions to keep, each with a copy that this rule reports. */
    fun copies(program: Program): List<Pair<Tree, Tree>> =
        program.sharedCode.copies { isCandidate(program, it) }.flatMap { group ->
            // The other modules may only see the one at the bottom.
            val order = compareByDescending<Tree> { tree ->
                group.count { tree.decl.unit in program.modules.visible(it.decl.unit) }
            }.thenBy(canonicalOrder(program)) { it.decl }.thenByDescending { tree ->
                group.count { program.canReach(it.decl, tree.decl) }
            }.thenBy { it }
            copies(program, group.sortedWith(order))
        }

    private fun hasEnough(root: Node): Boolean = (root.size >= MIN_SIZE && root.logic >= MIN_LOGIC) ||
        (root.size >= LONG_SIZE && root.logic >= MIN_LONG_LOGIC)

    /** [tree] is reported with its copies. One that a framework calls has to stay, whatever it repeats. */
    fun isCandidate(program: Program, tree: Tree): Boolean = hasEnough(tree.root) &&
        tree.decl.flags.none { it in FIXED_FLAGS } &&
        tree.decl.annotationUses.all { program.isInertAnnotationName(it.fqName) } &&
        !program.hasAnyAnnotation(tree.decl, program.models.roots().entryAnnotations())

    private fun copies(program: Program, group: List<Tree>): List<Pair<Tree, Tree>> {
        val kept = ArrayList<Tree>()
        val copies = ArrayList<Pair<Tree, Tree>>()
        for (tree in group) {
            val original = kept.firstOrNull { canShare(program, it, tree) }
            when {
                original == null -> kept += tree

                // Users of a published module call the copy too: it has to stay.
                !program.isOutsideApi(tree.decl) -> copies += original to tree
            }
        }

        return copies
    }

    /** There is a place that both can use. Functions of one name in two modules are variants (`java16`, a target). */
    private fun canShare(program: Program, a: Tree, b: Tree): Boolean {
        val isVariant = a.decl.fqName == b.decl.fqName && a.decl.unit != b.decl.unit
        val callsSuper = a.callsSuper && a.owner != b.owner
        return !isVariant && !callsSuper && program.sharedCode.home(listOf(a, b)) != null
    }

    private fun finding(program: Program, originalTree: Tree, copyTree: Tree): Finding {
        val original = originalTree.decl
        val copy = copyTree.decl
        val [name, originalName] = program.namesOf(listOf(copy, original))
        val canCall = program.canName(copy, original) && program.canReach(copy, original)
        val share = if (!canCall || original.modality != "final") {
            "write it once, ${program.sharedCode.home(listOf(originalTree, copyTree)).orEmpty()}, and call it from both"
        } else if (program.needsInstance(original) && original.parent !in copyTree.instances) {
            "move $originalName out of its class and call it from both"
        } else if (copy.modality != "final" || "operator" in copy.flags || rank(original) > rank(copy)) {
            "call $originalName from $name"
        } else {
            "call $originalName instead and delete $name"
        }
        return Finding(
            rule = meta,
            key = copy.key,
            message = "$name does exactly what $originalName does",
            pos = copy.pos,
            evidence = listOf(
                "the same parameters and body at ${original.pos}",
                "apart from the names of locals, every name in both resolves to the same declaration",
            ),
            fix = share,
            legitIf = "the two are meant to change independently; " +
                "then say so with `// kotachi-ignore[semantic-clone]: <why they will differ>`",
        )
    }
}
