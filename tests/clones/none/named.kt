package none.named

fun host(config: Map<String, String>): String {
    // The map is asked for the name of the property.
    val host by config
    return host.trim().lowercase().removePrefix("http://") + ":ok"
}

fun port(config: Map<String, String>): String {
    val port by config
    return port.trim().lowercase().removePrefix("http://") + ":ok"
}

interface Sides {
    val left: Int get() = 0
    val right: Int get() = 0
}

fun lefts(x: Int): Sides = object : Sides {
    override val left: Int = x * 2 + x / 3 + 10 + x.coerceAtLeast(1)
}

fun rights(x: Int): Sides = object : Sides {
    override val right: Int = x * 2 + x / 3 + 10 + x.coerceAtLeast(1)
}

fun main() {
    println(listOf<Any>(::host, ::port, ::lefts, ::rights, Sides::left, Sides::right))
}
