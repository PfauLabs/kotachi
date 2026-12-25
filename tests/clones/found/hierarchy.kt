package found.hierarchy

abstract class Rule {
    abstract fun check(text: String): String
}

class Quiet : Rule() {
    private var config = "a"

    override fun check(text: String): String = "quiet"
}

// `Rule` cannot get a `config` for the two: `Quiet` has one.
class Indents : Rule() {
    private var config = "b"

    override fun check(text: String): String {
        config = text.trim().lowercase().replace(" ", "-").padStart(8)
        if (config.isBlank()) return "none"
        return config.uppercase().padEnd(12) + config.length
    }
}

class Braces : Rule() {
    private var config = "c"

    override fun check(text: String): String {
        config = text.trim().lowercase().replace(" ", "-").padStart(8)
        if (config.isBlank()) return "none"
        return config.uppercase().padEnd(12) + config.length
    }
}

fun main() {
    println(listOf<Any>(Quiet().check("a"), Indents().check("a"), Braces().check("a")))
}
