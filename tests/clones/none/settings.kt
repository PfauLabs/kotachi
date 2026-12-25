package none.settings

class Schema {
    val lines = ArrayList<String>()

    fun field(name: String, type: String, most: Int = 1) {
        lines += "$name:$type:$most"
    }

    fun group(name: String, body: Schema.() -> Unit) {
        lines += name
        body()
    }
}

fun schema(body: Schema.() -> Unit): Schema = Schema().apply(body)

// Two lists of constants, which say what each one is.
fun userSchema(): Schema = schema {
    field("id", "string", 36)
    field("name", "string", 200)
    group("address") {
        field("street", "string", 100)
        field("city", "string", 100)
        field("zip", "string", 10)
    }
    field("age", "int")
}

fun shopSchema(): Schema = schema {
    field("id", "string", 36)
    field("name", "string", 200)
    group("address") {
        field("street", "string", 100)
        field("city", "string", 100)
        field("zip", "string", 10)
    }
    field("open", "boolean")
}

fun main() {
    println(listOf<Any?>(userSchema().lines, shopSchema().lines))
}
