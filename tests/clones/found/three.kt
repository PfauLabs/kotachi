package found.three

// One finding for the three, not one for each pair.
class Clean {
    val rule = Regex("[a-z]+").findAll("a b c").map { it.value.trim().uppercase() }.toSet()
}

class Strict {
    val rule = Regex("[a-z]+").findAll("a b c").map { it.value.trim().uppercase() }.toSet()
}

object Known {
    val rule = Regex("[a-z]+").findAll("a b c").map { it.value.trim().uppercase() }.toSet()
}

fun main() {
    println(listOf<Any?>(Clean().rule, Strict().rule, Known.rule))
}
