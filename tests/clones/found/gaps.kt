package found.gaps

fun load(name: String, log: MutableList<String>): Int {
    log += "load"
    val path = name.trim().removePrefix("/").replace("//", "/")
    if (path.isEmpty() || path.length > 200) error("no path in $name")
    if (path.startsWith(name) && path.count { it == '/' } > 9) println(path.uppercase())
    log += path
    val depth = path.split("/").filter { it != "." }.size
    val names = path.split("/").filter { it != ".." }.joinToString(":").trim()
    println(depth)
    return depth * 7 + names.length
}

// The same block, with a line in the middle.
fun store(name: String, log: MutableList<String>): String {
    val path = name.trim().removePrefix("/").replace("//", "/")
    if (path.isEmpty() || path.length > 200) error("no path in $name")
    if (path.startsWith(name) && path.count { it == '/' } > 9) println(path.uppercase())
    println("store")
    log += path
    val depth = path.split("/").filter { it != "." }.size
    val names = path.split("/").filter { it != ".." }.joinToString(":").trim()
    return "at $depth $names"
}

fun main() {
    println(listOf<Any?>(load("a", ArrayList()), store("a", ArrayList())))
}
