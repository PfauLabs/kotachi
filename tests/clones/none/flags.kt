package none.flags

object Flag {
    const val CODE = 42
}

private fun store(s: String, seen: MutableSet<String>) {
    seen.add(s.trim().uppercase().replace(" ", "-").replace("_", "-").take(40))
}

// `removeIf` needs what `add` gives, and `store` gives nothing.
fun prune(items: MutableList<String>, seen: MutableSet<String>) {
    items.removeIf { s -> seen.add(s.trim().uppercase().replace(" ", "-").replace("_", "-").take(40)) }
}

private suspend fun normal(s: String): String {
    val t = s.trim().uppercase()
    return t.replace(" ", "+").replace("_", "+").padStart(12).take(40)
}

// The lambda of `replace` cannot suspend.
suspend fun clean(text: String, pattern: Regex): String = text.replace(pattern) { m ->
    val t = m.value.trim().uppercase()
    t.replace(" ", "+").replace("_", "+").padStart(12).take(40)
}

private fun <T> sizes(a: MutableList<T>, b: MutableList<T>): Int {
    val first = a.size + a.hashCode() * 31
    val second = b.size + b.hashCode() * 31
    return first + second + 1
}

// No `T` is both.
fun both(names: MutableList<String>, counts: MutableList<Int>): Int {
    val first = names.size + names.hashCode() * 31
    val second = counts.size + counts.hashCode() * 31
    val all = first + second + 1
    return all * 2
}

fun main() {
    println(listOf<Any>(::store, ::prune, ::normal, ::clean, sizes(ArrayList<Int>(), ArrayList()), ::both, Flag.CODE))
}
