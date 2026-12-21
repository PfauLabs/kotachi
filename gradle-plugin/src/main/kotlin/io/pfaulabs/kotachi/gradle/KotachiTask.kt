package io.pfaulabs.kotachi.gradle

import io.pfaulabs.kotachi.api.Configuration
import io.pfaulabs.kotachi.api.Fixing
import io.pfaulabs.kotachi.api.Outcome
import io.pfaulabs.kotachi.api.Request
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.options.Option
import org.gradle.work.DisableCachingByDefault
import org.gradle.workers.WorkerExecutor
import java.io.File
import java.io.ObjectInputStream
import java.lang.management.ManagementFactory
import java.nio.file.Files
import javax.inject.Inject

/**
 * Runs the kotachi analyzer on the model the `kotachiModel` tasks wrote, in a worker process (see
 * [KotachiWork]). The analyzer classpath is resolved through Gradle's isolated `kotachiAnalyzer`
 * configuration from Maven Central (or a corporate mirror); `-Pkotachi.home` points at a local
 * CLI install instead.
 */
@DisableCachingByDefault(because = "it runs over the whole build; its inputs are every source and classpath")
abstract class KotachiTask : DefaultTask() {
    @get:Internal
    abstract val buildRoot: DirectoryProperty

    @get:Internal
    abstract val modelDir: DirectoryProperty

    @get:Internal
    abstract val expectedModelFiles: ListProperty<String>

    /** A local kotachi CLI install (the directory with `bin` and `lib`) to run instead of Maven resolution. */
    @get:Internal
    abstract val distributionHome: Property<String>

    /** Analyzer jars resolved from Gradle's `kotachiAnalyzer` configuration. */
    @get:Classpath
    abstract val analyzerClasspath: ConfigurableFileCollection

    @get:Internal
    abstract val kotachiOpts: Property<String>

    /** The `kotachi { }` block of settings; absent when the block sets nothing. */
    @get:Input
    @get:Optional
    abstract val settings: Property<Configuration>

    // Gradle owns --profile (build profiling), so the rule profile takes a longer name.
    @get:Input
    @get:Optional
    @get:Option(option = "rule-profile", description = "Rule profile: slop, architecture, experimental or all.")
    abstract val ruleProfile: Property<String>

    @get:Input
    @get:Optional
    @get:Option(option = "only", description = "Comma-separated rules to run, whatever the profile.")
    abstract val only: Property<String>

    @get:Input
    @get:Optional
    @get:Option(option = "ignore", description = "Comma-separated rules to skip.")
    abstract val ignore: Property<String>

    @get:Input
    @get:Optional
    @get:Option(option = "exclude", description = "Comma-separated Gradle projects to leave out, e.g. :legacy.")
    abstract val exclude: Property<String>

    @get:Input
    @get:Optional
    @get:Option(option = "baseline", description = "Hide the findings recorded in this baseline file.")
    abstract val baseline: Property<String>

    @get:Inject
    protected abstract val workers: WorkerExecutor

    /**
     * Runs the analyzer, [fixing] the build when it is set and checking it otherwise; [format] and
     * [writeBaseline] are `kotachiCheck`'s.
     */
    protected fun run(fixing: Fixing?, format: String? = null, writeBaseline: String? = null): Outcome {
        removeStaleModels()
        val root = buildRoot.get().asFile
        val classpathFiles = resolveAnalyzerClasspath()

        val result = File(temporaryDir, "outcome.bin")
        val queue = workers.processIsolation { spec ->
            spec.forkOptions { fork ->
                val extra = kotachiOpts.orNull.orEmpty().trim()
                    .takeIf { it.isNotEmpty() }
                    ?.split(WHITESPACE)
                    .orEmpty()
                // Gradle gives workers 512 MB; the CLI's JVM takes a quarter of the memory, as by default.
                if (extra.none { it.startsWith("-Xmx") }) {
                    fork.maxHeapSize = "${workerHeapMb()}m"
                }

                fork.jvmArgs(jvmArgs() + extra)
            }
        }
        queue.submit(KotachiWork::class.java) { parameters ->
            parameters.classpath.from(classpathFiles)
            parameters.request.set(request(root, format, writeBaseline))
            parameters.fixing.set(fixing)
            parameters.outcome.set(result.absolutePath)
        }
        queue.await()
        return result.inputStream().use { input ->
            ObjectInputStream(input).use { it.readObject() as Outcome }
        }
    }

    /** Writes [outcome]'s report (to [outputFile] or the console) and logs any error messages. */
    protected fun report(outcome: Outcome, outputFile: File? = null) {
        if (outputFile != null) {
            outputFile.parentFile?.mkdirs()
            outputFile.writeText(outcome.report)
        } else if (outcome.report.isNotEmpty()) {
            logger.quiet(outcome.report.trimEnd('\n'))
        }

        if (outcome.messages.isNotBlank()) {
            logger.error(outcome.messages.trimEnd('\n'))
        }

        outputFile?.let { logger.lifecycle("kotachi report: {}", it) }
    }

    private fun resolveAnalyzerClasspath(): List<File> {
        val home = distributionHome.map { File(it) }.orNull
        if (home != null) {
            val classpathJar = File(home, CLASSPATH_JAR)
            if (!classpathJar.isFile) {
                throw GradleException("no kotachi install at $home: $CLASSPATH_JAR is missing")
            }

            return listOf(classpathJar)
        }

        val resolved = analyzerClasspath.files.toList()
        if (resolved.isEmpty()) {
            throw GradleException(
                "no kotachi analyzer jars resolved for ${PluginInfo.version}; " +
                    "configure mavenCentral() (or a mirror) or pass -Pkotachi.home=<install>",
            )
        }

        return resolved
    }

    private fun removeStaleModels() {
        val dir = modelDir.get().asFile.toPath()
        if (!Files.isDirectory(dir)) {
            return
        }

        val expected = expectedModelFiles.get().toSet()
        @Suppress("ForbiddenMethodCall") // deleting stale models; order does not matter
        Files.newDirectoryStream(dir, "*.json").use { entries ->
            for (entry in entries) {
                if (entry.fileName.toString() !in expected) {
                    Files.deleteIfExists(entry)
                }
            }
        }
    }

    private fun request(root: File, format: String?, writeBaseline: String?): Request {
        fun list(option: Property<String>): List<String>? =
            option.orNull?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }

        fun path(option: String?): String? =
            option?.let { (File(it).takeIf(File::isAbsolute) ?: File(root, it)).absolutePath }

        return Request(
            root.absolutePath,
            modelDir.get().asFile.absolutePath,
            settings.orNull,
            ruleProfile.orNull,
            list(only),
            list(ignore),
            list(exclude),
            format,
            path(baseline.orNull),
            path(writeBaseline),
        )
    }

    /** What the CLI's launcher gives the JVM. */
    private fun jvmArgs(): List<String> {
        val args = listOf("-Xss16m", "-XX:+UseParallelGC")
        // The worker runs on Gradle's JVM, as this task does.
        return if (Runtime.version().feature() >= UNSAFE_WARNING_JAVA) {
            args + "--sun-misc-unsafe-memory-access=allow"
        } else {
            args
        }
    }

    private fun workerHeapMb(): Long {
        val bytes = (ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean)
            ?.totalMemorySize
            ?.takeIf { it > 0L }
            ?: return DEFAULT_HEAP_MB
        return (bytes / HEAP_FRACTION / MEGABYTE).coerceIn(MIN_HEAP_MB, MAX_HEAP_MB)
    }

    private companion object {
        const val CLASSPATH_JAR = "lib/kotachi-classpath.jar"
        const val MEGABYTE = 1024L * 1024L
        const val HEAP_FRACTION = 4L
        const val MIN_HEAP_MB = 512L
        const val MAX_HEAP_MB = 8192L
        const val DEFAULT_HEAP_MB = 1024L
        const val UNSAFE_WARNING_JAVA = 23
        val WHITESPACE = Regex("\\s+")
    }
}
