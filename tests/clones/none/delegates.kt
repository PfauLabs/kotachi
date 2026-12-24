package none.delegates

class Client {
    fun send(path: String, body: String, retries: Int, isUrgent: Boolean): Int =
        path.length + body.length + retries + if (isUrgent) 1 else 0

    fun create(id: String): Int = send("/create/" + id.trim(), "id=" + id.lowercase() + "&kind=new", 3, true)

    fun delete(id: String): Int = send("/delete/" + id.trim(), "id=" + id.lowercase() + "&kind=old", 5, false)
}

fun main() {
    println(listOf<Any>(Client::send, Client::create, Client::delete))
}
