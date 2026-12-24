package found.hidden

class Store {
    private fun clean(names: List<String>): List<String> =
        names.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().sorted().take(10)

    fun all(names: List<String>): Int = clean(names).size
}

class Shop {
    private fun tidy(items: List<String>): List<String> =
        items.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().sorted().take(10)

    fun all(items: List<String>): Int = tidy(items).size + 1
}

fun main() {
    println(Store().all(listOf("a")) + Shop().all(listOf("b")))
}
