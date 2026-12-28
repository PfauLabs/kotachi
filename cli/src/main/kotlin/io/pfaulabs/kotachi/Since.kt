package io.pfaulabs.kotachi

import io.pfaulabs.kotachi.semantic.UnitModel
import java.io.IOException
import java.io.OutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.TreeSet
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

/** What a git hook sets for its own repository and index, which would lead git astray in another one. */
private val GIT_HOOK_VARIABLES = setOf(
    "GIT_DIR",
    "GIT_WORK_TREE",
    "GIT_INDEX_FILE",
    "GIT_PREFIX",
    "GIT_COMMON_DIR",
    "GIT_OBJECT_DIRECTORY",
)

/** The mode of a submodule's entry in `git ls-files --stage`. */
private const val SUBMODULE = "160000 "

/** The commit where the work tree of the repository at [top] went apart from [revision]. */
internal class Base private constructor(val revision: String, private val top: Path, private val commit: String) {
    /**
     * Fingerprints of the findings the project of [session] had at this commit, by its settings of today: a rule that
     * was turned on since has old findings too.
     */
    fun known(session: Session, err: PrintStream): Set<String> {
        session.progress.say("checking the project as it was, for --since $revision")
        val temp = Files.createTempDirectory("kotachi-since-").toRealPath()
        // A build without a name of its own is named after its directory.
        val tree = temp.resolve("tree").resolve(top.name)
        try {
            write(top, commit, tree, readBy(session))
            return findingsIn(tree, temp.resolve("model"), session)
        } catch (e: ToolError) {
            val message = e.message.replace("$tree/", "")
            throw ToolError("--since $revision: the project cannot be checked as it was then: $message", e)
        } catch (e: IOException) {
            throw ToolError("--since $revision: cannot write the project as it was then: $e", e)
        } finally {
            delete(temp, err)
        }
    }

    private fun findingsIn(tree: Path, modelDir: Path, session: Session): Set<String> {
        val root = tree.resolve(top.relativize(session.root).toString())
        if (!GradleModelLoader.isBuildRoot(root)) {
            return emptySet()
        }

        val loaded = GradleModelLoader(root, session.progress, modelDir).load(session.exclude)
        for (path in loaded.model.units.flatMap(::outputsIn)) {
            // What an earlier build left in `build/` and no task of the model writes.
            val then = root.resolve(path)
            if (then.startsWith(root) && !then.exists()) {
                copy(session.root.resolve(root.relativize(then).toString()), then, tree)
            }
        }

        val analysis = PrintStream(OutputStream.nullOutputStream()).use { quiet ->
            analyze(loaded.copy(project = session.root), session.config, session.selected, session.progress, quiet)
        }
        return when (analysis) {
            is Analysis.Failed -> throw ToolError(analysis.report.removePrefix("error: ").trimEnd())

            is Analysis.Done -> analysis.triaged.active.mapTo(TreeSet()) { finding ->
                // Files outside of the build are known by their absolute path.
                val key = finding.key.replace(tree.invariantSeparatorsPathString, top.invariantSeparatorsPathString)
                finding.copy(key = key).fingerprint
            }
        }
    }

    private fun outputsIn(unit: UnitModel): List<String> = buildList {
        addAll(unit.generatedRoots)
        addAll(unit.otherClassesDirs)
        addAll(unit.classpath)
    }

    companion object {
        /** Looks up where `HEAD` of the repository around [dir] left the history of [revision]. */
        fun find(dir: Path, revision: String): Base {
            val (exitCode, stdout, stderr) = git(dir, "rev-parse", "--show-toplevel")
            if (exitCode != 0) {
                throw ToolError("--since needs a git repository: ${stderr.trim()}")
            }

            val repo = Path.of(stdout.trimEnd('\r', '\n')).toRealPath()
            if (!hasCommit(repo, revision)) {
                throw ToolError(
                    "--since: there is no commit `$revision` here; a shallow clone lacks it until it is fetched, " +
                        "with `fetch-depth: 0` of actions/checkout for example",
                )
            }

            return Base(revision, repo, mergeBase(repo, revision))
        }

        private fun mergeBase(repo: Path, revision: String): String {
            val (exitCode, stdout) = git(repo, "merge-base", "--end-of-options", revision, "HEAD")
            if (exitCode != 0) {
                throw ToolError(
                    "--since: `$revision` and HEAD have no commit in common here; a shallow clone may lack it, " +
                        "and `git fetch --unshallow` gets it",
                )
            }

            return stdout.trim()
        }
    }
}

/**
 * Writes the repository [repo] as it was at [commit] into the new directory [to], as a repository of its own that
 * borrows the objects of [repo]: builds ask git for their version. Nothing is written into [repo].
 */
private fun write(repo: Path, commit: String, to: Path, read: Set<Path>) {
    requireGit(repo, "clone", "--quiet", "--shared", "--no-checkout", "--", repo.toString(), to.toString())
    requireGit(to, "update-ref", "--no-deref", "HEAD", commit)
    requireGit(to, "read-tree", commit)
    // Run in the repository itself, whose settings (line ends, filters) apply.
    requireGit(repo, "checkout-index", "--all", "--prefix=$to/", index = to.resolve(".git/index"))
    lendIgnored(repo, to, read)

    for (entry in requireGit(to, "ls-files", "-z", "--stage").split('\u0000')) {
        val name = entry.substringAfter('\t')
        if (entry.startsWith(SUBMODULE) && repo.resolve(name).resolve(".git").exists()) {
            val then = entry.removePrefix(SUBMODULE).substringBefore(' ')
            val submodule = repo.resolve(name)
            write(submodule, if (hasCommit(submodule, then)) then else "HEAD", to.resolve(name), read)
        }
    }
}

/**
 * Copies what git ignores in [repo], which has no history, as it is today: single files, which the build may need
 * (`local.properties`), and of ignored directories what kotachi [read] today. The rest, such as `build/` and
 * `.gradle/`, Gradle makes anew.
 */
private fun lendIgnored(repo: Path, to: Path, read: Set<Path>) {
    val names = requireGit(repo, "ls-files", "-z", "--others", "--ignored", "--exclude-standard", "--directory")
    for (name in names.split('\u0000').filter { it.isNotEmpty() }) {
        val ignored = repo.resolve(name)
        val wanted = when {
            !name.endsWith("/") -> listOf(ignored)
            ignored.name.startsWith(".") -> emptyList()
            read.any { ignored.startsWith(it) } -> listOf(ignored)
            else -> read.filter { it.startsWith(ignored) }
        }
        wanted.forEach { copy(it, to.resolve(repo.relativize(it).toString()), to) }
    }
}

/** Every source root and library of [session], apart from what builds generate. */
private fun readBy(session: Session): Set<Path> = session.loaded.model.units.flatMapTo(TreeSet()) { unit ->
    sourcesOf(unit).map { session.root.resolve(it) }
}

private fun sourcesOf(unit: UnitModel): List<String> = buildList {
    addAll(unit.kotlinRoots)
    addAll(unit.javaRoots)
    addAll(unit.resourceRoots)
    addAll(unit.inactiveRoots)
    addAll(unit.otherSourceDirs)
    addAll(unit.classpath)
}

/** Copies the file [from], or the files under it, to where [to] in the older [tree] has none. */
private fun copy(from: Path, to: Path, tree: Path) {
    // The directory for temporary files may be an ignored one.
    if (!from.exists() || tree.startsWith(from)) {
        return
    }

    @Suppress("ForbiddenMethodCall") // the copies are the same in any order
    val files = Files.walk(from).use { paths -> paths.filter { it.isRegularFile() }.toList() }
    for (file in files) {
        val target = to.resolve(from.relativize(file).toString())
        if (hasRoom(target, tree)) {
            target.parent.createDirectories()
            Files.copy(file, target)
        }
    }
}

/** Nothing is at [target], and no link or file of the older [tree] is above it: a link can lead anywhere. */
private fun hasRoom(target: Path, tree: Path): Boolean = !target.exists(LinkOption.NOFOLLOW_LINKS) &&
    generateSequence(target.parent) { it.parent }
        .takeWhile { it != tree }
        .all { it.isDirectory(LinkOption.NOFOLLOW_LINKS) || !it.exists(LinkOption.NOFOLLOW_LINKS) }

/** Deletes [dir] without following links. A Gradle daemon may still hold a file on Windows, which spoils no result. */
@OptIn(ExperimentalPathApi::class)
private fun delete(dir: Path, err: PrintStream) {
    try {
        dir.deleteRecursively()
    } catch (e: IOException) {
        err.println("note: could not delete $dir: $e")
    }
}

private fun hasCommit(repo: Path, revision: String): Boolean =
    git(repo, "rev-parse", "--quiet", "--verify", "--end-of-options", "$revision^{commit}").exitCode == 0

@IgnorableReturnValue
private fun requireGit(dir: Path, vararg args: String, index: Path? = null): String {
    val (exitCode, stdout, stderr) = git(dir, *args, index = index)
    if (exitCode != 0) {
        throw ToolError("git ${args.first()}: ${stderr.trim()}")
    }

    return stdout
}

private fun git(dir: Path, vararg args: String, index: Path? = null): ProcessResult = try {
    runProcess(listOf("git", *args), dir) { environment ->
        leaveGitHook(environment)
        environment["GIT_LFS_SKIP_SMUDGE"] = "1" // Git LFS would download older files into the repository.
        index?.let { environment["GIT_INDEX_FILE"] = it.toString() }
    }
} catch (e: IOException) {
    throw ToolError("--since needs the `git` command on PATH", e)
}

/** Takes the variables out of [environment] that git sets for its hooks. */
internal fun leaveGitHook(environment: MutableMap<String, String>) {
    environment.keys.removeAll(GIT_HOOK_VARIABLES)
}
