# skipped-test

**Profile:** experimental · **Severity:** error · **Category:** Tests · **Precision:** 1.00 (1/1, 95% CI [0.21, 1.00]; < 30 findings)

A JUnit Jupiter test that never runs. Jupiter runs a `@Test` method only if it returns `void` and is not private, and passes over any other one without failing the build. In Kotlin the result type is mostly inferred: `@Test fun x() = runBlocking { ... }` returns whatever its last call does, and `assertThrows` returns the exception.

```text
error[skipped-test]: JUnit never runs `ParseTest.rejectsText`: it returns `NumberFormatException`
  --> src/test/kotlin/demo/ParseTest.kt:13:9
   |
13 |     fun rejectsText() = assertThrows<NumberFormatException> { parse("x") }
   |         ^^^^^^^^^^^
   = evidence: JUnit Jupiter passes over private `@Test` methods and those that do not return `void`
   = fix: declare the result type `: Unit` or use a block body
   = legit if: another engine runs it; then say so with `// kotachi-ignore[skipped-test]: <which engine>`
```

## Fix

Declare the result type (`fun rejects(): Unit = runBlocking { ... }`) or use a block body, and make the test non-private.

## When it stays silent

Guards are tested under [`tests/fixtures/skipped-test/variants/`](../../tests/fixtures/skipped-test/variants/):

- The inferred or declared result is `Unit` or an alias of it, as the `TestResult` of `runTest` is on the JVM.
- JUnit 4 and TestNG tests: JUnit 4 fails on such a method by itself.
- `@TestFactory` and `@TestTemplate` methods.

## Suppression

```kotlin
// kotachi-ignore[skipped-test]: run by our own engine, which prints the result
@Test
fun benchmark() = measure { parse("1") }
```

Use `// kotachi-ignore-file[skipped-test]: <reason>` for a whole file, or `@Suppress("kotachi:skipped-test")` with an adjacent `// <reason>` comment.
