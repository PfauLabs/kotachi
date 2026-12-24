package io.pfaulabs.kotachi.clones

/** What a shared function would take for a place where the copies differ; [cost] is in shared expressions, about. */
internal enum class Need(val cost: Int) {
    /** A value the caller has before the call. */
    VALUE(cost = 1),

    /** A member that the classes of both copies have by the same name. */
    MEMBER(cost = 1),

    /** One class in the place of two that the classes of the copies have inside. */
    CLASS(cost = 2),
    TYPE(cost = 2),

    /** A lambda or a function reference. */
    FUNCTION(cost = 3),

    /** Statements that only one copy has. */
    STEP(cost = 5),

    /** No parameter can carry it. */
    IMPOSSIBLE(cost = 1000),
}

/** The type of `null`. */
internal const val NULL_TYPE = "kotlin.Nothing?"

/** One place where two pieces of code differ; [a] or [b] is null when only the other has code there. */
internal data class Difference(
    val need: Need,
    val a: Node?,
    val b: Node?,
    val textA: String,
    val textB: String,
    /** Equal for places that one parameter serves. */
    val meaning: String,
    /** A type that the code asks for at run time, as in `is T` and `T::class`. */
    val isReified: Boolean = false,
) {
    /** The type of the value or the result, nullable when it is in one of the copies. */
    val type: String
        get() {
            val types = listOfNotNull(a?.type, b?.type)
            val known = types.firstOrNull { it != NULL_TYPE } ?: "value"
            return shortType(if (types.any { it.endsWith("?") }) nullable(known) else known)
        }
}

private fun nullable(type: String): String = when {
    type.endsWith("?") -> type
    "->" in type -> "($type)?"
    else -> "$type?"
}

/** What two pieces of code have in common. */
internal class Shared(
    /** Expressions that both have. */
    val size: Int,
    val logic: Int,
    /** One for each parameter that a function for both would take besides [inputs]. */
    val differences: List<Difference>,
    /** Locals from outside the compared code that stand for one another. */
    val inputs: Set<Pair<Int, Int>>,
    /** Locals of the first copy by those of the second, bound inside the compared code. */
    val bound: Map<Int, Int>,
) {
    val cost: Int get() = differences.totalCost()
}

/** A base class with many members, or several classes that move, cost little more than one. */
private const val MAX_SHARED_COST = 3

internal fun List<Difference>.totalCost(): Int = params.sumOf { it.need.cost } +
    listOf(Need.MEMBER, Need.CLASS).sumOf { need -> minOf(count { it.need == need } * need.cost, MAX_SHARED_COST) }

/** Those that become parameters of a function. */
internal val List<Difference>.params: List<Difference> get() = filter {
    it.need != Need.MEMBER && it.need != Need.CLASS
}

/** [this] with what [more] needs too, both seen from one first copy. */
internal fun List<Difference>.with(more: List<Difference>): List<Difference> {
    val all = toMutableList()
    for (difference in more) {
        val at = all.indexOfFirst { it.isSamePlace(difference) }
        when {
            at < 0 -> all += difference
            all[at].need < difference.need -> all[at] = difference
        }
    }

    return all
}

private fun Difference.isSamePlace(other: Difference): Boolean = when {
    need == Need.TYPE && other.need == Need.TYPE -> textA == other.textA
    a == null || other.a == null -> a == other.a && meaning == other.meaning
    else -> a == other.a
}

private val TYPE_WORD = Regex("""[\w$.]*[\w$]|\W""")

/** `A` and `B` for `Map<A, List<A>>` and `Map<B, List<B>>`; the whole types when more than one name differs. */
internal fun differingPart(a: String, b: String): Pair<String, String> {
    val wordsA = TYPE_WORD.findAll(a).map { it.value }.toList()
    val wordsB = TYPE_WORD.findAll(b).map { it.value }.toList()
    val differing = wordsA.zip(wordsB).filter { (x, y) -> x != y }.distinct()
    return differing.singleOrNull()?.takeIf { wordsA.size == wordsB.size } ?: (a to b)
}
