package demo

fun main() {
    val report = scan(listOf("a.kt", "b.kt"))
    println("${report.files} files")
    println(route(Point(1, 2)))
    val (left, right) = Pair2("l", "r")
    println(left + right)
    println(Level.LOW.label)
    val cache = HashMap<CacheKey, String>()
    cache[CacheKey("a", 1)] = "x"
    println(cache.size)
    println("done: ${Summary(3, "ok")}")
}
