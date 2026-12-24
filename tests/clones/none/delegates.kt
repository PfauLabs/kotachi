package none.delegates

class Client {
    fun send(path: String, body: String, isUrgent: Boolean): Int = path.length + body.length + if (isUrgent) 1 else 0

    // `send` is the shared code already.
    fun create(id: String, kind: String): Int =
        send("/items/" + id.trim().lowercase(), "id=" + id.trim() + "&kind=" + kind.trim().lowercase(), true)

    fun delete(id: String, kind: String): Int =
        send("/items/" + id.trim().lowercase(), "id=" + id.trim() + "&kind=" + kind.trim().lowercase(), false)
}

fun main() {
    println(listOf<Any>(Client::send, Client::create, Client::delete))
}
