package found.renames

class Mail(val address: String) {
    fun open(): String = "mail $address"

    fun close(): Int = address.length
}

class Chat(val address: String) {
    fun open(): String = "chat $address"

    fun close(): Int = address.length + 1
}

// `Chat` for `Mail` is one difference, whatever the code does with it.
fun mail(address: String): String {
    val target = Mail(address.trim().lowercase())
    val text = target.open().padEnd(20).take(30)
    if (target.close() > 9) return text.uppercase()
    if (text.startsWith(address)) return text.removePrefix(address).trim()
    return text + target.close()
}

fun chat(address: String): String {
    val target = Chat(address.trim().lowercase())
    val text = target.open().padEnd(20).take(30)
    if (target.close() > 9) return text.uppercase()
    if (text.startsWith(address)) return text.removePrefix(address).trim()
    return text + target.close()
}

fun main() {
    println(listOf<Any?>(mail("a"), chat("a")))
}
