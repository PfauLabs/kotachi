package io.pfaulabs.kotachi

import io.pfaulabs.kotachi.rules.BlockingInAsync
import io.pfaulabs.kotachi.semantic.ExtractionResult
import io.pfaulabs.kotachi.semantic.Extractor
import io.pfaulabs.kotachi.semantic.ProjectModel
import io.pfaulabs.kotachi.semantic.RefKind
import io.pfaulabs.kotachi.semantic.UnitModel
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BlockingInAsyncFixesTest {
    @Test
    fun `nested coroutine scopes inherit outer IO dispatcher without crossing explicit non-blocking contexts`(
        @TempDir root: Path,
    ) {
        writeFile(root, "src/main/kotlin/demo/NestedScopes.kt", F3_SOURCE)

        val findings = BlockingInAsync.check(extractTestProgram(root, coroutinesSpec())).map { it.message }

        assertEquals(4, findings.size, findings.toString())
        assertTrue(findings.any { "overrideToDefault" in it }, findings.toString())
        assertTrue(findings.any { "launchOnAppScope" in it }, findings.toString())
        assertTrue(findings.any { "flowInsideIo" in it }, findings.toString())
        assertTrue(findings.any { "extStart" in it }, findings.toString())
        for (silent in listOf("nestedTimeout", "nestedScope", "nestedAsync", "nestedLaunch", "nestedNonCancellable")) {
            assertFalse(findings.any { silent in it }, "expected $silent silent, got: $findings")
        }
    }

    @Test
    fun `scope receiver dispatcher resolves CoroutineScope factory and plus while explicit args and params report`(
        @TempDir root: Path,
    ) {
        writeFile(root, "src/main/kotlin/demo/ScopeReceiver.kt", F4_SOURCE)

        val findings = BlockingInAsync.check(extractTestProgram(root, coroutinesSpec())).map { it.message }

        assertEquals(4, findings.size, findings.toString())
        assertTrue(findings.any { "explicitDefaultWins" in it }, findings.toString())
        assertTrue(findings.any { "paramScope" in it }, findings.toString())
        assertTrue(findings.any { "mutableScopeLaunch" in it }, findings.toString())
        assertTrue(findings.any { "mainScopeLaunch" in it }, findings.toString())
        for (silent in listOf("inlineIoScope", "valIoScope", "plusNameScope")) {
            assertFalse(findings.any { silent in it }, "expected $silent silent, got: $findings")
        }
    }

    @Test
    fun `dispatch receiver non_blocking_calls silences ByteArrayOutputStream write without silencing extension copyTo`(
        @TempDir root: Path,
    ) {
        writeFile(root, "src/main/kotlin/demo/Streams.kt", F5_SOURCE)

        val findings = BlockingInAsync.check(extractTestProgram(root, coroutinesSpec())).map { it.message }

        assertEquals(1, findings.size, findings.toString())
        assertTrue(findings.single().contains("copyToFile"), findings.toString())
        assertFalse(findings.any { "writeInMemory" in it }, findings.toString())
    }

    @Test
    fun `non-escaping project wrappers propagate IO and runBlocking while escaping or partial wrappers report`(
        @TempDir root: Path,
    ) {
        writeFile(root, "src/main/kotlin/demo/Wrappers.kt", F6_SOURCE)

        val findings = BlockingInAsync.check(extractTestProgram(root, coroutinesSpec())).map { it.message }

        assertEquals(3, findings.size, findings.toString())
        assertTrue(findings.any { "callLeakyIo" in it }, findings.toString())
        assertTrue(findings.any { "callPartialIo" in it }, findings.toString())
        assertTrue(findings.any { "callOpenIo" in it }, findings.toString())
        for (silent in listOf("callOnIo", "callOnBlocking", "callSoleImpl")) {
            assertFalse(findings.any { silent in it }, "expected $silent silent, got: $findings")
        }
    }

    @Test
    fun `synthetic Java property getters matching blocking_calls are reported unless offloaded`(@TempDir root: Path) {
        writeFile(root, "src/main/kotlin/demo/SyntheticGetters.kt", F19_SOURCE)

        val findings = BlockingInAsync.check(extractTestProgram(root, coroutinesSpec())).map { it.message }

        assertEquals(2, findings.size, findings.toString())
        assertTrue(
            findings.any { "readConn" in it && "java.net.URLConnection.getInputStream" in it },
            findings.toString(),
        )
        assertTrue(
            findings.any { "readStatus" in it && "java.net.HttpURLConnection.getResponseCode" in it },
            findings.toString(),
        )
        assertFalse(findings.any { "readConnOffloaded" in it }, findings.toString())
    }

    @Test
    fun `for-loop returns mark polling and test generic calls record inferredReturnType`(@TempDir root: Path) {
        writeFile(root, "src/main/kotlin/demo/PollingAndService.kt", F8_F11_MAIN_SOURCE)
        writeFile(root, "src/test/kotlin/demo/GenericCallTest.kt", F8_TEST_SOURCE)

        val mainUnit = testProjectModel(root).units.single()
        val testUnit = UnitModel(
            id = ":/test",
            projectPath = ":",
            sourceSet = "test",
            isTest = true,
            isLibrary = false,
            kotlinRoots = listOf("src/test/kotlin"),
            javaRoots = emptyList(),
            resourceRoots = emptyList(),
            generatedRoots = emptyList(),
            classpath = defaultTestClasspath(),
            dependencies = listOf(":/main"),
            friends = listOf(":/main"),
            languageVersion = null,
            apiVersion = null,
            jvmTarget = "17",
            optIns = emptyList(),
            compilerPlugins = emptyList(),
            freeCompilerArgs = emptyList(),
            mainClasses = emptyList(),
            externalArtifacts = emptyList(),
            otherClassesDirs = emptyList(),
        )
        val model = ProjectModel(root.toAbsolutePath().normalize().toString(), null, listOf(mainUnit, testUnit))
        val models = Config.resolveModels(root, Config())
        val result = Extractor(
            model,
            Path.of(System.getProperty("java.home")),
            cacheDir = null,
            semanticModels = models.semanticModels(),
        ).extract()
        val facts = when (result) {
            is ExtractionResult.Ok -> result.facts
            is ExtractionResult.Failed -> error("extraction failed: ${result.errors}")
        }

        val sleepRefs = facts.refs.filter { it.kind == RefKind.CALL && it.to == "ext|java.lang.Thread.sleep" }
        assertTrue(
            sleepRefs.any { it.from?.contains("forReturn") == true && "polling" in it.flags },
            sleepRefs.toString(),
        )
        assertTrue(
            sleepRefs.any { it.from?.contains("forOuterLambdaReturn") == true && "polling" in it.flags },
            sleepRefs.toString(),
        )
        assertTrue(
            sleepRefs.any { it.from?.contains("forInnerLambdaReturn") == true && "polling" !in it.flags },
            sleepRefs.toString(),
        )

        val mockCalls = facts.refs.filter { it.kind == RefKind.CALL && it.to.contains("fakeMock") }
        assertEquals(2, mockCalls.size, mockCalls.toString())
        assertEquals(
            listOf(":/main|class|demo.MyService"),
            mockCalls.mapNotNull { it.inferredReturnType },
            mockCalls.toString(),
        )
    }
}

private fun coroutinesSpec(): TestProjectSpec = TestProjectSpec(
    classpath = listOf(
        Path.of(Class.forName("kotlinx.coroutines.Dispatchers").protectionDomain.codeSource.location.toURI())
            .toAbsolutePath()
            .toString(),
    ),
)

private val F3_SOURCE = """
    package demo

    import kotlinx.coroutines.CoroutineScope
    import kotlinx.coroutines.Dispatchers
    import kotlinx.coroutines.NonCancellable
    import kotlinx.coroutines.async
    import kotlinx.coroutines.coroutineScope
    import kotlinx.coroutines.flow.Flow
    import kotlinx.coroutines.flow.flow
    import kotlinx.coroutines.launch
    import kotlinx.coroutines.runBlocking
    import kotlinx.coroutines.withContext
    import kotlinx.coroutines.withTimeout

    class NestedScopes(private val appScope: CoroutineScope) {
        suspend fun nestedTimeout() = withContext(Dispatchers.IO) {
            withTimeout(1000) { Thread.sleep(10) }
        }

        suspend fun nestedScope() = withContext(Dispatchers.IO) {
            coroutineScope { Thread.sleep(10) }
        }

        suspend fun nestedAsync() = withContext(Dispatchers.IO) {
            async { Thread.sleep(10) }.await()
        }

        suspend fun nestedLaunch() = withContext(Dispatchers.IO) {
            launch { Thread.sleep(10) }
        }

        suspend fun nestedNonCancellable() = withContext(Dispatchers.IO) {
            withContext(NonCancellable) { Thread.sleep(10) }
        }

        fun runBlockingLaunch() = runBlocking {
            launch { Thread.sleep(10) }
        }

        suspend fun overrideToDefault() = withContext(Dispatchers.IO) {
            withContext(Dispatchers.Default) { Thread.sleep(10) }
        }

        suspend fun launchOnAppScope() = withContext(Dispatchers.IO) {
            appScope.launch { Thread.sleep(10) }
        }

        suspend fun flowInsideIo(): Flow<Int> = withContext(Dispatchers.IO) {
            flow {
                Thread.sleep(10)
                emit(1)
            }
        }

        fun CoroutineScope.extStart() {
            launch { Thread.sleep(10) }
        }
    }
""".trimIndent()

private val F4_SOURCE = """
    package demo

    import kotlinx.coroutines.CoroutineName
    import kotlinx.coroutines.CoroutineScope
    import kotlinx.coroutines.Dispatchers
    import kotlinx.coroutines.Job
    import kotlinx.coroutines.MainScope
    import kotlinx.coroutines.launch
    import kotlinx.coroutines.plus

    class ScopeReceiver {
        private val ioScope = CoroutineScope(Dispatchers.IO)
        private var mutableScope = CoroutineScope(Dispatchers.IO)

        fun inlineIoScope() {
            CoroutineScope(Dispatchers.IO + Job()).launch { Thread.sleep(10) }
        }

        fun valIoScope() {
            ioScope.launch { Thread.sleep(10) }
        }

        fun plusNameScope() {
            (ioScope + CoroutineName("worker")).launch { Thread.sleep(10) }
        }

        fun explicitDefaultWins() {
            ioScope.launch(Dispatchers.Default) { Thread.sleep(10) }
        }

        fun paramScope(scope: CoroutineScope) {
            scope.launch { Thread.sleep(10) }
        }

        fun mutableScopeLaunch() {
            mutableScope.launch { Thread.sleep(10) }
        }

        fun mainScopeLaunch() {
            MainScope().launch { Thread.sleep(10) }
        }
    }
""".trimIndent()

private val F5_SOURCE = """
    package demo

    import java.io.ByteArrayInputStream
    import java.io.ByteArrayOutputStream
    import java.io.FileOutputStream

    suspend fun writeInMemory(out: ByteArrayOutputStream) {
        out.write(byteArrayOf(1, 2, 3))
    }

    suspend fun copyToFile(input: ByteArrayInputStream, fileOut: FileOutputStream): Long =
        input.copyTo(fileOut)
""".trimIndent()

private val F6_SOURCE = """
    package demo

    import kotlinx.coroutines.Dispatchers
    import kotlinx.coroutines.runBlocking
    import kotlinx.coroutines.withContext

    interface Runner {
        suspend fun run(block: suspend () -> Unit)
    }

    class IoRunner : Runner {
        override suspend fun run(block: suspend () -> Unit) {
            withContext(Dispatchers.IO) { block() }
        }
    }

    open class OpenRunner {
        open suspend fun run(block: suspend () -> Unit) {
            withContext(Dispatchers.IO) { block() }
        }
    }

    class Wrappers(private val runner: Runner, private val openRunner: OpenRunner) {
        private var saved: (suspend () -> Unit)? = null

        private suspend fun <T> onIo(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

        private fun onBlocking(block: suspend () -> Unit) = runBlocking { block() }

        private suspend fun leakyIo(block: suspend () -> Unit) {
            saved = block
            withContext(Dispatchers.IO) { block() }
        }

        private suspend fun partialIo(flag: Boolean, block: suspend () -> Unit) {
            if (flag) {
                withContext(Dispatchers.IO) { block() }
            } else {
                block()
            }
        }

        suspend fun callOnIo() = onIo { Thread.sleep(10) }

        fun callOnBlocking() = onBlocking { Thread.sleep(10) }

        suspend fun callSoleImpl() = runner.run { Thread.sleep(10) }

        suspend fun callLeakyIo() = leakyIo { Thread.sleep(10) }

        suspend fun callPartialIo() = partialIo(true) { Thread.sleep(10) }

        suspend fun callOpenIo() = openRunner.run { Thread.sleep(10) }
    }
""".trimIndent()

private val F19_SOURCE = """
    package demo

    import kotlinx.coroutines.Dispatchers
    import kotlinx.coroutines.withContext
    import java.net.HttpURLConnection
    import java.net.URLConnection

    suspend fun readConn(conn: URLConnection): Int = conn.inputStream.available()

    suspend fun readStatus(conn: HttpURLConnection): Int = conn.responseCode

    suspend fun readConnOffloaded(conn: URLConnection): Int =
        withContext(Dispatchers.IO) { conn.inputStream.available() }
""".trimIndent()

private val F8_F11_MAIN_SOURCE = """
    package demo

    class MyService

    fun forReturn(ready: Boolean) {
        for (i in 1..5) {
            if (ready) {
                return
            }
            Thread.sleep(10)
        }
    }

    fun forOuterLambdaReturn(ready: Boolean) {
        run {
            for (i in 1..5) {
                if (ready) {
                    return@run
                }
                Thread.sleep(10)
            }
        }
    }

    fun forInnerLambdaReturn() {
        for (i in 1..5) {
            listOf(1).forEach {
                return@forEach
            }
            Thread.sleep(10)
        }
    }
""".trimIndent()

private val F8_TEST_SOURCE = """
    package demo

    fun <T> fakeMock(): T = error("stub")

    fun testMock() {
        val svc: MyService = fakeMock()
        val list: List<MyService> = fakeMock()
        println(svc.hashCode() + list.size)
    }
""".trimIndent()
