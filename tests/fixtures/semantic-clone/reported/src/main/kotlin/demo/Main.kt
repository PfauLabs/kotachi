package demo

fun main() {
    println(align("a,bb", ","))
    println(Table().pad("a;bb", ";"))
    println(Other().render("a;bb", ";"))
}
