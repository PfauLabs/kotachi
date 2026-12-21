package demo.testing

import demo.core.Model
import demo.internal.Trace

fun check(rule: (Model) -> Boolean): String {
    val model = Model("order", 1)
    val trace = Trace("order.kt", 3)
    return if (rule(model)) model.name else trace.file
}
