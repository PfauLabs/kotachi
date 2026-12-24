package none.mirrored

class Node(var height: Int, var left: Node?, var right: Node?)

fun rotateLeft(root: Node, pivot: Node, first: Node?, second: Node?): Node {
    println("left")
    root.right = pivot
    root.height = maxOf(first?.height ?: 0, second?.height ?: 0) + 1
    pivot.height = maxOf(root.height, second?.height ?: 0) + 1 + root.height.coerceAtLeast(first?.height ?: 0) * 2
    return pivot
}

// The same lines on the other side: one function would take `first` and `second` the wrong way round.
fun rotateRight(root: Node, pivot: Node, first: Node?, second: Node?): Node {
    println("right")
    root.left = pivot
    root.height = maxOf(second?.height ?: 0, first?.height ?: 0) + 1
    pivot.height = maxOf(root.height, first?.height ?: 0) + 1 + root.height.coerceAtLeast(second?.height ?: 0) * 2
    return root
}

fun main() {
    println(listOf<Any>(::rotateLeft, ::rotateRight))
}
