package demo.core

class Shipper(
    private val ready: () -> Boolean,
    private val send: (String) -> Boolean,
) {
    fun ship(msg: String): Boolean = ready() && send(msg)
}
