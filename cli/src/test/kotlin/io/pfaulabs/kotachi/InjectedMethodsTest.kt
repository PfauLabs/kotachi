package io.pfaulabs.kotachi

import io.pfaulabs.kotachi.rules.InjectedMethods
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InjectedMethodsTest {
    @Test
    fun `detects suspend functions, multi-arg forwarding lambdas, SAM wrappers, and this references`(
        @TempDir root: Path,
    ) {
        writeFile(root, "src/main/kotlin/demo/App.kt", POSITIVE_CASES)

        val program = extractTestProgram(root)
        val findings = InjectedMethods.check(program)

        assertEquals(3, findings.size, findings.toString())
        assertTrue(findings.any { "constructor `AsyncWorker`" in it.message && "`demo.Client`" in it.message })
        assertTrue(findings.any { "constructor `SamWorker`" in it.message && "`demo.Client`" in it.message })
        assertTrue(findings.any { "constructor `SelfSink`" in it.message && "`demo.Host`" in it.message })
    }

    @Test
    fun `stays silent on functional receivers, unbound or static refs, reordered args, enums, and lambda-param calls`(
        @TempDir root: Path,
    ) {
        writeFile(root, "src/main/kotlin/demo/App.kt", NEGATIVE_CASES)

        val program = extractTestProgram(root)
        val findings = InjectedMethods.check(program)

        assertTrue(findings.isEmpty(), "expected no findings but got: $findings")
    }
}

private val POSITIVE_CASES = """
    package demo

    import java.util.function.BooleanSupplier
    import java.util.function.Function

    class Client {
        suspend fun ready(): Boolean = true
        suspend fun fetch(id: String, limit: Int): String = "${'$'}id:${'$'}limit"
        fun alive(): Boolean = true
        fun format(x: Int): String = x.toString()
    }

    class AsyncWorker(
        private val ready: suspend () -> Boolean,
        private val fetch: suspend (String, Int) -> String,
    ) {
        suspend fun work(): String = if (ready()) fetch("a", 1) else ""
    }

    class SamWorker(
        private val alive: BooleanSupplier,
        private val format: Function<Int, String>,
    ) {
        fun work(): String = if (alive.asBoolean) format.apply(1) else ""
    }

    class SelfSink(
        private val open: () -> Boolean,
        private val flush: (String) -> Unit,
    ) {
        fun run() {
            if (open()) {
                flush("x")
            }
        }
    }

    class Host {
        fun isOpen(): Boolean = true
        fun flush(msg: String) {
            println(msg)
        }

        fun build(): SelfSink = SelfSink(this::isOpen, ::flush)
        fun buildLambda(): SelfSink = SelfSink({ isOpen() }, { flush(it) })
    }

    suspend fun runAll() {
        val c = Client()
        AsyncWorker(c::ready) { a, b -> c.fetch(a, b) }.work()
        SamWorker(BooleanSupplier { c.alive() }, Function { c.format(it) }).work()
        Host().build().run()
        Host().buildLambda().run()
    }
""".trimIndent()

private val NEGATIVE_CASES = """
    package demo

    import java.time.Instant
    import java.util.function.Supplier

    class Item(val name: String) {
        fun ok(): Boolean = name.isNotEmpty()
        fun pair(a: String, b: String): String = a + b

        companion object {
            fun one(): Int = 1
            fun two(): Int = 2
        }
    }

    class FnReceiverConsumer(
        private val a: () -> String,
        private val b: () -> String,
    ) {
        fun run() = "${'$'}{a()}:${'$'}{b()}"
    }

    class ClockUser(
        private val ms: () -> Long,
        private val ns: () -> Long,
        private val now: () -> Instant,
    ) {
        fun run() = "${'$'}{ms()}:${'$'}{ns()}:${'$'}{now()}"
    }

    class CompanionUser(
        private val a: () -> Int,
        private val b: () -> Int,
    ) {
        fun run() = a() + b()
    }

    class UnboundUser(
        private val a: (Item) -> Boolean,
        private val b: (Item) -> Boolean,
    ) {
        fun run(item: Item) = a(item) && b(item)
    }

    class ReorderedUser(
        private val a: (String, String) -> String,
        private val b: (String, String) -> String,
    ) {
        fun run() = a("x", "y") + b("x", "y")
    }

    class SafeCallUser(
        private val a: () -> Boolean?,
        private val b: () -> Boolean?,
    ) {
        fun run() = "${'$'}{a()}:${'$'}{b()}"
    }

    enum class Mode(
        val a: () -> Boolean,
        val b: () -> Boolean,
    ) {
        DEFAULT({ true }, { false }),
    }

    fun main() {
        val supplier = Supplier { "ok" }
        FnReceiverConsumer(supplier::get, supplier::get).run()
        val fn: () -> String = { "ok" }
        FnReceiverConsumer(fn::invoke, fn::invoke).run()
        ClockUser(System::currentTimeMillis, System::nanoTime, Instant::now).run()
        CompanionUser(Item.Companion::one, Item.Companion::two).run()
        UnboundUser(Item::ok) { it.ok() }.run(Item("a"))
        val item = Item("a")
        ReorderedUser({ x, y -> item.pair(y, x) }, { x, y -> item.pair(x, y) }).run()
        val nullable: Item? = item
        SafeCallUser({ nullable?.ok() }, { nullable?.ok() }).run()
        Mode.DEFAULT.a()
    }
""".trimIndent()
