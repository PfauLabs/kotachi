package found.types

class Cat(val name: String)
class Dog(val name: String)

fun cats(all: List<Any>): List<Cat> {
    val found = all.filterIsInstance<Cat>()
    println("found " + found.size.toString().padStart(3) + " of " + all.size)
    return found.reversed().take(5).also { println(it.size) }.drop(1)
}

fun dogs(all: List<Any>): List<Dog> {
    val found = all.filterIsInstance<Dog>()
    println("found " + found.size.toString().padStart(3) + " of " + all.size)
    return found.reversed().take(5).also { println(it.size) }.drop(1)
}

fun main() {
    println(listOf<Any>(::cats, ::dogs))
}
