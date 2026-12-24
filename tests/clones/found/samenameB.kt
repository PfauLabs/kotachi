package found.samename

private fun normalize(text: String): String = text.trim().lowercase().replace(" ", "-").replace("_", "-").padStart(12)

fun two(text: String): String = normalize(text)
