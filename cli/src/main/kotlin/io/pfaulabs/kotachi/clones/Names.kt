package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.CodeKind
import io.pfaulabs.kotachi.semantic.EXT_PREFIX
import java.util.TreeSet

/** How many words of a package name a library. */
private const val PACKAGE_WORDS = 3
private val STANDARD_PACKAGES = setOf("kotlin", "java", "javax")

/** The packages of libraries other than the standard ones whose declarations the function uses. */
internal fun Tree.libraryPackages(): Set<String> =
    nodes.asSequence().filter { it.kind != CodeKind.LITERAL && EXT_PREFIX in it.name }.map { it.name }.distinct()
        .map { packageOf(pathOf(it)) }
        .filter { it.isNotEmpty() && it.first() !in STANDARD_PACKAGES }
        .mapTo(TreeSet()) { it.take(PACKAGE_WORDS).joinToString(".") }

/** The words before the class, or before the function at the top level. */
private fun packageOf(path: List<String>): List<String> {
    val words = path.takeWhile { it.firstOrNull()?.isLowerCase() == true }
    return if (words.size == path.size) words.dropLast(1) else words
}

/** `List<User>` for `kotlin.collections.List<demo.User>`. */
internal fun shortType(type: String): String =
    type.replace(Regex("""[\w$]+\.(?=[\w$])"""), "").replace(Regex("""\$(\d+)"""), "T$1")

/** `trim` for `ext|kotlin.text.trim`, `Table.pad` for `:app/main|fun|demo.Table.pad(kotlin.String)`. */
internal fun shortName(key: String): String {
    val parts = pathOf(key)
    val isMember = parts.size > 1 && parts[parts.size - 2].firstOrNull()?.isUpperCase() == true
    return parts.takeLast(if (isMember) 2 else 1).joinToString(".")
}

/** `mockk` for `ext|io.mockk.mockk` and for `:test|fun|demo.mockk<T:kotlin.Any>()`: a key's simple name. */
internal fun simpleName(key: String): String = pathOf(key).last()

/** `Table.pad` for `:app/main|fun|demo.Table.pad(kotlin.String)`, and `demo.pad` for a function without a class. */
internal fun fullName(key: String): String {
    val path = pathOf(key)
    val inClass = path.dropWhile { it.firstOrNull()?.isLowerCase() == true }
    return (if (inClass.size > 1) inClass else path).joinToString(".")
}

private fun pathOf(key: String): List<String> =
    key.removePrefix("?.").substringAfterLast('|').takeWhile { it !in "([<" }.split('.')
