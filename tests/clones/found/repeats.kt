package found.repeats

data class User(val first: String, val last: String) {
    fun fullName(): String = (first.trim() + " " + last.trim()).lowercase().replaceFirstChar { it.uppercase() }
}

internal fun slug(text: String): String = text.trim().lowercase().replace(" ", "-").replace("_", "-").take(40)

fun path(user: User, folder: String): String {
    println(user)
    return "/" + folder.trim().lowercase().replace(" ", "-").replace("_", "-").take(40) + "/index"
}

fun greeting(user: User): String =
    "Hello, " + (user.first.trim() + " " + user.last.trim()).lowercase().replaceFirstChar { it.uppercase() } + "!"

fun main() {
    println(listOf<Any>(::slug, User::fullName, ::path, ::greeting))
}
