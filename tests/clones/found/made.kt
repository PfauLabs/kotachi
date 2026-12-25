package found.made

private fun settings(name: String): MutableMap<String, String> {
    val all = LinkedHashMap<String, String>()
    all["name"] = name.trim().lowercase()
    all["home"] = System.getProperty("user.home").removeSuffix("/")
    all["mode"] = "strict"
    return all
}

// Makes the same map and goes on with it.
fun start(name: String): Int {
    println("start")
    val all = LinkedHashMap<String, String>()
    all["name"] = name.trim().lowercase()
    all["home"] = System.getProperty("user.home").removeSuffix("/")
    all["mode"] = "strict"
    println(all.size)
    return all.values.sumOf { it.length }
}

fun main() {
    println(listOf<Any?>(settings("a"), start("a")))
}
