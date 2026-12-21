# unproduced-variant

**Profile:** slop · **Severity:** warning · **Category:** Dead code · **Precision:** 0.98 (43/44, 95% CI [0.88, 1.00])

An enum entry, class or object that production code checks for (`X ->`, `is X`, `== X`) and never produces. The branch reads like supported behavior and cannot run; sometimes the code that should have produced the value was lost. [`unwired-code`](unwired-code.md) counts the check as a use.

```text
warning[unproduced-variant]: production code checks for `Status.SKIPPED` but never produces it
 --> src/main/kotlin/demo/Status.kt:4:35
  |
4 | enum class Status { DONE, FAILED, SKIPPED }
  |                                   ^^^^^^^
   = evidence: 1 check that cannot succeed: src/main/kotlin/demo/Status.kt:11:12
   = evidence: nothing produces `Status.SKIPPED`, tests included
   = fix: produce `Status.SKIPPED` where it was meant to come from, or remove it with the branches that handle it
   = legit if: code kotachi cannot see produces it (reflection, a deserializer, another build); then say so with `// kotachi-ignore[unproduced-variant]: <who produces it>`
```

## Fix

Produce the value where it was meant to come from, or remove it with the branches that handle it.

## When it stays silent

Guards are tested under [`tests/fixtures/unproduced-variant/variants/`](../../tests/fixtures/unproduced-variant/variants/):

- Production code that is itself reachable mentions the entry or object other than in a check, or calls the constructor.
- The enum is enumerated or parsed in production: `entries`, `values()`, `valueOf()`, `enumValueOf<X>()`.
- Code outside the program can produce it: a deserializer, a framework or ORM annotation, a type handed to a call, Java, resources, or native code. That includes types held in properties of such classes.
- Nothing checks for it, `expect`/`actual` types, and public API of a published module.

Producers in tests or in dead code do not count; the evidence says so.

## Suppression

```kotlin
enum class Status {
    // kotachi-ignore[unproduced-variant]: the server sends it from version 4 on
    SKIPPED,
}
```

Use `// kotachi-ignore-file[unproduced-variant]: <reason>` for a whole file, or `@Suppress("kotachi:unproduced-variant")` with an adjacent `// <reason>` comment.
