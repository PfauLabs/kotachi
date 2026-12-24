package demo

// Reported: the three differ in a letter and a number.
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

fun days(source: String): Int? {
    val end = source.indexOf('d')
    if (end <= 0) return null
    val number = source.substring(0, end).trim().filter { it.isDigit() }
    return number.toIntOrNull()?.let { it * 86400 }
}
