package found.smartcast

fun show(name: String?, tags: List<String>): Int {
    println("show")
    requireNotNull(name)
    val all = tags.map { it.trim() }.filter { it.isNotEmpty() && it != name }
    println(all.joinToString(",") { it.lowercase() } + all.size.toString().padStart(3))
    return name.length
}

// `name.length` compiles only after the check in this very function, so the check stays.
fun store(name: String?, tags: List<String>): String {
    println("store" + tags.size)
    requireNotNull(name)
    val all = tags.map { it.trim() }.filter { it.isNotEmpty() && it != name }
    println(all.joinToString(",") { it.lowercase() } + all.size.toString().padStart(3))
    return name.uppercase()
}

fun main() {
    println(listOf<Any>(::show, ::store))
}
