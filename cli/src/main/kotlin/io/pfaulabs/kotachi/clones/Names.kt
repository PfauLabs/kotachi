package io.pfaulabs.kotachi.clones

import io.pfaulabs.kotachi.semantic.EXT_PREFIX
import java.util.TreeSet

/** How many words of a package name a library. */
private const val PACKAGE_WORDS = 3
private val STANDARD_PACKAGES = setOf("kotlin", "java", "javax")

/** The packages of libraries other than the standard ones whose declarations the function uses. */
internal fun Tree.libraryPackages(): Set<String> = nodes.map { it.label }.filter { EXT_PREFIX in it }.distinct()
    .map { it.substringAfter(EXT_PREFIX).split('.').takeWhile { word -> word.first().isLowerCase() }.dropLast(1) }
    .filter { it.isNotEmpty() && it.first() !in STANDARD_PACKAGES }
    .mapTo(TreeSet()) { it.take(PACKAGE_WORDS).joinToString(".") }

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

/** `demo.Table.pad` for `:app/main|fun|demo.Table.pad(kotlin.String)`. */
internal fun fullName(key: String): String = pathOf(key).joinToString(".")

private fun pathOf(key: String): List<String> =
    key.removePrefix("?.").substringAfterLast('|').takeWhile { it !in "([<" }.split('.')
