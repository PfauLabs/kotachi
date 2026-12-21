package demo

fun main() {
    println(render("a", bold = false))
    println(render("b", bold = false))
    println(recall("q"))
    println(outer("x"))
    println(mode("m", Mode.FAST))
    println(pick("p", strict = true))
    println(pick("p", strict = false))
    println(retry("r"))
}
