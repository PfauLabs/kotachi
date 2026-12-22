# unread-property

**Profile:** experimental · **Severity:** warning · **Category:** State · **Precision:** 0.85 (269/318, 95% CI [0.80, 0.88]; 0.78 on unseen code before the fixes)

A constructor property that production code fills in and never reads: the value is computed, passed along and lost. Often it is information somebody meant to show or act on, such as a list of skipped checks that no report mentions.

```text
warning[unread-property]: production code fills in `Report.skipped` but never reads it
 --> src/main/kotlin/demo/Report.kt:4:39
  |
4 | data class Report(val files: Int, val skipped: List<String>, val checked: Int)
  |                                       ^^^^^^^
   = evidence: `Report` is built by 1 production reference: src/main/kotlin/demo/Report.kt:8:12
   = evidence: nothing reads `Report.skipped` by name, tests included
   = evidence: production code does not log, serialize or compare values of the class, or use them as keys
   = fix: read `skipped` where it was meant to matter, or remove it and the code that computes it
   = legit if: something kotachi cannot see reads it (reflection, a template, another build); then say so with `// kotachi-ignore[unread-property]: <who reads it>`
```

## Fix

Read the value where it was meant to matter, or remove the property together with the code that computes it.

## When it stays silent

Guards are tested under [`tests/fixtures/unread-property/variants/`](../../tests/fixtures/unread-property/variants/):

- Any production read: by name, by destructuring (`val (a, b) = x`, not `_`), or from Java and sibling bytecode.
- A value of the class is used as a whole anywhere in production: in a string template, `toString()`, `==`, as a `Set` element or `Map` key, in `distinct()`/`contains()` or `snapshotFlow`, or handed to code that takes `Any` or a reified type (`println`, a logger, a serializer), directly, as the result of a lambda or function that returns `Any`, or through a type parameter it stands for. The same goes for classes that hold it.
- Code outside the program builds or reads it: a framework, serializer or ORM annotation, a type handed to a call (`fromJson<Page>()`, `Page::class`), the result of a function a framework calls (`@GetMapping`), or native code.
- `private`, `override` and overridden properties, value classes, and public API of a published module.
- Plain final classes, whose unread properties are [`unwired-code`](unwired-code.md) findings, and dead classes.

Reads that only tests or dead code make do not count; the evidence says so.

## Suppression

```kotlin
// kotachi-ignore[unread-property]: read by the Velocity template
data class MailModel(val subject: String)
```

Use `// kotachi-ignore-file[unread-property]: <reason>` for a whole file, or `@Suppress("kotachi:unread-property")` with an adjacent `// <reason>` comment.
