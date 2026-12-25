package io.pfaulabs.kotachi.clones

/** The same statements in several functions; [parts] are places that have only some of them. */
internal class Cluster(
    val best: Run,
    val others: List<Run>,
    val differences: List<Difference>,
    val parts: List<Run> = emptyList(),
) {
    val places: List<Place> get() = listOf(best.a, best.b) + others.map { it.b }

    fun has(place: Place): Boolean = places.any { it.isSame(place) || it.holds(place) }

    fun with(run: Run): Cluster = Cluster(best, others, differences, parts + run)
}

/** The blocks that the functions of [pairs] share; [canShare] tells whether one function can serve all of a list. */
internal fun findBlocks(pairs: List<Pair<Tree, Tree>>, canShare: (List<Tree>) -> Boolean): List<Cluster> {
    val runs = pairs.flatMap { [a, b] -> runs(a, b) }.sortedByDescending { it.shared.size }
    val clusters = ArrayList<Cluster>()
    for (run in runs) {
        val [atA, atB] = listOf(run.a, run.b).map { place -> clusters.indexOfFirst { it.has(place) } }
        val known = maxOf(atA, atB)
        when {
            known < 0 -> clusters += settle(run, runs, canShare)

            // The larger runs came first: this one is a part of one, or another pair of its copies.
            atA >= 0 && atB >= 0 -> Unit

            else -> {
                val part = if (atA >= 0) run else Run(run.b, run.a, run.shared, run.outputs)
                val functions =
                    clusters[known].let { cluster -> cluster.places + cluster.parts.map { it.b } }.map { it.tree }
                if (part.b.tree !in functions) {
                    clusters[known] = clusters[known].with(part)
                }
            }
        }
    }
    return clusters
}

/** The clusters of the same functions are one finding: the largest, and the others that they share. */
internal fun List<Cluster>.byFunctions(): List<List<Cluster>> =
    groupBy { cluster -> cluster.places.map { it.tree.decl.key }.toSortedSet().joinToString() }.values.toList()

/** [best] with the other places that one function with the same parameters serves. */
private fun settle(best: Run, runs: List<Run>, canShare: (List<Tree>) -> Boolean): Cluster {
    val others = ArrayList<Run>()
    var differences = best.shared.differences
    val places = arrayListOf(best.a, best.b)
    val linked = runs.filter { run -> listOf(run.a, run.b).any { it.isSame(best.a) || it.isSame(best.b) } }
        .flatMap { listOf(it.a, it.b) }
    for (place in linked) {
        if (places.any { it.isSame(place) } || !canShare((places + place).map { it.tree }.distinct())) {
            continue
        }

        val run = runs(best.a.tree, place.tree).firstOrNull { it.a == best.a && it.b.isSame(place) } ?: continue
        val all = differences.with(run.shared.differences)
        val isWorthIt = listOf(run, best).all { isWorthIt(it.shared, all, it.outputs) }
        if (isWorthIt && canHold((places + place).map { it.tree }.distinct(), all)) {
            differences = all
            others += run
            places += run.b
        }
    }

    return Cluster(best, others.sortedWith(compareBy({ it.b.tree }, { it.b.first.index })), differences)
}
