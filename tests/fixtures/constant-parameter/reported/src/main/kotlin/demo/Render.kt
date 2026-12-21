package demo

// Reported: `bold` is false at both calls, so the markup is never written.
fun render(text: String, bold: Boolean): String = if (bold) "<b>$text</b>" else text

// Reported: nobody passes `onProgress`.
fun recall(query: String, onProgress: ((Int) -> Unit)? = null): Int {
    onProgress?.invoke(0)
    return query.length
}

// Reported twice: `inner` gets its flag from `outer`, where it is always the default.
fun outer(text: String, trim: Boolean = true): String = inner(text, trim)

fun inner(text: String, trim: Boolean): String = if (trim) text.trim() else text

enum class Mode { FAST, SLOW }

// Reported: always `Mode.FAST`.
fun mode(text: String, mode: Mode): String = when (mode) {
    Mode.FAST -> text
    Mode.SLOW -> text.reversed()
}

fun pick(text: String, strict: Boolean): String = if (strict) text else text.lowercase()

// Not reported: a test passes `true`.
fun retry(text: String, again: Boolean = false): String = if (again) text + text else text
