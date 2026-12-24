package found.protects

open class Account(val first: String, val last: String) {
    protected fun fullName(): String = (first.trim() + " " + last.trim()).lowercase().replaceFirstChar { it.uppercase() }

    fun show(): String = fullName()
}

fun greeting(a: Account): String =
    "Hello, " + (a.first.trim() + " " + a.last.trim()).lowercase().replaceFirstChar { it.uppercase() } + "!"

fun main() {
    println(listOf<Any>(Account::show, ::greeting))
}
