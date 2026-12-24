package found.literals

fun minutes(text: String): Int? {
    val at = text.indexOf('m')
    if (at <= 0) return null
    val digits = text.substring(0, at).trim().filter { it.isDigit() }
    return digits.toIntOrNull()?.let { it * 60 }
}

fun hours(text: String): Int? {
    val at = text.indexOf('h')
    if (at <= 0) return null
    val digits = text.substring(0, at).trim().filter { it.isDigit() }
    return digits.toIntOrNull()?.let { it * 3600 }
}

fun main() {
    println(listOf<Any>(::minutes, ::hours))
}
