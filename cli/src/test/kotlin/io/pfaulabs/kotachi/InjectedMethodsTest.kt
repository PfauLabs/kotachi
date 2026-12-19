package io.pfaulabs.kotachi

import io.pfaulabs.kotachi.rules.InjectedMethods
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InjectedMethodsTest {
    @Test
    fun `detects suspend functions, adapting lambdas, object singletons, SAM wrappers, and this refs`(
        @TempDir root: Path,
    ) {
        writeFile(root, "src/main/kotlin/demo/App.kt", POSITIVE_CASES)

        val program = extractTestProgram(root)
        val findings = InjectedMethods.check(program)

        assertEquals(5, findings.size, findings.toString())
        assertTrue(findings.any { "constructor `AsyncWorker`" in it.message && "`demo.Client`" in it.message })
        assertTrue(findings.any { "constructor `SamWorker`" in it.message && "`demo.Client`" in it.message })
        assertTrue(findings.any { "constructor `SelfSink`" in it.message && "`demo.Host`" in it.message })
        assertTrue(findings.any { "constructor `Dispatcher`" in it.message && "`demo.Scheduler`" in it.message })
        assertTrue(findings.any { "constructor `StoreReader`" in it.message && "`demo.Registry`" in it.message })
    }

    @Test
    fun `stays silent on holders, multi-collaborator lambdas, external mutations, service locators, and safe calls`(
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

    class Scheduler {
        fun runSync(owner: String, task: Runnable) = task.run()
        fun runAsync(owner: String, task: Runnable) = task.run()
    }

    object Registry {
        val worlds: Map<Int, String> = mapOf(1 to "world")
        val materials: Map<String, Int> = mapOf("diamond" to 7)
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

    class Dispatcher(
        private val onMain: (() -> Unit) -> Unit,
        private val offMain: (() -> Unit) -> Unit,
    ) {
        fun dispatch(task: () -> Unit) {
            offMain { onMain(task) }
        }
    }

    class StoreReader(
        private val worldName: (Int) -> String?,
        private val materialIds: () -> Collection<Int>,
    ) {
        fun describe(): String = "${'$'}{worldName(1)} ${'$'}{materialIds().size}"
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
        val scheduler = Scheduler()
        Dispatcher(
            onMain = { task -> scheduler.runSync("demo", Runnable { task() }) },
            offMain = { task -> scheduler.runAsync("demo", Runnable { task() }) },
        ).dispatch {}
        StoreReader(
            worldName = { Registry.worlds[it] },
            materialIds = { Registry.materials.values },
        ).describe()
    }
""".trimIndent()

private val NEGATIVE_CASES = """
    package demo

    import java.time.Instant
    import java.util.function.Supplier

    class Item(val name: String) {
        fun ok(): Boolean = name.isNotEmpty()
        fun consume(other: Helper): String = name + other.tag
        fun render(text: String): String = "${'$'}name:${'$'}text"

        companion object {
            fun one(): Int = 1
            fun two(): Int = 2
        }
    }

    class Helper(val tag: String) {
        fun normalize(text: String): String = text.trim()

        companion object {
            fun getInstance(): Helper = Helper("global")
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

    class SafeCallUser(
        private val a: () -> Boolean?,
        private val b: () -> Boolean?,
    ) {
        fun run() = "${'$'}{a()}:${'$'}{b()}"
    }

    class PureActionHolder(
        val onFirst: () -> Boolean,
        val onSecond: () -> String,
    )

    class MultiCollabUser(
        private val a: (String) -> String,
        private val b: () -> String,
    ) {
        fun run(): String = a("x") + b()
    }

    class MutatingPanel(private val item: Item) {
        private var dismissed: Boolean = false

        fun build(): Banner = Banner(
            render = { item.render(it) },
            onDismiss = {
                dismissed = true
                item.render("none")
            },
        )
    }

    class Banner(
        private val render: (String) -> String,
        private val onDismiss: () -> String,
    ) {
        fun close(): String = render("open") + onDismiss()
    }

    class LocatorUser(
        private val a: () -> String,
        private val b: () -> String,
    ) {
        fun run(): String = a() + b()
    }

    class SameMethodPresets(
        private val header: () -> String,
        private val footer: () -> String,
    ) {
        fun run(): String = header() + footer()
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
        val helper = Helper("h")
        val nullable: Item? = item
        SafeCallUser({ nullable?.ok() }, { nullable?.ok() }).run()
        val actions = PureActionHolder(item::ok) { item.render("hi") }
        actions.onFirst()
        MultiCollabUser({ item.render(helper.normalize(it)) }, { item.consume(helper) }).run()
        MutatingPanel(item).build().close()
        LocatorUser(
            { Helper.getInstance().normalize(item.name) },
            { Helper.getInstance().normalize(item.name) },
        ).run()
        SameMethodPresets({ item.render("header") }, { item.render("footer") }).run()
        Mode.DEFAULT.a()
    }
""".trimIndent()
