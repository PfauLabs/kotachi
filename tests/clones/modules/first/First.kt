package modules.first

import modules.core.log
import modules.models.User

fun formatFirst(user: User): String =
    (user.first.trim() + " " + user.last.trim()).lowercase().replace(" ", "-").padStart(12).take(40)

fun main() {
    log(formatFirst(User("a", "b")))
}
