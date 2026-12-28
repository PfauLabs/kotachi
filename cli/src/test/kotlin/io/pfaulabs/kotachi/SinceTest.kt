package io.pfaulabs.kotachi

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectory
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.deleteExisting
import kotlin.io.path.listDirectoryEntries
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * `kotachi check --since` on repositories made here. kotachi runs in a process of its own, with a temporary directory
 * that has to be empty afterwards.
 */
class SinceTest {
    @TempDir
    lateinit var dir: Path

    private val repo: Path by lazy { dir.toRealPath().resolve("repo").createDirectory() }
    private val temp: Path by lazy { dir.toRealPath().resolve("temp").createDirectory() }

    @Test
    fun `old findings are hidden, and those a change causes elsewhere are not`() {
        Fixtures.addWrapper(repo)
        write("settings.gradle.kts" to "", "build.gradle.kts" to BUILD, ".gitignore" to IGNORED)
        write("$SOURCES/Main.kt" to demo("fun main() = used()"))
        write("$SOURCES/Other.kt" to demo("fun used() = Unit", "fun old() = Unit"))
        commit()

        // The last call goes away in one file, which leaves the function in the other one unused.
        // Lines above the old finding move it.
        git("switch", "-qc", "branch")
        write("$SOURCES/Main.kt" to demo("fun main() = Unit"))
        commit()
        write("$SOURCES/Other.kt" to demo("// New.", "fun used() = Unit", "fun old() = Unit"))
        write("$SOURCES/Untracked.kt" to demo("fun untracked() = Unit"))

        // What happens on main later does not count as a change of the branch.
        val later = git("commit-tree", "-p", "main", "-m", "later", git("mktree").trim()).trim()
        git("update-ref", "refs/heads/main", later)

        val status = git("status", "--porcelain")
        val index = Files.readAllBytes(repo.resolve(".git/index")).toList()
        assertEquals(Found(1, "untracked", "used"), since("main"))
        assertEquals(Found(2, "untracked"), since("HEAD"))
        assertEquals(status, git("status", "--porcelain"))
        assertEquals(index, Files.readAllBytes(repo.resolve(".git/index")).toList())
    }

    @Test
    fun `a build below the top gets what it needs besides its own files`() {
        // A plugin of an included build, and the sources of a submodule.
        write("logic/settings.gradle" to "", "logic/build.gradle" to "plugins { id 'groovy-gradle-plugin' }")
        write("logic/src/main/groovy/logic.gradle" to "ext.fromLogic = true")
        val shared = dir.toRealPath().resolve("shared").createDirectory()
        val long = "package shared\n\n" + (0..800).joinToString("\n") { "fun long$it() = $it" }
        writeFile(shared, "src/Long.kt", long)
        git("init", "-qb", "main", at = shared)
        commit(at = shared)
        git("init", "-qb", "main")
        git("-c", "protocol.file.allow=always", "submodule", "--quiet", "add", shared.toString(), "shared")

        // Ignored files: settings, a source directory, a package named like build output, what a build left there.
        write(".gitignore" to IGNORED + "local.properties\ngen/\n")
        write("app/local.properties" to "main=demo.MainKt")
        write("app/gen/Gen.kt" to demo("fun gen() = Unit"))
        write("app/$SOURCES/build/Built.kt" to demo("fun built() = Unit"))
        write("app/build/left/Left.kt" to demo("fun left() = Unit"))
        write("app/settings.gradle.kts" to """pluginManagement { includeBuild("../logic") }""")
        Fixtures.addWrapper(repo.resolve("app"))
        write("app/build.gradle.kts" to BUILD_THAT_NEEDS_MORE)
        val main = "fun main() = listOf(gen(), built(), left(), shared.long1()).forEach(::println)"
        write("app/$SOURCES/Main.kt" to demo(main, "fun old() = Unit"))
        commit()
        write("app/$SOURCES/New.kt" to demo("fun fresh() = Unit"))
        writeFile(repo.resolve("shared"), "src/Long.kt", "// New.\n" + long)

        // A git hook points these at its own repository and index.
        val hook = mapOf("GIT_DIR" to ".git", "GIT_INDEX_FILE" to ".git/none").mapValues { "$repo/${it.value}" }
        assertEquals(listOf("fresh"), since("HEAD", "app", "unwired-code,long-file", hook).names)
    }

    @Test
    fun `nothing is written through a link of the older state`() {
        // What is an ignored directory with sources today was a link out of the repository.
        val outside = dir.toRealPath().resolve("outside").createDirectory()
        Fixtures.addWrapper(repo)
        write("settings.gradle.kts" to "", "build.gradle.kts" to BUILD + GENERATED)
        write(".gitignore" to IGNORED, "$SOURCES/Main.kt" to demo("fun main() = Unit", "fun old() = Unit"))
        repo.resolve("gen").createSymbolicLinkPointingTo(outside)
        commit()

        repo.resolve("gen").deleteExisting()
        write(".gitignore" to IGNORED + "gen/\n", "gen/Gen.kt" to demo("fun gen() = Unit"))
        assertEquals(Found(1, "gen"), since("HEAD"))
        assertEquals(emptyList(), outside.listDirectoryEntries())
    }

    @Test
    fun `a project that is new has no old findings`() {
        write("README" to "", ".gitignore" to IGNORED)
        commit()
        Fixtures.addWrapper(repo)
        write("settings.gradle.kts" to "", "build.gradle.kts" to BUILD)
        write("$SOURCES/Main.kt" to demo("fun main() = Unit", "fun fresh() = Unit"))
        assertEquals(Found(0, "fresh"), since("HEAD"))
    }

    @Test
    fun `an older state that does not compile is an error`() {
        Fixtures.addWrapper(repo)
        write("settings.gradle.kts" to "", "build.gradle.kts" to BUILD, ".gitignore" to IGNORED)
        write("$SOURCES/Main.kt" to demo("fun main() = missing()"))
        commit()
        write("$SOURCES/Main.kt" to demo("fun main() = Unit", "fun fresh() = Unit"))
        val result = check("HEAD")
        assertEquals(EXIT_ERROR, result.exitCode)
        assertContains(result.stderr, "error: --since HEAD: the project cannot be checked as it was then: ")
        assertContains(result.stderr, "\n  $SOURCES/Main.kt:3:14: Unresolved reference 'missing'")
    }

    @Test
    fun `mistakes end the run before the first check`() {
        fun fails(message: String, vararg args: String) {
            val result = kotachi(repo, args.toList())
            assertEquals(EXIT_ERROR, result.exitCode)
            assertContains(result.stderr, message)
        }

        // Gradle would fail on this one.
        write("settings.gradle.kts" to BROKEN)
        fails("--since needs a git repository", "--since", "HEAD")
        commit()
        fails("no commit `gone` here; a shallow clone", "--since", "gone")
        fails("no commit `--all` here", "--since=--all")
        fails("--since and --write-baseline cannot", "--since", "main", "--write-baseline", "b.json")
        fails("no such option --since", "fix", "--since", "main")

        git("switch", "-q", "--orphan", "lonely")
        write("settings.gradle.kts" to BROKEN)
        commit()
        fails("`main` and HEAD have no commit in common here", "--since", "main")
    }

    private data class Found(val preexisting: Int, val names: List<String>) {
        constructor(preexisting: Int, vararg names: String) : this(preexisting, names.toList())
    }

    /** The names in backticks that the messages of the new findings begin with, sorted. */
    private fun since(
        revision: String,
        at: String = "",
        only: String = "unwired-code",
        environment: Map<String, String> = emptyMap(),
    ): Found {
        val result = check(revision, at, only, environment)
        val report = Json.parseToJsonElement(result.stdout.ifEmpty { error(result.stderr) }).jsonObject
        val names = report.getValue("findings").jsonArray.map { finding ->
            finding.jsonObject.getValue("message").jsonPrimitive.content.substringAfter('`').substringBefore('`')
        }
        return Found(report.getValue("preexisting").jsonPrimitive.int, names.sorted())
    }

    private fun check(
        revision: String,
        at: String = "",
        only: String = "unwired-code",
        environment: Map<String, String> = emptyMap(),
    ): ProcessResult = kotachi(
        repo.resolve(at),
        listOf("--only", only, "--format", "json", "--since", revision),
        environment,
    )

    private fun kotachi(at: Path, args: List<String>, environment: Map<String, String> = emptyMap()): ProcessResult {
        val java = Path.of(System.getProperty("java.home"), "bin", "java").toString()
        val classpath = System.getProperty("java.class.path")
        val command = listOf(java, "-Xss16m", "-Djava.io.tmpdir=$temp", "-cp", classpath, "io.pfaulabs.kotachi.MainKt")
        val result = runProcess(command + args, at) {
            it["KOTACHI_NO_CACHE"] = "1"
            it += environment
        }
        assertEquals(emptyList(), temp.listDirectoryEntries("kotachi-since-*"), "left behind")
        return result
    }

    /** A file of the package `demo` with these [parts]. */
    private fun demo(vararg parts: String): String = parts.joinToString("\n\n", "package demo\n\n", "\n")

    private fun write(vararg files: Pair<String, String>) {
        for ((path, text) in files) {
            writeFile(repo, path, text)
        }
    }

    private fun commit(at: Path = repo) {
        if (!Files.exists(at.resolve(".git"))) {
            git("init", "-qb", "main", at = at)
        }

        git("add", "-A", at = at)
        git("commit", "-qm", "x", at = at)
    }

    @IgnorableReturnValue
    private fun git(vararg args: String, at: Path = repo): String {
        val user = listOf("-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false")
        val result = runProcess(listOf("git") + user + args, at)
        assertEquals(0, result.exitCode, "git ${args.toList()}: ${result.stderr}")
        return result.stdout
    }

    private companion object {
        const val SOURCES = "src/main/kotlin/demo"
        const val BROKEN = """error("loaded")"""
        val IGNORED = listOf(".gradle/", ".kotlin/", "build/").joinToString("\n", postfix = "\n")
        val BUILD = """
            plugins {
                kotlin("jvm") version "2.5.0"
                application
            }
            repositories { mavenCentral() }
            application { mainClass.set("demo.MainKt") }
        """.trimIndent() + "\n"
        const val GENERATED = """kotlin.sourceSets.main { kotlin.srcDir("gen") }"""
        val BUILD_THAT_NEEDS_MORE = """
            plugins {
                kotlin("jvm") version "2.5.0"
                application
                id("logic")
            }
            repositories { mavenCentral() }
            application { mainClass.set(file("local.properties").readText().trim().substringAfter('=')) }
            version = providers.exec { commandLine("git", "rev-parse", "HEAD") }.standardOutput.asText.get().trim()
            kotlin.sourceSets.main { kotlin.srcDirs("gen", "build/left", "../shared/src") }
        """.trimIndent() + "\n"
    }
}
