package demo

// `SKIPPED` is reported: there is a branch for it and nothing returns it.
enum class Status { DONE, FAILED, SKIPPED }

fun probe(host: String): Status = if (host.isEmpty()) Status.FAILED else Status.DONE

fun describe(status: Status): String = when (status) {
    Status.DONE -> "done"
    Status.FAILED -> "failed"
    Status.SKIPPED -> "skipped"
}

// Not reported: nothing checks for `PALE`.
enum class Shade { DARK, PALE }

fun paint(shade: Shade): String = shade.name

// Not reported: `valueOf` produces every entry.
enum class Kind { A, B }

fun label(kind: Kind): String = if (kind == Kind.B) "b" else "other"

// `Stale` and `Empty` are reported.
sealed interface Page

data class Full(val id: Int) : Page

data class Stale(val id: Int) : Page

data object Empty : Page

fun load(id: Int): Page = Full(id)

fun show(page: Page): String = when (page) {
    is Full -> "full ${page.id}"
    is Stale -> "stale ${page.id}"
    Empty -> "empty"
}
