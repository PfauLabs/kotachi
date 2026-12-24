package none.versions

object ParserV1 {
    fun parse(text: String): Map<String, String> {
        val lines = text.split(";").map { it.trim() }.filter { it.isNotEmpty() }
        return lines.associate { it.substringBefore("=").lowercase() to it.substringAfter("=").trim() }
    }
}

object ParserV2 {
    fun parse(text: String): Map<String, String> {
        val lines = text.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return lines.associate { it.substringBefore("=").lowercase() to it.substringAfter("=").trim() }
    }
}

fun main() {
    println(listOf<Any>(ParserV1::parse, ParserV2::parse))
}
