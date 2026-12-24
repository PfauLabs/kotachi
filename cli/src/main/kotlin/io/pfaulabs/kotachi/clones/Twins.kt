package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind

private val MEMBER_KINDS = setOf(
    CodeKind.THIS,
    CodeKind.GET,
    CodeKind.READ,
    CodeKind.CALL,
    CodeKind.NEW,
    CodeKind.CONSTANT,
    CodeKind.TYPE,
)

/** Two functions; when they are members of two classes that could extend one, equal names in the classes match. */
internal class Twins(a: Tree, b: Tree) {
    private val ownerA = ownerPattern(a)
    private val ownerB = ownerPattern(b)
    private val areTwins = a.owner != null && b.owner != null && a.owner.key != b.owner.key &&
        a.decl.unit == b.decl.unit && canExtendOne(a.owner, b.owner)

    private fun canExtendOne(a: Owner, b: Owner): Boolean = a.base == b.base || a.base == null || b.base == null

    private fun ownerPattern(tree: Tree): Regex? = tree.owner?.key?.substringAfterLast('|')
        ?.let { Regex("""(:[^|]*\|\w+\|)?${Regex.escape(it)}(?![\w$])""") }

    /** `this.cached`, `Result()` or `LIMIT` of two classes that both have one. */
    fun areMembers(x: Node, y: Node): Boolean = areTwins && x.kind == y.kind && x.kind in MEMBER_KINDS &&
        x.label != y.label && areSame(x.name, y.name)

    /** Keys or types that are the same but for the class they are in. */
    fun areSame(x: String, y: String): Boolean =
        areTwins && ownerA != null && ownerB != null && x.replace(ownerA, "~") == y.replace(ownerB, "~")
}
