package io.pfaulabs.kotachi

import io.pfaulabs.kotachi.rules.Program
import io.pfaulabs.kotachi.semantic.ExtractionResult
import io.pfaulabs.kotachi.semantic.Extractor
import io.pfaulabs.kotachi.semantic.ProjectModel
import io.pfaulabs.kotachi.semantic.UnitModel
import java.io.OutputStream
import java.io.PrintStream
import java.nio.file.Path
import javax.tools.ToolProvider
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.assertEquals

internal data class TestProjectSpec(
    val kotlinRoots: List<String> = listOf("src/main/kotlin"),
    val javaRoots: List<String> = emptyList(),
    val resourceRoots: List<String> = emptyList(),
    val generatedRoots: List<String> = emptyList(),
    val otherClassesDirs: List<String> = emptyList(),
    val classpath: List<String> = emptyList(),
    val externalArtifacts: List<String> = emptyList(),
    val config: Config = Config(),
    val cacheDir: Path? = null,
)

internal data class TestUnitSpec(
    val id: String,
    val projectPath: String = ":",
    val sourceSet: String = "main",
    val isTest: Boolean = false,
    val isLibrary: Boolean = false,
    val kotlinRoots: List<String> = listOf("src/main/kotlin"),
    val javaRoots: List<String> = emptyList(),
    val resourceRoots: List<String> = emptyList(),
    val generatedRoots: List<String> = emptyList(),
    val classpath: List<String> = emptyList(),
    val dependencies: List<String> = emptyList(),
    val friends: List<String> = emptyList(),
    val externalArtifacts: List<String> = emptyList(),
    val otherClassesDirs: List<String> = emptyList(),
)

internal fun testUnitModel(spec: TestUnitSpec): UnitModel = UnitModel(
    id = spec.id,
    projectPath = spec.projectPath,
    sourceSet = spec.sourceSet,
    isTest = spec.isTest,
    isLibrary = spec.isLibrary,
    kotlinRoots = spec.kotlinRoots,
    javaRoots = spec.javaRoots,
    resourceRoots = spec.resourceRoots,
    generatedRoots = spec.generatedRoots,
    classpath = defaultTestClasspath() + spec.classpath,
    dependencies = spec.dependencies,
    friends = spec.friends,
    languageVersion = null,
    apiVersion = null,
    jvmTarget = "17",
    optIns = emptyList(),
    compilerPlugins = emptyList(),
    freeCompilerArgs = emptyList(),
    mainClasses = emptyList(),
    externalArtifacts = spec.externalArtifacts,
    otherClassesDirs = spec.otherClassesDirs,
)

internal fun testProjectModel(root: Path, spec: TestProjectSpec = TestProjectSpec()): ProjectModel = ProjectModel(
    root.toAbsolutePath().normalize().toString(),
    null,
    listOf(
        testUnitModel(
            TestUnitSpec(
                id = ":/main",
                kotlinRoots = spec.kotlinRoots,
                javaRoots = spec.javaRoots,
                resourceRoots = spec.resourceRoots,
                generatedRoots = spec.generatedRoots,
                classpath = spec.classpath,
                externalArtifacts = spec.externalArtifacts,
                otherClassesDirs = spec.otherClassesDirs,
            ),
        ),
    ),
)

internal fun extractMultiUnitProgram(
    root: Path,
    specs: List<TestUnitSpec>,
    config: Config = Config(),
    cacheDir: Path? = null,
): Program {
    val models = Config.resolveModels(root, config)
    val model = ProjectModel(root.toAbsolutePath().normalize().toString(), null, specs.map(::testUnitModel))
    val jdkHome = Path.of(System.getProperty("java.home"))
    val result = Extractor(model, jdkHome, cacheDir = cacheDir, semanticModels = models.semanticModels()).extract()
    val ok = when (result) {
        is ExtractionResult.Ok -> result
        is ExtractionResult.Failed -> error("extraction failed: ${result.errors}")
    }
    return Program(ok.facts, models)
}

internal fun extractTestProgram(root: Path, spec: TestProjectSpec = TestProjectSpec()): Program =
    extractMultiUnitProgram(
        root,
        listOf(
            TestUnitSpec(
                id = ":/main",
                kotlinRoots = spec.kotlinRoots,
                javaRoots = spec.javaRoots,
                resourceRoots = spec.resourceRoots,
                generatedRoots = spec.generatedRoots,
                classpath = spec.classpath,
                externalArtifacts = spec.externalArtifacts,
                otherClassesDirs = spec.otherClassesDirs,
            ),
        ),
        config = spec.config,
        cacheDir = spec.cacheDir,
    )

internal fun defaultTestClasspath(): List<String> =
    listOf(Path.of(Unit::class.java.protectionDomain.codeSource.location.toURI()).toAbsolutePath().toString())

internal fun compileJavaSources(sources: List<Path>, outDir: Path, classpath: Path? = null) {
    outDir.createDirectories()
    val compiler = checkNotNull(ToolProvider.getSystemJavaCompiler()) { "JDK compiler required" }
    val args = ArrayList<String>()
    args += listOf("--release", "17", "-d", outDir.toAbsolutePath().toString())
    if (classpath != null) {
        args += listOf("-cp", classpath.toAbsolutePath().toString())
    }

    sources.forEach { args += it.toAbsolutePath().toString() }
    val exit = compiler.run(null, null, null, *args.toTypedArray())
    assertEquals(0, exit, "javac failed compiling $sources")
}

internal fun writeFile(root: Path, rel: String, content: String) {
    val file = root.resolve(rel)
    file.parent.createDirectories()
    file.writeText(content)
}

@Suppress("MissingUseCall") // process-wide null sink for silent test Progress
private val NULL_PRINT_STREAM = PrintStream(OutputStream.nullOutputStream())

internal fun silentProgress(): Progress = Progress(false, NULL_PRINT_STREAM)
