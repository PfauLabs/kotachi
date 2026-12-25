package found.access

class Head(val name: String, val size: Int)

class Body(val head: Head)

fun ofHead(head: Head, out: StringBuilder) {
    out.append("head")
    if (head.name.isNotBlank()) {
        val words = head.name.trim().split(" ").filter { it.length > 2 }
        for (word in words) out.append(word.lowercase()).append(head.size)
    }
}

// Gets to the same values another way.
fun ofBody(body: Body, out: StringBuilder): Int {
    if (body.head.name.isNotBlank()) {
        val words = body.head.name.trim().split(" ").filter { it.length > 2 }
        for (word in words) out.append(word.lowercase()).append(body.head.size)
    }
    return out.length
}

fun main() {
    println(listOf<Any?>(ofHead(Head("a", 1), StringBuilder()), ofBody(Body(Head("a", 1)), StringBuilder())))
}
