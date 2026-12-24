package io.pfaulabs.kotachi.clones

/** Longer code in a message is cut. */
private const val MAX_TEXT = 40

/** What one copy has at the place, and the other: `"b"` for `"a"`. */
internal fun differenceOf(difference: Difference): String = when {
    difference.a == null && difference.need != Need.TYPE -> "`${short(difference.textB)}` in addition"
    difference.b == null && difference.need != Need.TYPE -> "no `${short(difference.textA)}`"
    else -> shortPair(difference.textA, difference.textB).let { [a, b] -> "`$b` for `$a`" }
}

/** Two long texts from where they differ. */
private fun shortPair(a: String, b: String): Pair<String, String> {
    val same = a.commonPrefixWith(b).length
    val from = if (short(a) == short(b)) (same - MAX_TEXT / 2).coerceAtLeast(0) else 0
    val mark = if (from > 0) "…" else ""
    return short(mark + a.drop(from)) to short(mark + b.drop(from))
}

internal fun short(text: String): String = if (text.length <= MAX_TEXT) text else text.take(MAX_TEXT - 1) + "…"
