package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind

private const val HASH_SEED = -0x340d631b7bdddcdbL
private const val HASH_PRIME = 0x100000001b3L
private const val HASH_SHIFT = 29

internal fun mix(hash: Long, value: Long): Long = (hash xor value) * HASH_PRIME xor (hash ushr HASH_SHIFT)

internal fun hashOf(text: String): Long = text.fold(HASH_SEED) { hash, char -> mix(hash, char.code.toLong()) }

/**
 * Equal for subtrees that are the same code on the same locals, and for functions that are copies: locals are numbered
 * in the order they come in. [rename] gives another key for a function that has copies.
 */
internal fun Node.identity(rename: (String) -> String = { it }): Long = within.fold(HASH_SEED) { hash, node ->
    val name = if (node.kind ==
        CodeKind.CALL
    ) {
        node.name.takeWhile { it in "?." } + rename(node.name.removePrefix("?."))
    } else {
        node.name
    }
    listOf(
        hashOf(node.kind.id),
        hashOf(name),
        hashOf(node.type.orEmpty()),
        (node.local ?: -1).toLong(),
        (node.end - index).toLong(),
    ).fold(hash) { known, part -> mix(known, part) }
}
