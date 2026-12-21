package io.pfaulabs.kotachi.gradle

import io.pfaulabs.kotachi.api.Engine
import io.pfaulabs.kotachi.api.Fixing
import io.pfaulabs.kotachi.api.Request
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.Property
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import java.io.File
import java.io.ObjectOutputStream
import java.net.URLClassLoader

/**
 * Runs the analyzer in a Gradle worker process and writes its [io.pfaulabs.kotachi.api.Outcome]
 * to a file for [KotachiTask], since a work action returns nothing. The analyzer brings its own Kotlin
 * compiler and standard library, so its jars get a class loader of their own that shares only the API
 * package with this plugin. A worker process serves later builds too, and keeps the analyzer loaded.
 */
internal abstract class KotachiWork : WorkAction<KotachiWork.Parameters> {
    interface Parameters : WorkParameters {
        /** Ordered jars forming the analyzer runtime classpath. */
        val classpath: ConfigurableFileCollection

        val request: Property<Request>

        /** Set for `kotachiFix`; absent for `kotachiCheck`. */
        val fixing: Property<Fixing>

        /** The file to write the outcome to. */
        val outcome: Property<String>
    }

    override fun execute() {
        val engine = engine(parameters.classpath.files.toList())
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        thread.contextClassLoader = engine.javaClass.classLoader
        val outcome = try {
            val request = parameters.request.get()
            val fixing = parameters.fixing.orNull
            if (fixing == null) engine.check(request) else engine.fix(request, fixing)
        } finally {
            thread.contextClassLoader = previous
        }

        File(parameters.outcome.get()).outputStream().use { output ->
            ObjectOutputStream(output).use { it.writeObject(outcome) }
        }
    }

    private companion object {
        private const val CLASSPATH_JAR_NAME = "kotachi-classpath.jar"
        private var cached: CachedEngine? = null

        /** The analyzer for [jars]; reloads automatically when any jar changes. */
        @Synchronized
        fun engine(jars: List<File>): Engine {
            val key = cacheKey(jars)
            val current = cached
            if (current != null && current.key == key) {
                return current.engine
            }

            val urls = jars.map { it.toURI().toURL() }.toTypedArray()

            @Suppress("MissingUseCall") // ownership transfers to CachedEngine; closed on failure or eviction
            val loader = URLClassLoader("kotachi", urls, ApiOnly())
            var kept = false
            val engine = try {
                val created = loader.loadClass(Engine.IMPLEMENTATION).getConstructor().newInstance() as Engine
                val previous = cached
                cached = CachedEngine(key, loader, created)
                previous?.loader?.close()
                kept = true
                created
            } finally {
                if (!kept) {
                    loader.close()
                }
            }

            return engine
        }

        private fun cacheKey(jars: List<File>): String {
            // A local `-Pkotachi.home` install passes the single manifest-only pathing jar;
            // fingerprint its sibling jars so rebuilt installs reload cleanly.
            val tracked = if (jars.size == 1 && jars[0].name == CLASSPATH_JAR_NAME) {
                @Suppress("ForbiddenMethodCall") // sorted by file name
                jars[0].parentFile
                    ?.listFiles { file -> file.isFile && file.name.endsWith(".jar") }
                    ?.sortedBy { it.name }
                    ?: jars
            } else {
                jars
            }
            return tracked.joinToString(";") { "${it.absolutePath}:${it.length()}:${it.lastModified()}" }
        }
    }
}

private class CachedEngine(val key: String, val loader: URLClassLoader, val engine: Engine)

/** The parent of the analyzer's class loader: the JDK, and the API package from this plugin. */
private class ApiOnly : ClassLoader("kotachi-api", getPlatformClassLoader()) {
    private val api: ClassLoader = Engine::class.java.classLoader
    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (name.startsWith(API_PACKAGE)) {
            val loaded = api.loadClass(name)
            if (resolve) {
                resolveClass(loaded)
            }

            return loaded
        }

        return super.loadClass(name, resolve)
    }

    companion object {
        private const val API_PACKAGE = "io.pfaulabs.kotachi.api."

        init {
            registerAsParallelCapable()
        }
    }
}
