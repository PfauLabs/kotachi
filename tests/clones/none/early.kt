package none.early

class User(val name: String)

private fun pick(isSet: Boolean, text: String): String =
    if (isSet) text.trim().lowercase().padStart(10).replace(" ", "_") else "none".trim().uppercase().padStart(8)

// The call would read `user.name` before the check.
fun show(user: User?): String {
    val out = if (user != null) {
        user.name.trim().lowercase().padStart(10).replace(" ", "_")
    } else {
        "none".trim().uppercase().padStart(8)
    }
    return "[$out]"
}

private fun clean(value: String, fallback: String): String = try {
    value.trim().lowercase().replace(" ", "-").padStart(10).ifEmpty { fallback.trim().uppercase() }
} catch (_: Exception) {
    fallback.trim().uppercase().padStart(8)
}

// `readln` fails outside of the `try` then.
fun ask(fallback: String): String {
    val answer = try {
        readln().trim().lowercase().replace(" ", "-").padStart(10).ifEmpty { fallback.trim().uppercase() }
    } catch (_: Exception) {
        fallback.trim().uppercase().padStart(8)
    }
    return "[$answer]"
}

private fun repeatWhile(isOn: Boolean, text: StringBuilder): String {
    while (isOn) {
        text.append("x").append("-").append(text.length)
    }
    return text.toString().trim().lowercase()
}

fun poll(text: StringBuilder): String {
    while (readln().isNotEmpty()) {
        text.append("x").append("-").append(text.length)
    }
    return text.toString().trim().lowercase()
}

fun main() {
    println(listOf<Any>(::show, ::ask, ::poll, pick(true, "a"), clean("a", "b"), repeatWhile(false, StringBuilder())))
}
