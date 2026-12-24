package found.constants

class Ping {
    fun route(host: String, port: Int): String =
        BASE_ROUTE + "?host=" + host.trim().lowercase() + "&port=" + port.coerceIn(1, 65535).toString().padStart(5)

    private companion object {
        const val BASE_ROUTE = "ping"
    }
}

class Ports {
    // The other constant of that name: a value to pass.
    fun route(host: String, port: Int): String =
        BASE_ROUTE + "?host=" + host.trim().lowercase() + "&port=" + port.coerceIn(1, 65535).toString().padStart(5)

    private companion object {
        const val BASE_ROUTE = "ports"
    }
}

fun main() {
    println(listOf<Any>(Ping::route, Ports::route))
}
