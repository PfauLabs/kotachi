package io.pfaulabs.kotachi

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/** Two modules that do not see each other may have Java classes of one name. `aa` comes first in every case. */
class JavaClassesTest {
    @Test
    fun `a module finds its own class, its nested class and its superclass`(@TempDir root: Path) {
        writeFile(root, "aa/com/acme/Dto.java", "package com.acme; public class Dto extends Base { }")
        writeFile(root, "aa/com/acme/Base.java", "package com.acme; public class Base { }")
        writeFile(
            root,
            "zz/com/acme/Dto.java",
            "package com.acme; public class Dto extends Base { public static class Part { public int size; } }",
        )
        writeFile(root, "zz/com/acme/Base.java", "package com.acme; public class Base { public int id; }")
        writeFile(root, "zz/com/acme/Main.kt", "package com.acme\nfun main() = println(Dto().id + Dto.Part().size)")

        assertAnalyzed(root, unit("aa"), unit("zz"))
    }

    @Test
    fun `a module finds the class of a library and of the JDK`(@TempDir root: Path) {
        writeFile(root, "library/android/util/Log.java", LOG.format("public static int d(String text) { return 0; }"))
        val classes = root.resolve("classes")
        compileJavaSources(listOf(root.resolve("library/android/util/Log.java")), classes)
        writeFile(root, "aa/android/util/Log.java", LOG.format("public static int standIn() { return 1; }"))
        writeFile(root, "aa/java/util/UUID.java", "package java.util; public class UUID { }")
        writeFile(root, "aa/com/acme/Test.kt", "package com.acme\nval own = android.util.Log.standIn()")
        writeFile(
            root,
            "zz/com/acme/Main.kt",
            "package com.acme\nfun main() = println(android.util.Log.d(java.util.UUID.randomUUID().toString()))",
        )

        assertAnalyzed(root, unit("aa", listOf(classes.toString())), unit("zz", listOf(classes.toString())))
    }
}

private const val LOG = "package android.util; public class Log { %s }"

/** Extraction fails on any reference the frontend cannot resolve. */
private fun assertAnalyzed(root: Path, vararg units: TestUnitSpec) {
    assertEquals(units.map { it.id }, extractMultiUnitProgram(root, units.toList()).units.keys.toList())
}

private fun unit(id: String, classpath: List<String> = emptyList()) =
    TestUnitSpec(id = id, projectPath = ":$id", kotlinRoots = listOf(id), classpath = classpath)
