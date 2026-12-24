package found.survivor

class Table {
    fun pad(text: String): String = text.trim().lowercase().replace(" ", "*").replace("_", "*").padStart(8).take(44)
}

fun align(text: String): String = text.trim().lowercase().replace(" ", "*").replace("_", "*").padStart(8).take(44)

// Can call `align`, which stays, and not `Table.pad`, which goes.
fun wrap(folder: String): String =
    "/" + folder.trim().lowercase().replace(" ", "*").replace("_", "*").padStart(8).take(44) + "/out"

fun main() {
    println(listOf<Any>(Table::pad, ::align, ::wrap))
}
