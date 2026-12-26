package io.pfaulabs.kotachi

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Which names in Java sources count as uses of Kotlin. */
class JavaNamesTest {
    @Test
    fun `a name counts when it resolves to Kotlin or to nothing`(@TempDir root: Path) {
        writeFile(root, "app/demo/Store.kt", "package demo\nclass Store { var size = 1; fun put() = 1; fun of() = 2 }")
        writeFile(
            root,
            "app/demo/Box.java",
            """
            package demo;
            class Box {
                int total;
                static Box of() { return new Box(); }
                static int run(Store store) {
                    store.setSize(Box.of().total);
                    return store.getSize() + store.put() + store.missing();
                }
            }
            """.trimIndent(),
        )

        assertEquals(listOf("Store", "getSize", "missing", "put", "setSize", "size"), namesIn(root, "app"))
    }

    @Test
    fun `a Java method that may implement a Kotlin one counts`(@TempDir root: Path) {
        writeFile(root, "app/demo/Port.kt", "package demo\ninterface Port { fun open(): Int }")
        writeFile(
            root,
            "app/demo/Impl.java",
            "package demo; class Impl implements Port { public int open() { return own(); } " +
                "private static int own() { return 1; } }",
        )

        assertEquals(listOf("Port", "open"), namesIn(root, "app"))
    }

    @Test
    fun `a Java class of another module does not take the name of a Kotlin one`(@TempDir root: Path) {
        writeFile(root, "aa/demo/Dto.java", "package demo; public class Dto { public int size() { return 1; } }")
        writeFile(root, "zz/demo/Dto.kt", "package demo\nclass Dto { fun size() = 2 }")
        writeFile(root, "zz/demo/Use.java", "package demo; class Use { int run() { return new Dto().size(); } }")

        assertEquals(listOf("Dto", "size"), namesIn(root, "aa", "zz"))
    }

    @Test
    fun `sources count next to compiled classes, which do not name everything`(@TempDir root: Path) {
        writeFile(root, "app/demo/Base.kt", BASE)
        writeFile(
            root,
            "app/demo/Use.java",
            "package demo; class Use extends Base { int run() { return inherited() + BaseKt.LIMIT; } }",
        )
        writeFile(root, "other/Other.java", "class Other { }")
        compileJavaSources(listOf(root.resolve("other/Other.java")), root.resolve("classes"))

        val spec = TestUnitSpec(id = "app", kotlinRoots = listOf("app"), otherClassesDirs = listOf("classes"))
        val refs = extractMultiUnitProgram(root, listOf(spec)).facts.externalRefs
        assertTrue(refs.scannedOtherBytecode)
        assertEquals(listOf("Base", "BaseKt", "LIMIT", "inherited", "run"), refs.otherLangIdentifiersByUnit["app"])
    }

    /** Each method needs something of the Java frontend that the standalone session does not have by itself. */
    @Test
    fun `names in lambdas, method references, diamonds and static imports are resolved`(@TempDir root: Path) {
        writeFile(root, "app/demo/Store.kt", STORE)
        writeFile(
            root,
            "app/demo/Calls.java",
            """
            package demo;
            import static demo.Calls.Sizes.one;
            import java.util.List;
            import java.util.concurrent.Callable;
            class Calls {
                interface Sizes { static int one() { return 1; } }
                static class Impl implements Sizes { static int imported() { return one(); } }
                static List<Integer> all(Store store) { return List.of(store).stream().map(Store::third).toList(); }
                static class Holder<T> { }
                static <T> T pick(Holder<T> holder, Callable<T> call) throws Exception { return call.call(); }
                static int run(Store store) throws Exception { return pick(new Holder<>(), store::first); }
                static <T> T close(AutoCloseable resource, Callable<T> call) throws Exception {
                    return pick(new Holder<>(), () -> { try (resource) { return pick(new Holder<>(), call::call); } });
                }
                static int last(Store store) throws Exception { return close(null, () -> store.second()); }
            }
            """.trimIndent(),
        )

        assertEquals(listOf("Store", "first", "second", "third"), namesIn(root, "app"))
    }
}

private const val BASE = "package demo\nopen class Base { fun inherited() = 1 }\nconst val LIMIT = 1"
private const val STORE = "package demo\nclass Store { fun first() = 1; fun second() = 2; fun third() = 3 }"

private fun namesIn(root: Path, vararg units: String): List<String> {
    val specs = units.map { TestUnitSpec(id = it, projectPath = ":$it", kotlinRoots = listOf(it)) }
    return extractMultiUnitProgram(root, specs).facts.externalRefs.otherLangIdentifiersByUnit.values.flatten()
}
