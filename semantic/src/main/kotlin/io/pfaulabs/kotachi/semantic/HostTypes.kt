package io.pfaulabs.kotachi.semantic

import java.nio.file.Path
import java.util.TreeMap
import java.util.TreeSet
import java.util.zip.ZipFile
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile

/** Of the library types that classes of each unit extend, those in the libraries it only compiles against. */
internal fun hostTypesByUnit(model: ProjectModel, decls: Collection<Decl>): Map<String, List<String>> {
    val hosted = model.units.filter { it.hostClasspath.isNotEmpty() }
    if (hosted.isEmpty()) {
        return emptyMap()
    }

    val extended = TreeMap<String, TreeSet<String>>()
    for ((val unit, val supertypes) in decls) {
        for (raw in supertypes) {
            if (raw.startsWith(EXT_PREFIX)) {
                extended.getOrPut(unit) { TreeSet() } += raw.removePrefix(EXT_PREFIX).substringBefore('<')
            }
        }
    }

    return hosted.associate { (val id, val hostClasspath) ->
        val types = extended[id].orEmpty()
        id to hostClasspath.flatMap { typesIn(Path.of(it), types) }.toSortedSet().toList()
    }
}

private fun typesIn(jar: Path, types: Set<String>): List<String> {
    if (types.isEmpty() || jar.extension != "jar" || !jar.isRegularFile()) {
        return emptyList()
    }

    return ZipFile(jar.toFile()).use { zip ->
        types.filter { type -> classFileNames(type).any { zip.getEntry(it) != null } }
    }
}

/** `a.b.C.D` is `a/b/C/D.class` or, nested, `a/b/C$D.class`: a name does not say where its package ends. */
private fun classFileNames(type: String): Sequence<String> {
    val parts = type.split('.')
    return parts.indices.reversed().asSequence().map { last ->
        (parts.take(last) + parts.drop(last).joinToString("$")).joinToString("/") + ".class"
    }
}
