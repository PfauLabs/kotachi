package none.state

abstract class Rule {
    abstract fun prepare(config: Map<String, String>)

    abstract fun show(): String
}

class Indents : Rule() {
    private var style = "tab"
    private var width = 4
    private var line = 1

    // Only sets the state of its class, which a base class would have to own.
    override fun prepare(config: Map<String, String>) {
        line = 1
        style = config["style"].orEmpty().trim().lowercase()
        width = config["width"].orEmpty().trim().toIntOrNull()?.coerceIn(1, 8) ?: 4
    }

    override fun show(): String = style + width + line
}

class Braces : Rule() {
    private var style = "tab"
    private var width = 4
    private var line = 1

    override fun prepare(config: Map<String, String>) {
        line = 1
        style = config["style"].orEmpty().trim().lowercase()
        width = config["width"].orEmpty().trim().toIntOrNull()?.coerceIn(1, 8) ?: 4
    }

    override fun show(): String = "$style, $width, $line"
}

fun main() {
    for (rule in listOf(Indents(), Braces())) {
        rule.prepare(emptyMap())
        println(rule.show())
    }
}
