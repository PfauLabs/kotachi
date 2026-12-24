package demo

fun slug(text: String): String = text.trim().lowercase().replace(" ", "-").replace("_", "-").take(40)

// Reported: it writes `slug(folder)` out.
fun path(folder: String, name: String): String {
    println(name)
    return "/" + folder.trim().lowercase().replace(" ", "-").replace("_", "-").take(40) + "/" + name
}
