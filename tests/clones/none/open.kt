package none.open

open class Base {
    // A subclass can have another body.
    open fun title(name: String): String = name.trim().lowercase().replace(" ", "-").padStart(12).uppercase()
}

class Page(private val name: String) : Base() {
    override fun title(name: String): String = "page"

    fun head(): String = name.trim().lowercase().replace(" ", "-").padStart(12).uppercase()
}

fun main() {
    println(listOf<Any>(Base::title, Page::title, Page::head))
}
