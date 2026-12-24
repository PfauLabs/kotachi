package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import io.pfaulabs.kotachi.semantic.EXT_PREFIX

/** Fewer fields in a row than this are no function. */
private const val MIN_FIELDS = 5
private val STEPS = setOf(CodeKind.IF, CodeKind.WHEN, CodeKind.LOOP, CodeKind.ASSIGN, CodeKind.LET, CodeKind.THROW)

/** A few lines that each put a value under a name, as `put("key", entry.key)`, and leave the project's logic out. */
internal fun listsFields(place: Place): Boolean {
    val [fields, ownCalls] = listOf(place.nodes.filter { it.isField() }, place.nodes.filter { it.isOwnCall() })
    // Each takes the value from something, besides what it puts it into.
    val areFields = place.statements.all { statement ->
        statement.kind == CodeKind.CALL && statement.within.none { it.kind in STEPS } &&
            statement.within.any { it.isField() } && statement.within.count { it.kind == CodeKind.LOCAL } > 1
    }
    return areFields && fields.size < MIN_FIELDS && ownCalls.size < 2
}

private fun Node.isField(): Boolean =
    kind == CodeKind.CALL && kids.any { it.kind == CodeKind.LITERAL && it.type == "kotlin.String" }

private fun Node.isOwnCall(): Boolean = kind == CodeKind.CALL && '|' in name && EXT_PREFIX !in name
