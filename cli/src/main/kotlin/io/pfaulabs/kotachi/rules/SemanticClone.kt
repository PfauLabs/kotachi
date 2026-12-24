package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.clones.Tree
import io.pfaulabs.kotachi.semantic.Decl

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
    private const val MIN_SIZE = 11
    private const val MIN_LOGIC = 4
    private val FIXED_FLAGS = setOf("override", "main")

    /** The copy to keep: the one that most code can call already, then the first. */
    private fun canonicalOrder(program: Program) = compareBy<Decl>(
        { program.needsInstance(it) },
        { listOf("public", "internal").indexOf(it.visibility).let { rank -> if (rank < 0) 2 else rank } },
        { it.pos },
    )

    override fun check(program: Program): List<Finding> {
        val code = program.sharedCode
        return code.copies { isCandidate(program, it) }.flatMap { group ->
            copies(program, group.sortedWith(compareBy(canonicalOrder(program)) { it.decl }))
        }
    }

    /** [tree] is reported with its copies. One that a framework calls has to stay, whatever it repeats. */
    fun isCandidate(program: Program, tree: Tree): Boolean = tree.root.size >= MIN_SIZE &&
        tree.root.logic >= MIN_LOGIC &&
        tree.decl.flags.none { it in FIXED_FLAGS } &&
        tree.decl.annotationUses.all { program.isInertAnnotationName(it.fqName) }

    private fun copies(program: Program, group: List<Tree>): List<Finding> {
        val kept = ArrayList<Tree>()
        val findings = ArrayList<Finding>()
        for (tree in group) {
            val original = kept.firstOrNull { canShare(program, it, tree) }
            when {
                original == null -> kept += tree

                // Users of a published module call the copy too: it has to stay.
                !program.isOutsideApi(tree.decl) -> findings += finding(program, original, tree)
            }
        }

        return findings
    }

    /** There is a place that both can use. Two files of one name are variants of each other (`java16`, a target). */
    private fun canShare(program: Program, a: Tree, b: Tree): Boolean {
        val isVariant = a.decl.fqName == b.decl.fqName && a.decl.pos.file != b.decl.pos.file
        val callsSuper = a.callsSuper && a.owner != b.owner
        return !isVariant && !callsSuper && program.sharedCode.home(listOf(a, b)) != null
    }

    private fun finding(program: Program, originalTree: Tree, copyTree: Tree): Finding {
        val original = originalTree.decl
        val copy = copyTree.decl
        val [name, originalName] = program.namesOf(listOf(copy, original))
        val share = if (!program.canName(copy, original)) {
            "write it once, ${program.sharedCode.home(listOf(originalTree, copyTree)).orEmpty()}, and call it from both"
        } else if (program.needsInstance(original) && original.parent != copy.parent) {
            "move $originalName out of its class and call it from both"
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
