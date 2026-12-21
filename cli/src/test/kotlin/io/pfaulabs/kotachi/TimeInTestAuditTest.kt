package io.pfaulabs.kotachi

import io.pfaulabs.kotachi.rules.Program
import io.pfaulabs.kotachi.rules.TimeInTest
import io.pfaulabs.kotachi.semantic.Decl
import io.pfaulabs.kotachi.semantic.DeclKind
import io.pfaulabs.kotachi.semantic.EXT_PREFIX
import io.pfaulabs.kotachi.semantic.ExtractionResult
import io.pfaulabs.kotachi.semantic.Extractor
import io.pfaulabs.kotachi.semantic.FACTS_FORMAT_VERSION
import io.pfaulabs.kotachi.semantic.FileFacts
import io.pfaulabs.kotachi.semantic.Frame
import io.pfaulabs.kotachi.semantic.Pos
import io.pfaulabs.kotachi.semantic.ProgramFacts
import io.pfaulabs.kotachi.semantic.ProjectModel
import io.pfaulabs.kotachi.semantic.Ref
import io.pfaulabs.kotachi.semantic.RefKind
import io.pfaulabs.kotachi.semantic.UnitFacts
import io.pfaulabs.kotachi.semantic.UnitModel
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TimeInTestAuditTest {
    @Test
    fun `property-assigned lambdas stay silent while local functions still report`(@TempDir root: Path) {
        val stubs = compileAuditStubs(root)
        writeFile(
            root,
            "src/test/kotlin/demo/CallbackSleepTest.kt",
            """
            package demo
            import ext.assertions.Checks

            class Fixture {
                var hook: () -> Unit = {}
            }

            class CallbackSleepTest {
                fun propertyAssignedLambda() {
                    val fixture = Fixture()
                    fixture.hook = { Thread.sleep(100) }
                    Checks.assertTrue(true)
                }

                fun localLambdaValue() {
                    val delayed: () -> Unit = { Thread.sleep(100) }
                    Checks.assertTrue(delayed.toString().isNotEmpty())
                }

                fun localFunctionStillReports() {
                    fun waitAndCheck() {
                        Thread.sleep(100)
                    }
                    waitAndCheck()
                    Checks.assertTrue(true)
                }
            }
            """.trimIndent(),
        )

        val findings = TimeInTest.check(extractTimeTestProgram(root, extraClasspath = listOf(stubs)))
        val messages = findings.map { it.message }
        assertEquals(1, findings.size, messages.toString())
        assertTrue(messages.single().contains("localFunctionStillReports"), messages.toString())
        assertFalse(messages.any { "propertyAssignedLambda" in it }, messages.toString())
        assertFalse(messages.any { "localLambdaValue" in it }, messages.toString())
    }

    @Test
    fun `supertype constructor lambda specs such as Kotest FunSpec remain on the test path`(@TempDir root: Path) {
        val stubs = compileAuditStubs(root)
        writeFile(
            root,
            "src/test/kotlin/demo/SpecStyleTest.kt",
            """
            package demo

            import ext.assertions.Checks

            abstract class FakeFunSpec(body: FakeFunSpec.() -> Unit) {
                init {
                    body()
                }

                fun test(name: String, block: () -> Unit) {}
            }

            class SpecStyleTest : FakeFunSpec({
                test("sleeps in spec body") {
                    Thread.sleep(100)
                    Checks.assertTrue(true)
                }
            })
            """.trimIndent() + "\n",
        )

        val findings = TimeInTest.check(extractTimeTestProgram(root, extraClasspath = listOf(stubs)))
        assertEquals(1, findings.size, findings.toString())
        assertTrue("SpecStyleTest" in findings.single().message, findings.single().message)
    }

    @Test
    fun `cold flow builders stay silent while runBlocking delay still reports`(@TempDir root: Path) {
        val file = "src/test/kotlin/demo/FlowDelayTest.kt"
        val unit = UnitFacts(
            id = ":/test",
            projectPath = ":",
            sourceSet = "test",
            isTest = true,
            isLibrary = false,
            mainClasses = emptyList(),
        )
        val decls = listOf(
            syntheticTestDecl("coldFlow", file, 1),
            syntheticTestDecl("coldChannelFlow", file, 10),
            syntheticTestDecl("coldCallbackFlow", file, 20),
            syntheticTestDecl("blockingDelay", file, 30),
        )
        val refs = listOf(
            syntheticDelayRef(decls[0].key, file, 2, "${EXT_PREFIX}kotlinx.coroutines.flow.flow"),
            syntheticAssertRef(decls[0].key, file, 3),
            syntheticDelayRef(decls[1].key, file, 12, "${EXT_PREFIX}kotlinx.coroutines.flow.channelFlow"),
            syntheticAssertRef(decls[1].key, file, 13),
            syntheticDelayRef(decls[2].key, file, 22, "${EXT_PREFIX}kotlinx.coroutines.flow.callbackFlow"),
            syntheticAssertRef(decls[2].key, file, 23),
            syntheticDelayRef(decls[3].key, file, 32, "${EXT_PREFIX}kotlinx.coroutines.runBlocking"),
            syntheticAssertRef(decls[3].key, file, 33),
        )
        val facts = ProgramFacts(
            formatVersion = FACTS_FORMAT_VERSION,
            units = listOf(unit),
            files = listOf(FileFacts(path = file, unit = unit.id, packageName = "demo", isGenerated = false)),
            decls = decls,
            refs = refs,
            suppressions = emptyList(),
            stubs = emptyList(),
        )

        val findings = TimeInTest.check(Program(facts, Config.resolveModels(root, Config())))
        val messages = findings.map { it.message }
        assertEquals(1, findings.size, messages.toString())
        assertTrue(messages.single().contains("blockingDelay"), messages.toString())
    }

    @Test
    fun `stops clock flow at string templates and domain calls while keeping assertions`(@TempDir root: Path) {
        val stubs = compileAuditStubs(root)
        writeFile(root, "src/test/kotlin/demo/ClockFlowTest.kt", CLOCK_FLOW_SOURCE)

        val findings = TimeInTest.check(extractTimeTestProgram(root, extraClasspath = listOf(stubs)))
        val messages = findings.map { it.message }
        assertEquals(2, findings.size, messages.toString())
        assertTrue(messages.any { "directElapsedAssertionReports" in it }, messages.toString())
        assertTrue(messages.any { "instantComparisonReports" in it }, messages.toString())
        assertFalse(messages.any { "domainCallThenShouldBeRight" in it }, messages.toString())
        assertFalse(messages.any { "domainCallInsideAssertTrue" in it }, messages.toString())
        assertFalse(messages.any { "interpolatedIdInAssertion" in it }, messages.toString())
        assertFalse(messages.any { "interpolatedFailureMessage" in it }, messages.toString())
    }

    @Test
    fun `tokenized slow suite matching avoids false exemptions and respects suite tokens`(@TempDir root: Path) {
        val stubs = compileAuditStubs(root)
        val unitTestFiles = listOf(
            "src/test/kotlin/demo/WorkflowReloadCommandTest.kt" to "WorkflowReloadCommandTest",
            "src/test/kotlin/demo/HttpDownloadTest.kt" to "HttpDownloadTest",
            "src/test/kotlin/demo/FileSystemTest.kt" to "FileSystemTest",
            "src/test/kotlin/demo/ConfigLoadTest.kt" to "ConfigLoadTest",
            "src/test/kotlin/flagent/integration/firebase/FirebaseClientTest.kt" to "FirebaseClientTest",
        )
        val slowFiles = listOf(
            "src/test/kotlin/demo/ExpiryIntegrationTest.kt" to "ExpiryIntegrationTest",
            "src/test/kotlin/demo/OrderServiceIT.kt" to "OrderServiceIT",
            "src/test/kotlin/demo/LoadTest.kt" to "LoadTest",
            "src/test/kotlin/demo/SystemTests.kt" to "SystemTests",
            "src/test/kotlin/demo/CheckoutE2ETest.kt" to "CheckoutE2ETest",
            "src/test/kotlin/demo/PerformanceTest.kt" to "PerformanceTest",
        )
        for ([rel, cls] in unitTestFiles + slowFiles) {
            val pkg = rel.substringAfter("src/test/kotlin/").substringBeforeLast('/').replace('/', '.')
            writeFile(root, rel, sleepingTestSource(pkg, cls))
        }

        val unitFindings = TimeInTest.check(extractTimeTestProgram(root, extraClasspath = listOf(stubs)))
        val unitMessages = unitFindings.map { it.message }
        assertEquals(unitTestFiles.size, unitFindings.size, unitMessages.toString())
        for ([_, cls] in unitTestFiles) {
            assertTrue(unitMessages.any { "`$cls.sleeps`" in it }, "expected $cls to report: $unitMessages")
        }

        for ([_, cls] in slowFiles) {
            assertFalse(unitMessages.any { "`$cls.sleeps`" in it }, "expected $cls to stay silent: $unitMessages")
        }

        val integrationRoot = root.resolve("int-suite")
        writeFile(
            integrationRoot,
            "src/integrationTest/kotlin/demo/CacheTest.kt",
            sleepingTestSource("demo", "CacheTest"),
        )
        val intFindings = TimeInTest.check(
            extractTimeTestProgram(
                integrationRoot,
                sourceSet = "integrationTest",
                kotlinRoots = listOf("src/integrationTest/kotlin"),
                extraClasspath = listOf(stubs),
            ),
        )
        assertTrue(intFindings.isEmpty(), intFindings.toString())

        val benchFindings = TimeInTest.check(
            extractTimeTestProgram(
                integrationRoot,
                projectPath = ":benchmarks",
                kotlinRoots = listOf("src/integrationTest/kotlin"),
                extraClasspath = listOf(stubs),
            ),
        )
        assertTrue(benchFindings.isEmpty(), benchFindings.toString())
    }

    @Test
    fun `follows measured-duration local vals without flagging bare clock reads or duplicating`(@TempDir root: Path) {
        val stubs = compileAuditStubs(root)
        writeFile(root, "src/test/kotlin/demo/MeasuredDurationTest.kt", MEASURED_DURATION_SOURCE)

        val findings = TimeInTest.check(extractTimeTestProgram(root, extraClasspath = listOf(stubs)))
        val messages = findings.map { it.message }
        assertEquals(1, messages.count { "subtractedDurationVal" in it }, messages.toString())
        assertEquals(1, messages.count { "twoHopDurationVal" in it }, messages.toString())
        assertEquals(1, messages.count { "measureTimeMillisVal" in it }, messages.toString())
        assertEquals(1, messages.count { "durationBetweenVal" in it }, messages.toString())
        assertEquals(1, messages.count { "inlineElapsedSingleFinding" in it }, messages.toString())
        assertFalse(messages.any { "bareClockSavedAndCompared" in it }, messages.toString())
    }

    @Test
    fun `for loop polling with early return stays silent`(@TempDir root: Path) {
        val stubs = compileAuditStubs(root)
        writeFile(
            root,
            "src/test/kotlin/demo/PollingReturnTest.kt",
            """
            package demo
            import ext.assertions.Checks

            class PollingReturnTest {
                private fun ok(): Boolean = true

                fun pollsWithForReturn() {
                    for (i in 1..5) {
                        Thread.sleep(10)
                        if (ok()) {
                            return
                        }
                    }
                    Checks.assertTrue(false)
                }
            }
            """.trimIndent(),
        )

        val findings = TimeInTest.check(extractTimeTestProgram(root, extraClasspath = listOf(stubs)))
        assertTrue(findings.isEmpty(), findings.toString())
    }
}

private fun compileAuditStubs(root: Path): String {
    val javaSrc = root.resolve("ext-java")
    writeFile(
        javaSrc,
        "ext/assertions/Checks.java",
        """
        package ext.assertions;
        public final class Checks {
            public static void assertTrue(boolean condition) {}
            public static void assertTrue(boolean condition, String message) {}
            public static void assertEquals(Object expected, Object actual) {}
        }
        """.trimIndent(),
    )
    writeFile(
        javaSrc,
        "ext/either/Either.java",
        """
        package ext.either;
        public final class Either<L, R> {
            public static <L, R> Either<L, R> right(R value) { return new Either<>(); }
            public boolean isRight() { return true; }
            public R shouldBeRight() { return null; }
        }
        """.trimIndent(),
    )
    val classesDir = root.resolve("build/ext-classes")
    compileJavaSources(
        listOf(
            javaSrc.resolve("ext/assertions/Checks.java"),
            javaSrc.resolve("ext/either/Either.java"),
        ),
        classesDir,
    )
    return classesDir.toAbsolutePath().toString()
}

private fun extractTimeTestProgram(
    root: Path,
    sourceSet: String = "test",
    projectPath: String = ":",
    kotlinRoots: List<String> = listOf("src/test/kotlin"),
    extraClasspath: List<String> = emptyList(),
): Program {
    val models = Config.resolveModels(root, Config())
    val unit = UnitModel(
        id = "$projectPath/$sourceSet",
        projectPath = projectPath,
        sourceSet = sourceSet,
        isTest = true,
        isLibrary = false,
        kotlinRoots = kotlinRoots,
        javaRoots = emptyList(),
        resourceRoots = emptyList(),
        generatedRoots = emptyList(),
        classpath = defaultTestClasspath() + extraClasspath,
        dependencies = emptyList(),
        friends = emptyList(),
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
    val model = ProjectModel(root.toAbsolutePath().normalize().toString(), null, listOf(unit))
    val jdkHome = Path.of(System.getProperty("java.home"))
    val result = Extractor(model, jdkHome, semanticModels = models.semanticModels()).extract()
    val ok = when (result) {
        is ExtractionResult.Ok -> result
        is ExtractionResult.Failed -> error("extraction failed: ${result.errors}")
    }
    return Program(ok.facts, models)
}

private fun sleepingTestSource(pkg: String, className: String): String = """
    package $pkg
    import ext.assertions.Checks

    class $className {
        fun sleeps() {
            Thread.sleep(50)
            Checks.assertTrue(true)
        }
    }
""".trimIndent()

private fun syntheticTestDecl(name: String, file: String, line: Int): Decl = Decl(
    key = ":/test|fun|demo.$name()",
    kind = DeclKind.FUN,
    name = name,
    fqName = "demo.$name",
    unit = ":/test",
    parent = null,
    pos = Pos(file, line, 1, line, 10),
    visibility = "public",
    modality = "final",
)

private fun syntheticDelayRef(from: String, file: String, line: Int, frameCallee: String): Ref = Ref(
    from = from,
    to = "${EXT_PREFIX}kotlinx.coroutines.delay",
    kind = RefKind.CALL,
    pos = Pos(file, line, 5, line, 10),
    flags = listOf("sleep", "test"),
    frames = listOf(Frame(kind = "lambda", callee = frameCallee)),
)

private fun syntheticAssertRef(from: String, file: String, line: Int): Ref = Ref(
    from = from,
    to = "${EXT_PREFIX}kotlin.test.assertTrue",
    kind = RefKind.CALL,
    pos = Pos(file, line, 5, line, 15),
    flags = listOf("test"),
)

private val CLOCK_FLOW_SOURCE = $$"""
    package demo
    import ext.assertions.Checks
    import ext.either.Either
    import java.time.Instant

    class Repo {
        fun revoke(id: String, at: Long): Either<String, Unit> = Either.right(Unit)
    }

    class ClockFlowTest {
        fun domainCallThenShouldBeRight() {
            val repo = Repo()
            repo.revoke("id", System.currentTimeMillis()).shouldBeRight()
        }

        fun domainCallInsideAssertTrue() {
            val repo = Repo()
            Checks.assertTrue(repo.revoke("id", System.currentTimeMillis()).isRight())
        }

        fun interpolatedIdInAssertion() {
            val actual = "id-1"
            Checks.assertEquals("id-${System.currentTimeMillis()}", actual)
        }

        fun interpolatedFailureMessage() {
            Checks.assertTrue(true, "failed at ${System.currentTimeMillis()}")
        }

        fun directElapsedAssertionReports() {
            val start = System.nanoTime()
            Checks.assertTrue(System.nanoTime() - start < 50)
        }

        fun instantComparisonReports() {
            val stored = Instant.parse("2026-01-01T00:00:00Z")
            Checks.assertTrue(stored.isBefore(Instant.now()))
        }
    }
""".trimIndent()

private val MEASURED_DURATION_SOURCE = """
    package demo
    import ext.assertions.Checks
    import java.time.Duration
    import java.time.Instant
    import kotlin.system.measureTimeMillis

    class MeasuredDurationTest {
        private fun doWork() {}
        private fun save(at: Instant): Instant = at

        fun subtractedDurationVal() {
            val started = System.nanoTime()
            doWork()
            val elapsed = (System.nanoTime() - started) / 1_000_000
            Checks.assertTrue(elapsed < 1_000)
        }

        fun twoHopDurationVal() {
            val started = System.nanoTime()
            doWork()
            val elapsedNs = System.nanoTime() - started
            val elapsedMs = elapsedNs / 1_000_000
            Checks.assertTrue(elapsedMs < 1_000)
        }

        fun measureTimeMillisVal() {
            val elapsed = measureTimeMillis { doWork() }
            Checks.assertTrue(elapsed < 1_000)
        }

        fun durationBetweenVal() {
            val started = Instant.parse("2026-01-01T00:00:00Z")
            val elapsed = Duration.between(started, Instant.now())
            Checks.assertTrue(elapsed.toMillis() < 1_000)
        }

        fun inlineElapsedSingleFinding() {
            val start = System.nanoTime()
            doWork()
            Checks.assertTrue(System.nanoTime() - start < 50_000_000)
        }

        fun bareClockSavedAndCompared() {
            val now = Instant.now()
            val saved = save(now)
            Checks.assertEquals(now, saved)
        }
    }
""".trimIndent()
