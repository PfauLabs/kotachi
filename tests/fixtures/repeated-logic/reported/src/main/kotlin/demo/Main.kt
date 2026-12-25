package demo

fun main() {
    println(listOf(minutes("5m"), hours("2h"), days("1d")))
    println(path("My Files", slug("a b")))
    println(report(listOf("a;b"), "Title"))
    println(export(listOf("a;b")))
    println(Mails("m").send(listOf("a")) + Pages("p").send(listOf("a")))
}
