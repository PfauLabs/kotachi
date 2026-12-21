package io.pfaulabs.kotachi

import io.pfaulabs.kotachi.rules.InertConfigField
import io.pfaulabs.kotachi.rules.OverwideContract
import io.pfaulabs.kotachi.rules.Program
import io.pfaulabs.kotachi.rules.SingleImplAbstraction
import io.pfaulabs.kotachi.rules.UnwiredCode
import io.pfaulabs.kotachi.semantic.ExtractionResult
import io.pfaulabs.kotachi.semantic.Extractor
import io.pfaulabs.kotachi.semantic.Pos
import io.pfaulabs.kotachi.semantic.ProjectModel
import io.pfaulabs.kotachi.semantic.Ref
import io.pfaulabs.kotachi.semantic.RefKind
import io.pfaulabs.kotachi.semantic.UnitModel
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Focused audit tests for F1, F8 (rule half), F9, F14, and F15-2A. */
class ScopingAndRulesAuditTest {
    @Test
    fun `F1 resolves KMP friend classes dirs and adds excluded friend sources to inactiveRoots`(@TempDir root: Path) {
        val realRoot = root.toRealPath()
        val modelDir = realRoot.resolve("model-json").createDirectories()
        writeF1Models(realRoot, modelDir)

        val loader = GradleModelLoader(realRoot, silentProgress())
        val withoutExclude = loader.load(exclude = emptyList(), written = modelDir)
        val coreAll = withoutExclude.model.units.first { it.id == ":core/main" }
        val consumerAll = withoutExclude.model.units.first { it.id == ":consumer/main" }
        assertEquals(listOf(":core/main", ":core/testFixtures"), consumerAll.friends)
        assertTrue(coreAll.inactiveRoots.isEmpty(), coreAll.inactiveRoots.toString())

        val withExclude = loader.load(exclude = listOf(":excluded"), written = modelDir)
        val coreExcluded = withExclude.model.units.first { it.id == ":core/main" }
        assertEquals(
            listOf("excluded/src/main/java", "excluded/src/main/kotlin"),
            coreExcluded.inactiveRoots,
        )
    }

    @Test
    fun `F14 scopes Java identifiers per unit, defers non-type members, and keeps private decls checked`(
        @TempDir root: Path,
    ) {
        writeFile(root, "backend/src/main/kotlin/demo/Backend.kt", F14_BACKEND_KT)
        writeFile(root, "backend/src/main/java/demo/BackendBridge.java", F14_BACKEND_JAVA)
        writeFile(root, "client/src/main/kotlin/demo/Client.kt", F14_CLIENT_KT)
        writeFile(root, "client/src/main/java/demo/ClientBridge.java", F14_CLIENT_JAVA)
        writeFile(root, "friend/src/main/kotlin/demo/Friend.kt", F14_FRIEND_KT)
        writeFile(root, "friend/src/main/java/demo/FriendCaller.java", F14_FRIEND_JAVA)

        val program = extractMultiUnitProgram(
            root,
            listOf(
                TestUnitSpec(
                    id = ":backend/main",
                    projectPath = ":backend",
                    kotlinRoots = listOf("backend/src/main/kotlin"),
                    javaRoots = listOf("backend/src/main/java"),
                ),
                TestUnitSpec(
                    id = ":client/main",
                    projectPath = ":client",
                    kotlinRoots = listOf("client/src/main/kotlin"),
                    javaRoots = listOf("client/src/main/java"),
                ),
                TestUnitSpec(
                    id = ":friend/main",
                    projectPath = ":friend",
                    kotlinRoots = listOf("friend/src/main/kotlin"),
                    javaRoots = listOf("friend/src/main/java"),
                    dependencies = listOf(":backend/main"),
                    friends = listOf(":backend/main"),
                ),
            ),
        )

        assertEquals(listOf(":backend/main"), program.units.getValue(":friend/main").friends)
        assertTrue("FriendProtected" in program.javaIdentifiersFor(":backend/main"))
        assertFalse("UnrelatedDeadByClient" in program.javaIdentifiersFor(":backend/main"))

        val unwired = UnwiredCode.check(program).map { it.message }
        assertFalse(unwired.any { "bridgeCall" in it }, unwired.toString())
        assertTrue(unwired.any { "neverUsed" in it }, unwired.toString())
        assertTrue(unwired.any { "DeadWithCollidingMember" in it }, unwired.toString())
        assertTrue(unwired.any { "UnrelatedDeadByClient" in it }, unwired.toString())
        assertFalse(unwired.any { "FriendProtected" in it || "friendInternal" in it }, unwired.toString())

        val overwide = OverwideContract.check(program).map { it.message }
        assertTrue(overwide.any { "overwidePublicUnrelated" in it }, overwide.toString())
        assertTrue(overwide.any { "overwidePrivateSameUnit" in it }, overwide.toString())
        assertFalse(overwide.any { "overwidePublicSameUnit" in it }, overwide.toString())

        val inert = InertConfigField.check(program).map { it.message }
        assertTrue(inert.any { "secretKey" in it }, inert.toString())
        assertFalse(inert.any { "publicKey" in it }, inert.toString())
        assertTrue(inert.any { "clientOnlyKey" in it }, inert.toString())
    }

    @Test
    fun `F8 silences single-impl-abstraction when test mock call infers the interface return type`(
        @TempDir root: Path,
    ) {
        writeFile(root, "src/main/kotlin/demo/Repos.kt", F8_MAIN_KT)
        writeFile(root, "src/test/kotlin/demo/RepoTest.kt", F8_TEST_KT)

        val baseProgram = extractMultiUnitProgram(
            root,
            listOf(
                TestUnitSpec(id = ":/main", projectPath = ":", kotlinRoots = listOf("src/main/kotlin")),
                TestUnitSpec(
                    id = ":/test",
                    projectPath = ":",
                    sourceSet = "test",
                    isTest = true,
                    kotlinRoots = listOf("src/test/kotlin"),
                    dependencies = listOf(":/main"),
                    friends = listOf(":/main"),
                ),
            ),
        )

        val mockedKey = baseProgram.decls.values.first { it.name == "MockedRepo" }.key
        val plainKey = baseProgram.decls.values.first { it.name == "PlainRepo" }.key
        val syntheticPos = Pos("src/test/kotlin/demo/RepoTest.kt", 9, 16, 9, 23)
        val syntheticRefs = baseProgram.facts.refs + listOf(
            Ref(
                from = null,
                to = "ext|io.mockk.mockk",
                kind = RefKind.CALL,
                pos = syntheticPos,
                flags = listOf("test"),
                inferredReturnType = mockedKey,
            ),
            Ref(
                from = null,
                to = "ext|demo.createHelper",
                kind = RefKind.CALL,
                pos = syntheticPos,
                flags = listOf("test"),
                inferredReturnType = plainKey,
            ),
        )
        val syntheticProgram = Program(baseProgram.facts.copy(refs = syntheticRefs), baseProgram.models)
        val syntheticFindings = SingleImplAbstraction.check(syntheticProgram).map { it.message }
        assertFalse(syntheticFindings.any { "MockedRepo" in it }, syntheticFindings.toString())
        assertTrue(syntheticFindings.any { "PlainRepo" in it }, syntheticFindings.toString())

        val extractedFindings = SingleImplAbstraction.check(baseProgram).map { it.message }
        assertFalse(extractedFindings.any { "MockedRepo" in it }, extractedFindings.toString())
        assertTrue(extractedFindings.any { "PlainRepo" in it }, extractedFindings.toString())
    }

    @Test
    fun `F9 treats delegated inherited DSL properties as self-registering but still flags unused lazy delegates`(
        @TempDir root: Path,
    ) {
        writeFile(root, "src/main/kotlin/demo/Plugin.kt", F9_PLUGIN_KT)

        val program = extractTestProgram(root)
        val pluginExt = program.decls.values.first { it.name == "pluginExt" }
        val unused = program.decls.values.first { it.name == "unused" }
        assertTrue("registers-itself" in pluginExt.flags, pluginExt.flags.toString())
        assertFalse("registers-itself" in unused.flags, unused.flags.toString())

        val findings = UnwiredCode.check(program).map { it.message }
        assertFalse(findings.any { "pluginExt" in it }, findings.toString())
        assertTrue(findings.any { "unused" in it }, findings.toString())
    }

    @Test
    fun `F15-2A checks object config singletons while skipping self-registering DSL columns and companions`(
        @TempDir root: Path,
    ) {
        writeFile(root, "src/main/kotlin/demo/ConfigObjects.kt", F15_CONFIG_KT)

        val program = extractTestProgram(root)
        val findings = InertConfigField.check(program).map { it.message }
        assertTrue(findings.any { "AppConfig.unused" in it }, findings.toString())
        assertFalse(findings.any { "AppConfig.used" in it }, findings.toString())
        assertFalse(findings.any { "VERSION" in it }, findings.toString())
        assertFalse(findings.any { "UserSettings" in it }, findings.toString())
        assertFalse(findings.any { "companionVal" in it }, findings.toString())
    }
}

private data class TestUnitSpec(
    val id: String,
    val projectPath: String,
    val sourceSet: String = "main",
    val isTest: Boolean = false,
    val kotlinRoots: List<String>,
    val javaRoots: List<String> = emptyList(),
    val dependencies: List<String> = emptyList(),
    val friends: List<String> = emptyList(),
)

private fun extractMultiUnitProgram(root: Path, specs: List<TestUnitSpec>): Program {
    val models = Config.resolveModels(root, Config())
    val units = specs.map { spec ->
        UnitModel(
            id = spec.id,
            projectPath = spec.projectPath,
            sourceSet = spec.sourceSet,
            isTest = spec.isTest,
            isLibrary = false,
            kotlinRoots = spec.kotlinRoots,
            javaRoots = spec.javaRoots,
            resourceRoots = emptyList(),
            generatedRoots = emptyList(),
            classpath = defaultTestClasspath(),
            dependencies = spec.dependencies,
            friends = spec.friends,
            languageVersion = null,
            apiVersion = null,
            jvmTarget = "17",
            optIns = emptyList(),
            compilerPlugins = emptyList(),
            freeCompilerArgs = emptyList(),
            mainClasses = emptyList(),
        )
    }
    val model = ProjectModel(root.toAbsolutePath().normalize().toString(), null, units)
    val jdkHome = Path.of(System.getProperty("java.home"))
    val result = Extractor(model, jdkHome, cacheDir = null, semanticModels = models.semanticModels()).extract()
    val ok = when (result) {
        is ExtractionResult.Ok -> result
        is ExtractionResult.Failed -> error("extraction failed: ${result.errors}")
    }
    return Program(ok.facts, models)
}

private fun writeF1Models(realRoot: Path, modelDir: Path) {
    val coreBuild = realRoot.resolve("core/build")
    val excludedDir = realRoot.resolve("excluded")
    val excludedBuild = excludedDir.resolve("build")

    writeFile(
        modelDir,
        "core.json",
        projectJson(
            projectPath = ":core",
            projectDir = realRoot.resolve("core"),
            buildDir = coreBuild,
            unitsJson = listOf(
                unitJson("main", listOf(realRoot.resolve("core/src/main/kotlin"))),
                unitJson("testFixtures", listOf(realRoot.resolve("core/src/testFixtures/kotlin"))),
            ),
        ),
    )
    writeFile(
        modelDir,
        "consumer.json",
        projectJson(
            projectPath = ":consumer",
            projectDir = realRoot.resolve("consumer"),
            buildDir = realRoot.resolve("consumer/build"),
            unitsJson = listOf(
                unitJson(
                    sourceSet = "main",
                    kotlinDirs = listOf(realRoot.resolve("consumer/src/main/kotlin")),
                    friendPaths = listOf(
                        coreBuild.resolve("classes/kotlin/jvm/main"),
                        coreBuild.resolve("classes/kotlin/jvm/testFixtures"),
                        coreBuild.resolve("classes/kotlin/jvm/unknownVariant"),
                    ),
                ),
            ),
        ),
    )
    writeFile(
        modelDir,
        "excluded.json",
        projectJson(
            projectPath = ":excluded",
            projectDir = excludedDir,
            buildDir = excludedBuild,
            unitsJson = listOf(
                unitJson(
                    sourceSet = "main",
                    kotlinDirs = listOf(
                        excludedDir.resolve("src/main/kotlin"),
                        excludedBuild.resolve("generated/ksp/main/kotlin"),
                    ),
                    javaDirs = listOf(excludedDir.resolve("src/main/java")),
                    friendPaths = listOf(coreBuild.resolve("classes/kotlin/jvm/main")),
                ),
            ),
        ),
    )
}

private fun projectJson(projectPath: String, projectDir: Path, buildDir: Path, unitsJson: List<String>): String = """
    {
      "formatVersion": 2,
      "kotachiVersion": "${Version.current}",
      "projectPath": "$projectPath",
      "projectDir": "${jsonPath(projectDir)}",
      "buildDir": "${jsonPath(buildDir)}",
      "units": [${unitsJson.joinToString(", ")}]
    }
""".trimIndent()

private fun unitJson(
    sourceSet: String,
    kotlinDirs: List<Path>,
    javaDirs: List<Path> = emptyList(),
    friendPaths: List<Path> = emptyList(),
): String = """
    {
      "sourceSet": "$sourceSet",
      "kotlinDirs": [${kotlinDirs.joinToString(", ") { "\"${jsonPath(it)}\"" }}],
      "javaDirs": [${javaDirs.joinToString(", ") { "\"${jsonPath(it)}\"" }}],
      "resourceDirs": [],
      "classpath": [],
      "dependencies": [],
      "friends": [],
      "friendPaths": [${friendPaths.joinToString(", ") { "\"${jsonPath(it)}\"" }}]
    }
""".trimIndent()

private fun jsonPath(path: Path): String = path.toString().replace("\\", "\\\\")

private val F14_BACKEND_KT = """
    package demo

    class LiveBackend {
        fun bridgeCall(): Int = 1
        fun neverUsed(): Int = 2
    }

    class DeadWithCollidingMember {
        val id: Int = 1
        fun create(): Int = 2
    }

    class UnrelatedDeadByClient

    fun overwidePublicUnrelated(x: String?): Int = x?.length ?: 0

    fun overwidePublicSameUnit(x: String?): Int = x?.length ?: 0

    private fun overwidePrivateSameUnit(x: String?): Int = x?.length ?: 0

    class FriendProtected {
        internal fun friendInternal(): Int = 7
    }

    class BackendConfig(
        private val secretKey: String = "a",
        val publicKey: String = "b",
        val clientOnlyKey: String = "c",
    )

    fun main() {
        println(LiveBackend())
        println(BackendConfig())
        println(overwidePublicUnrelated("hi"))
        println(overwidePublicSameUnit("hi"))
        println(overwidePrivateSameUnit("hi"))
    }
""".trimIndent()

private val F14_BACKEND_JAVA = """
    package demo;
    class BackendBridge {
        int id = 1;
        void run(LiveBackend b, BackendConfig cfg) {
            b.bridgeCall();
            overwidePublicSameUnit("x");
            overwidePrivateSameUnit("x");
            cfg.getSecretKey();
            cfg.getPublicKey();
        }
    }
""".trimIndent()

private val F14_CLIENT_KT = """
    package demo

    fun clientMain() {
        println("ok")
    }
""".trimIndent()

private val F14_CLIENT_JAVA = """
    package demo;
    class ClientBridge {
        void ref() {
            Object a = UnrelatedDeadByClient.class;
            overwidePublicUnrelated("x");
            getClientOnlyKey();
            create();
        }
        void getClientOnlyKey() {}
        void create() {}
    }
""".trimIndent()

private val F14_FRIEND_KT = """
    package demo

    fun friendEntry() {
        println("f")
    }
""".trimIndent()

private val F14_FRIEND_JAVA = """
    package demo;
    class FriendCaller {
        void call(FriendProtected f) {
            f.friendInternal();
        }
    }
""".trimIndent()

private val F8_MAIN_KT = """
    package demo

    interface MockedRepo {
        fun load(): String
    }

    class MockedRepoImpl : MockedRepo {
        override fun load(): String = "ok"
    }

    interface PlainRepo {
        fun load(): String
    }

    class PlainRepoImpl : PlainRepo {
        override fun load(): String = "ok"
    }

    fun main() {
        val a: MockedRepo = MockedRepoImpl()
        val b: PlainRepo = PlainRepoImpl()
        println(a.load() + b.load())
    }
""".trimIndent()

private val F8_TEST_KT = """
    package demo

    inline fun <reified T : Any> mockk(): T = error("mock")

    class RepoTest {
        private lateinit var repo: MockedRepo

        fun setup() {
            repo = mockk()
        }
    }
""".trimIndent()

private val F9_PLUGIN_KT = """
    package demo

    import kotlin.properties.ReadOnlyProperty

    open class PluginDsl {
        protected fun extending(block: () -> Unit): ReadOnlyProperty<Any?, Unit> =
            ReadOnlyProperty { _, _ -> block() }
    }

    class MyPlugin : PluginDsl() {
        val pluginExt by extending { println("registered") }
        val unused by lazy { 1 }
    }

    fun main() {
        println(MyPlugin())
    }
""".trimIndent()

private val F15_CONFIG_KT = """
    package demo

    open class Table {
        protected fun col(name: String): String = name
    }

    object AppConfig {
        val used: String = System.getenv("USED") ?: "ok"
        val unused: String = System.getenv("X") ?: "a"
        const val VERSION: Int = 1
    }

    object UserSettings : Table() {
        val col = col("x")
    }

    class Holder {
        companion object Config {
            val companionVal: String = "ignored"
        }
    }

    fun main() {
        println(AppConfig.used)
        println(UserSettings)
        println(Holder())
    }
""".trimIndent()
