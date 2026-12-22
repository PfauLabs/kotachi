package io.pfaulabs.kotachi.rules

import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import java.util.TreeMap
import java.util.TreeSet

private val DATA_SUPERTYPES = Regex("""(kotlin|java)\..*|android\.os\.Parcelable""")

/** Types of parameters that a framework fills reflectively (`@RequestBody`), and the types they hold. */
internal fun Program.findPayloadTypes(): Set<String> {
    val payloadAnnos = models.reflection().payloadParamAnnotations()
    if (payloadAnnos.isEmpty()) {
        return emptySet()
    }

    val payloads = decls.values.flatMap { decl ->
        decl.params
            .filter { param -> param.annotationUses.any { use -> annotationMatches(use) { it in payloadAnnos } } }
            .flatMap { typesIn(it.type) }
    }

    return withHeldTypes(payloads) { type ->
        supertypeFqNames(type).flatMap { declsByFqName[it].orEmpty() }.filter { it.isType }
    }.mapTo(TreeSet()) { decls.getValue(it).fqName }
}

/**
 * Classes whose values code outside the program creates: a deserializer, an ORM, a framework, native code. That is
 * every class handed to a call as a type or annotated for a framework, and what the data classes among them hold.
 */
internal fun Program.findMaterializedTypes(): Set<String> {
    val data = decls.values.filter { decl ->
        decl.isType && !isTest(decl) && (
            decl.key in nativeVisible ||
                decl.fqName in payloadTypes ||
                isBoundData(decl) ||
                incoming[decl.key].orEmpty().any { !isTestRef(it) && handsOverType(decl, it) }
            )
    }
    // A container creates its beans and passes them each other; it makes up none of the data in them.
    val beans = decls.values.filter { it.isType && !isTest(it) && hasFrameworkAnnotation(it) }.map { it.key }

    return withHeldTypes(data, ::subtypesOf) + beans
}

/**
 * [Program.materializedTypes], and the classes whose values the program logs, serializes, compares, hashes or
 * returns to a framework as a whole: any property of such a class may matter although nothing reads it by name.
 */
internal fun Program.findWholeValueTypes(): Set<String> {
    val used = facts.valueUses.mapNotNull { decls[it.type] } + materializedTypes.map { decls.getValue(it) }
    val returned = decls.values.filter { handsResultOver(it) }.flatMap { typesIn(it.returnType) }
    return withHeldTypes(used + returned, ::subtypesOf)
}

private fun Program.subtypesOf(type: Decl): List<Decl> = subtypes[type.key].orEmpty().mapNotNull { decls[it] }

/** Project classes by the project types they extend or implement. */
internal fun Program.findSubtypes(): Map<String, Set<String>> {
    val index = TreeMap<String, TreeSet<String>>()
    for ((val declKey = key, val supertypes) in decls.values) {
        for (supertype in supertypes) {
            val key = supertype.rawTypeFqName()
            if (key in decls) {
                index.getOrPut(key) { TreeSet() }.add(declKey)
            }
        }
    }

    return index
}

/** [seeds], the types of their properties, and the types [related] to each, transitively. */
private fun Program.withHeldTypes(seeds: List<Decl>, related: (Decl) -> List<Decl>): Set<String> {
    val found = TreeSet<String>()
    val queue = ArrayDeque<Decl>()

    fun add(type: Decl) {
        if (found.add(type.key)) {
            queue.addLast(type)
        }
    }

    seeds.forEach(::add)
    while (queue.isNotEmpty()) {
        val type = queue.removeFirst()
        related(type).forEach(::add)
        if (!holdsData(type)) {
            continue
        }

        childDecls(type.key).filter { it.kind == DeclKind.PROPERTY }.forEach { typesIn(it.returnType).forEach(::add) }
    }

    return found
}

/** Not a component of a library's class hierarchy (an activity, a dialog), whose properties are its collaborators. */
private fun Program.holdsData(type: Decl): Boolean =
    supertypeFqNames(type).all { it in declsByFqName || DATA_SUPERTYPES.matches(it) }

/** The project types that the rendered type [type] names. */
private fun Program.typesIn(type: String?): List<Decl> =
    TYPE_NAME.findAll(type.orEmpty()).flatMap { declsByFqName[it.value].orEmpty() }.filter { it.isType }.toList()
