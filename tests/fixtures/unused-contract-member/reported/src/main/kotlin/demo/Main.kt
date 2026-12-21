package demo

fun main() {
    val store: Store = DiskStore()
    store.save("a")
    println(DiskStore().size())
    val shape: Shape = Square()
    println(shape.area())
}
