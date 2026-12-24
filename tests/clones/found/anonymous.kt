package found.anonymous

interface Task {
    fun run(names: List<String>): Int
}

fun first(): Task = object : Task {
    var seen = 0

    override fun run(names: List<String>): Int {
        for (name in names.filter { it.isNotEmpty() }) {
            seen += name.trim().length * 2 + name.count { it == 'a' }
            if (seen > 100) seen = seen / 2 + name.length
        }
        return seen + 1
    }
}

fun second(limit: Int): Task {
    println(limit)
    return object : Task {
        var seen = 5

        override fun run(names: List<String>): Int {
            for (name in names.filter { it.isNotEmpty() }) {
                seen += name.trim().length * 2 + name.count { it == 'a' }
                if (seen > 100) seen = seen / 2 + name.length
            }
            return seen - limit
        }
    }
}

fun main() {
    println(listOf<Any>(Task::run, ::first, ::second))
}
