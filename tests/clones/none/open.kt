package none.open

open class Base(val prefix: String) {
    // A subclass can have another body.
    open fun title(name: String): String =
        (prefix + name.trim()).lowercase().replace(" ", "-").padStart(12).uppercase().take(40)
}

class Page : Base("page") {
    override fun title(name: String): String = "page"
}

fun head(base: Base, name: String): String =
    "[" + (base.prefix + name.trim()).lowercase().replace(" ", "-").padStart(12).uppercase().take(40) + "]"

fun main() {
    println(listOf(Page().title("a"), head(Page(), "b")))
}
