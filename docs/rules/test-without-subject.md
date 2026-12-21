# test-without-subject

**Profile:** experimental · **Severity:** error · **Category:** Tests · **Precision:** 1.00 (5/5, 95% CI [0.57, 1.00]; < 30 findings)

Tests that never reach production code: they check a private copy of the logic, a constant or nothing, so they stay green whatever happens to the code they are named after. Reported once per test class.

```text
error[test-without-subject]: none of the 2 tests in `PrefixTest` reaches production code
  --> src/test/kotlin/demo/PrefixTest.kt:10:9
   |
10 |     fun findsPrefix() {
   |         ^^^^^^^^^^^
   = evidence: tests that cannot fail when production code breaks: `findsPrefix` at src/test/kotlin/demo/PrefixTest.kt:10:9, `noPrefix` at src/test/kotlin/demo/PrefixTest.kt:15:9
   = evidence: followed through test helpers, properties, supertypes and lifecycle methods; all they call is test code, the standard library and testing tools
   = fix: call the production code the test is named after instead of a copy of it, or delete the test
   = legit if: the test checks the standard library or a tool on purpose; then say so with `// kotachi-ignore[test-without-subject]: <what it checks>`
```

## Fix

Call the production code the test is named after instead of a copy of it, or delete the test.

## When it stays silent

Guards are tested under [`tests/fixtures/test-without-subject/variants/`](../../tests/fixtures/test-without-subject/variants/):

- The test reaches a production declaration through any chain of test helpers, properties, supertypes or lifecycle methods.
- It calls a library other than the Kotlin and Java standard libraries and testing tools (JUnit, kotest, MockK, Mockito, AssertJ, Truth, Turbine): it may pin that library's behavior.
- It can reach code or files indirectly: file access, reflection, processes, `@RunWith`, `@ExtendWith`, `@SpringBootTest` or any other annotation of a framework, or a library base class.
- Modules without production code to test.

## Suppression

```kotlin
// kotachi-ignore[test-without-subject]: pins the rounding of java.math on the CI JDK
class RoundingTest
```

Use `// kotachi-ignore-file[test-without-subject]: <reason>` for a whole file, or `@Suppress("kotachi:test-without-subject")` with an adjacent `// <reason>` comment.
