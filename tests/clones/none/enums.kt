package none.enums

private val log = ArrayList<String>()

// Enums cannot extend a class that would hold what they share.
enum class Fruit(private val code: String, private val rank: Int, private val tag: String) {
    APPLE("a", 1, "x"), PEAR("p", 2, "y");

    fun label(): String = code.trim() + rank.plus(1) + tag.trim() + code.length + tag.length + rank
}

enum class Stone(private val code: String, private val rank: Int, private val tag: String) {
    RUBY("r", 1, "x"), OPAL("o", 2, "y");

    fun label(): String = code.trim() + rank.plus(1) + tag.trim() + code.length + tag.length + rank
}

fun main() {
    log += Fruit.APPLE.label() + Fruit.PEAR.label() + Stone.RUBY.label() + Stone.OPAL.label()
    println(log)
}
