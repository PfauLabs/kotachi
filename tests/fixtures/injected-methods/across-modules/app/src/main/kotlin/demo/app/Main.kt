package demo.app

import demo.core.Shipper

class CoreLink(private val addr: String) {
    fun ready(): Boolean = addr.isNotEmpty()
    fun send(msg: String): Boolean = msg.isNotEmpty()
}

fun main() {
    val link = CoreLink("core:2107")
    Shipper(link::ready, link::send).ship("hi")
}
