package found.guards

fun load(path: String, force: Boolean): Int {
    println("load")
    if (!force) {
        if (System.console() == null) error("needs a terminal for ${path.trim()}")
        println("Overwrite ${path.trim().removeSuffix("/")}?")
        val answer = readlnOrNull()?.trim()?.lowercase()
        if (answer != "y" && answer != "yes") return 0
    }
    return path.length
}

// Stops with another value, which stays with the caller.
fun store(path: String, force: Boolean): String {
    if (!force) {
        if (System.console() == null) error("needs a terminal for ${path.trim()}")
        println("Overwrite ${path.trim().removeSuffix("/")}?")
        val answer = readlnOrNull()?.trim()?.lowercase()
        if (answer != "y" && answer != "yes") return "stopped"
    }
    println("store")
    return path.uppercase()
}

fun main() {
    println(listOf<Any?>(load("a", true), store("a", true)))
}
