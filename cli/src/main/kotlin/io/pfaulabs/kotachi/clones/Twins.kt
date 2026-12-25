package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind

private val MEMBER_KINDS = setOf(CodeKind.THIS, CodeKind.GET, CodeKind.READ, CodeKind.CALL)

/** Two functions; when they are members of two classes that could extend one, equal names in the classes match. */
internal class Twins(a: Tree, b: Tree) {
    private val ownerA = ownerPattern(a)
    private val ownerB = ownerPattern(b)
    private val areTwins = a.owner != null && b.owner != null && a.owner.key != b.owner.key &&
        a.decl.unit == b.decl.unit && canExtendOne(a.owner, b.owner)

    private fun ownerPattern(tree: Tree): Regex? = tree.owner?.key?.substringAfterLast('|')
        ?.let { Regex("""(:[^|]*\|\w+\|)?${Regex.escape(it)}(?![\w$])""") }

    /** `this`, `this.cached` or `this.load()` in two classes that both have one. */
    fun areMembers(x: Node, y: Node): Boolean {
        val name = commonName(x.name, y.name)
        val isMember = if (x.kind == CodeKind.THIS) name in OWNERS else name != null && MEMBER.matches(name)
        return x.kind == y.kind && x.kind in MEMBER_KINDS && x.label != y.label && isMember
    }

    /** The classes themselves, or types with them. Classes of the same name in the two are still two classes. */
    fun areSame(x: String, y: String): Boolean = commonName(x, y)?.let { !NESTED.containsMatchIn(it) } == true

    /** What the nodes themselves are about is the same in both copies, or can be. */
    fun areAlike(x: Node, y: Node): Boolean = isSameHead(x, y) || areMembers(x, y) || nestedClass(x, y) != null

    /** The class inside theirs that both nodes create or name; a constant of each by one name may have two values. */
    fun nestedClass(x: Node, y: Node): String? = nestedClass(x.name, y.name)
        ?.takeIf { x.kind == CodeKind.NEW || x.kind == CodeKind.TYPE || ".$it." in x.name }

    /** The class that both have inside by one name, when the keys or types are the same but for which one it is. */
    fun nestedClass(x: String, y: String): String? = commonName(x, y)?.takeIf { x != y }
        ?.let { NESTED_CLASS.find(it) }?.let { it.groupValues[1] }

    /** What the keys or types are with the class of each copy left out, if that is the same. */
    private fun commonName(x: String, y: String): String? = if (areTwins && ownerA != null && ownerB != null) {
        x.replace(ownerA, OWNER).takeIf { it == y.replace(ownerB, OWNER) }
    } else {
        null
    }

    private companion object {
        const val OWNER = "~"
        val OWNERS = setOf(OWNER, "$OWNER.Companion")

        val NESTED_CLASS = Regex("""~\.(?!Companion\b)([A-Z]\w*)""")
        val NESTED = Regex("""~\.\w""")

        /** Of the class itself or its companion, not of another class in it. */
        val MEMBER = Regex("""(\?\.)?~\.(Companion\.)?\w+([(\[].*)?""")
    }
}

/** They extend one class already, one of them the other, or one of them none. */
private fun canExtendOne(a: Owner, b: Owner): Boolean = a.canExtend && b.canExtend &&
    (a.base == null || b.base == null || a.base in setOf(b.base, b.key) || b.base == a.key)

/** One function that takes [differences] can hold what [trees] share. */
internal fun canHold(trees: List<Tree>, differences: List<Difference>): Boolean {
    val needsClass = differences.any { it.need == Need.MEMBER || it.need == Need.CLASS }
    // What a `suspend` function shares with another suspends nowhere; a lambda or a member may.
    val takesValues = differences.all { it.need == Need.VALUE || it.need == Need.TYPE }
    return (!needsClass || canExtendOne(trees)) && (takesValues || trees.map { it.context }.distinct().size == 1)
}

/** The classes of [trees] can all extend one. */
internal fun canExtendOne(trees: List<Tree>): Boolean {
    val owners = trees.mapNotNull { it.owner }.distinct()
    return owners.withIndex().all { [index, a] -> owners.drop(index + 1).all { canExtendOne(a, it) } }
}

/** Most of the code in [statements] sets the state of their class: a base class would have to own that state. */
internal fun setState(statements: List<Node>, differences: List<Difference>): Boolean {
    val sets = statements.filter { statement ->
        statement.kind == CodeKind.ASSIGN && statement.kids.first().kids.singleOrNull()?.kind == CodeKind.THIS
    }
    val isMost = sets.size * 2 > statements.size && sets.sumOf { it.size } * 2 > statements.sumOf { it.size }
    return differences.any { it.need == Need.MEMBER } && isMost
}
