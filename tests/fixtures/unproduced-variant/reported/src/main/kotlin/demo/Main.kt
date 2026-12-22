package demo

fun main() {
    println(describe(probe("host")))
    println(paint(Shade.DARK))
    println(label(Kind.valueOf("A")))
    println(show(load(1)))
    // A check inside an argument is a check too.
    println(listOf(load(2)).count { it is Stale })
}
