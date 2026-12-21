# constant-parameter

**Profile:** slop · **Severity:** warning · **Category:** Overwide interfaces · **Precision:** 0.98 (51/52, 95% CI [0.90, 1.00])

A parameter that has the same constant value at every call in the program, tests included, while the function or class branches on it. One side of the branch never runs: a flag nobody turns on, a callback nobody passes. It is the counterpart of [`overwide-contract`](overwide-contract.md), which finds the parameter that is never `null`.

```text
warning[constant-parameter]: `bold` of `render` is `false` at every call
 --> src/main/kotlin/demo/Render.kt:4:26
  |
4 | fun render(text: String, bold: Boolean): String = if (bold) "<b>$text</b>" else text
  |                          ^^^^^^^^^^^^^
   = evidence: 2 production calls, all pass `false`: src/main/kotlin/demo/Main.kt:4:13, src/main/kotlin/demo/Main.kt:5:13
   = evidence: `render` branches on it at src/main/kotlin/demo/Render.kt:4:55, so the other side never runs
   = fix: remove `bold` and the branch for any other value, or pass the value that branch was written for
   = legit if: callers kotachi cannot see (Java, reflection, another build) pass another value; then say so with `// kotachi-ignore[constant-parameter]: <who passes it>`
```

## Fix

Remove the parameter and the branch that never runs, or pass the value the branch was written for.

## When it stays silent

Guards are tested under [`tests/fixtures/constant-parameter/variants/`](../../tests/fixtures/constant-parameter/variants/):

- Calls pass different values, or one passes anything but a constant. Constants are `true`, `false`, `null`, `""`, an empty collection and enum entries; numbers and other texts are tuning values.
- A test passes another value: the parameter is a test seam.
- The body does not branch on it alone: `if (p)`, `!p`, `p == null` or another constant, `when (p)`, `p?.`, `p ?: x`, `p.isEmpty()`.
- Overridable, overriding and interface functions, functions used as a value (`::render`), operators, `expect`/`actual`, framework-annotated functions, functions Java calls, and public API of a published module.
- For constructors: open, abstract and data classes, classes with a secondary constructor, and `var` parameters.

A parameter that only passes on another constant parameter is constant too.

## Suppression

```kotlin
// kotachi-ignore[constant-parameter]: the plugin host passes true reflectively
fun render(text: String, bold: Boolean): String
```

Use `// kotachi-ignore-file[constant-parameter]: <reason>` for a whole file, or `@Suppress("kotachi:constant-parameter")` with an adjacent `// <reason>` comment.
