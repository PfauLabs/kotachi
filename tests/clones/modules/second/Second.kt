package modules.second

import modules.core.log
import modules.models.User

// `:core` does not know `User`: the shared function goes to `:models`.
fun formatSecond(user: User): String =
    (user.first.trim() + " " + user.last.trim()).lowercase().replace(" ", "-").padStart(12).take(40)

fun main() {
    log(formatSecond(User("a", "b")))
}
