# semantic-clone

**Profile:** slop · **Severity:** warning · **Category:** Duplication · **Precision:** 0.99 (100/101, 95% CI [0.95, 1.00])

Functions with the same parameters and body once locals are renamed and every other name is replaced by the declaration it resolves to. A copy-paste detector compares text; this compares what the names mean, so renamed locals and comments do not hide a copy, and equal text that calls different functions is not one.

```text
warning[semantic-clone]: `Table.pad` does exactly what `align` does
 --> src/main/kotlin/demo/Table.kt:5:9
  |
5 |     fun pad(row: String, by: String): String {
  |         ^^^
   = evidence: the same parameters and body at src/main/kotlin/demo/Align.kt:3:5
   = evidence: apart from the names of locals, every name in both resolves to the same declaration
   = fix: call `align` instead and delete `Table.pad`
   = legit if: the two are meant to change independently; then say so with `// kotachi-ignore[semantic-clone]: <why they will differ>`
```

## Fix

Keep one copy where both callers can see it, and call it from the other place. The finding says which copy to keep, or where to write it once when neither can see the other. An `open` or `operator` function has to stay, so its body becomes the call.

## When it stays silent

Guards are tested under [`tests/fixtures/semantic-clone/variants/`](../../tests/fixtures/semantic-clone/variants/):

- Functions with fewer than 11 expressions, longer ones that call and decide next to nothing, or a difference in any literal, type, operator or resolved name. [`repeated-logic`](repeated-logic.md) reports those that differ in a few places.
- `override` functions, functions with an annotation a framework reads, `main`, `@Deprecated`, `expect`/`actual`/`external` declarations, tests and generated code.
- Copies in modules where neither depends on the other, unless both depend on one that knows the same libraries and classes.
- Functions of one qualified name in two modules or source sets (Multi-Release JAR sources, platform source sets).
- Copies in the public API of a published module, whose users call them.
- Dead copies, which are [`unwired-code`](unwired-code.md) findings.

## Suppression

```kotlin
// kotachi-ignore[semantic-clone]: the export format will diverge from the screen
fun pad(row: String, by: String): String
```

Use `// kotachi-ignore-file[semantic-clone]: <reason>` for a whole file, or `@Suppress("kotachi:semantic-clone")` with an adjacent `// <reason>` comment.
