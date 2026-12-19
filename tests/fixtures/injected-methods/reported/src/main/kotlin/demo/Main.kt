package demo

import java.util.concurrent.CompletableFuture
import java.util.function.BooleanSupplier
import java.util.function.Consumer

data class Batch(val events: List<String>, val sentAt: Long = 0)

class CoreLink(private val address: String) {
    fun ready(): Boolean = address.isNotEmpty()

    fun send(batch: Batch): CompletableFuture<Boolean> =
        CompletableFuture.completedFuture(batch.events.isNotEmpty())

    fun sendFlagged(batch: Batch, force: Boolean): CompletableFuture<Boolean> =
        CompletableFuture.completedFuture(force || batch.events.isNotEmpty())
}

class Shipper(
    private val ready: () -> Boolean,
    private val send: (Batch) -> CompletableFuture<Boolean>,
    private val now: () -> Long,
) {
    fun ship(events: List<String>) {
        if (!ready()) {
            return
        }

        send(Batch(events, now())).join()
    }
}

class Forwarder(
    private val ready: () -> Boolean,
    private val send: (Batch) -> CompletableFuture<Boolean>,
) {
    fun push(events: List<String>) {
        if (ready()) {
            send(Batch(events)).join()
        }
    }
}

class Database {
    fun connected(): Boolean = true
    fun write(line: String) {
        println(line)
    }
}

class DbWriter(
    private val connected: BooleanSupplier,
    private val write: Consumer<String>,
) {
    fun record(line: String) {
        if (connected.asBoolean) {
            write.accept(line)
        }
    }
}

class Service(private val db: Database) {
    fun run() {
        DbWriter(this.db::connected, this.db::write).record("ok")
    }
}

class Scheduler {
    fun runSync(owner: String, task: Runnable) = task.run()
    fun runAsync(owner: String, task: Runnable) = task.run()
}

class Dispatcher(
    private val onMain: (() -> Unit) -> Unit,
    private val offMain: (() -> Unit) -> Unit,
) {
    fun dispatch(task: () -> Unit) {
        offMain { onMain(task) }
    }
}

object Registry {
    val worlds: Map<Int, String> = mapOf(1 to "world")
    val materials: Map<String, Int> = mapOf("diamond" to 7)
}

class StoreReader(
    private val worldName: (Int) -> String?,
    private val materialIds: () -> Collection<Int>,
) {
    fun describe(): String = "${worldName(1)} ${materialIds().size}"
}

fun main() {
    val link = CoreLink("core:2107")
    Shipper(link::ready, link::send, System::currentTimeMillis).ship(listOf("hit"))
    Forwarder({ link.ready() }) { link.send(it) }.push(listOf("a"))
    Forwarder(send = { batch -> link.send(batch) }, ready = link::ready).push(listOf("b"))
    Service(Database()).run()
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
