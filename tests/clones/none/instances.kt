package none.instances

class Store {
    fun flag(name: String, from: Boolean): MutableList<String> = mutableListOf(name.trim(), "$from")
}

// Each property has a list of its own.
class Options(store: Store) {
    val quiet: MutableList<String> = store.flag("on", false).apply { add("a".repeat(size).uppercase()) }
    val pretty: MutableList<String> = store.flag("on", false).apply { add("a".repeat(size).uppercase()) }
}

fun main() {
    val options = Options(Store())
    println(listOf<Any?>(options.quiet, options.pretty))
}
