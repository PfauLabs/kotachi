# repeated-logic

**Profile:** experimental · **Severity:** warning · **Category:** Duplication · **Precision:** 0.92 (746/815, 95% CI [0.89, 0.93])

Code that was copied and then changed: functions that are the same but for a few places, code that writes out what an existing function does, and blocks that several functions share. A bug fixed in one copy stays in the others, and a reader has to compare them line by line to learn what differs. Exact copies of whole functions are [`semantic-clone`](semantic-clone.md) findings.

- **Functions that differ in a few places.** Properties and the `init` blocks of classes count too. kotachi lines up the two bodies and looks at what is left over: a literal, a property, a type, the function that is called. It reports them only when one function with a few parameters could replace them, and names each difference. Three or more look-alikes are one finding, and so are all the functions that two classes share.
- **Code that repeats an existing function.** The body of a function is written out inside another one that could call it. The fix gives the call.
- **Blocks that functions share**, or that one function has twice. The same statements in functions that otherwise do different things, when a function could hold them: it takes few inputs and gives back at most three values. One copy may have a line or two in between. If the block ends the function early with a constant, as `if (!confirm()) return` does, the new function tells whether to go on, or gives null to stop. All the blocks that the same functions share are one finding.

```text
warning[repeated-logic]: `minutes`, `hours`, `days` are the same code but for 2 places
 --> src/main/kotlin/demo/Durations.kt:4:5
  |
4 | fun minutes(text: String): Int? {
  |     ^^^^^^^
   = evidence: they share 24 of 26 expressions
   = evidence: `hours` at src/main/kotlin/demo/Durations.kt:11:5 has `'h'` for `'m'`, `3600` for `60`
   = evidence: `days` at src/main/kotlin/demo/Durations.kt:18:5 has `'d'` for `'m'`, `86400` for `60`
   = fix: write the code once, in `Durations.kt`, taking `'m'` (`Char`), `60` (`Int`), and call it from each
   = legit if: they are alike by chance and will change for different reasons; then say so with `// kotachi-ignore[repeated-logic]: <why they will differ>`
```

## Fix

- For functions that differ in a few places, write one function that takes what differs, and call it from the others or put it in their place.
- Members of two classes that use members of the same names belong in a class that both extend, or in one class that both use.
- Members of two objects or companions by one name are two things. The shared function takes them, as the fix says: "taking `next` of each".
- For code that repeats a function, call the function. If it is private in another file, make it visible there first. If the call would make two packages depend on each other, move the function to a package that both can use.
- For a shared block, extract it into a function in the place that the fix names, the closest one that all the functions can use.

## When it stays silent

Guards are tested under [`tests/fixtures/repeated-logic/variants/`](../../tests/fixtures/repeated-logic/variants/) and in [`tests/clones/`](../../tests/clones/):

- Sharing costs more than it saves. Each difference has a price, a value the least and a step that only one copy has the most, and the shared code has to be worth it. A function never needs more than seven parameters.
- A block changes a variable and gives the code around it another value too, returns something other than a constant from the middle, leaves a loop, or checks what the code after it relies on (`requireNotNull(x)`, then `x.length`).
- An argument would run earlier than it does now, once instead of twice, or outside of the `try` or the null check that it needs.
- The repeated function can be overridden, calls itself, gives a result the code cannot use, needs an instance that is not at hand, or is in a module the caller does not see.
- Functions of modules where neither depends on the other, unless both depend on one that knows the same libraries and classes.
- `ParserV1.parse` beside `ParserV2.parse`: each version of a format has to stay as it is.
- `@Deprecated`, `expect`, `actual` and `external` functions, `equals`, `hashCode` and `toString`, tests, generated and dead code.
- Code that only lists constants, as a schema or a table of settings does: `field("id", "string", 36)`.
- A few lines that each put a value under a name, as `put("key", entry.key)`, and constructor calls that differ only in their texts.
- Mirror images, where one copy has left and right swapped, pairs such as `prevLeaf` and `nextLeaf`, and functions that mostly set the state of their own class.
- Short conditions with different numbers or texts, and functions that only hand different arguments to one project function.

Statements in another order are other code to the rule, and so are two ways to write one thing.

## Suppression

```kotlin
// kotachi-ignore[repeated-logic]: the two tariffs change independently
fun priceOfDay(kwh: Double): Double
```

Put it above the place that the finding points to. Use `// kotachi-ignore-file[repeated-logic]: <reason>` for a whole file, or `@Suppress("kotachi:repeated-logic")` with an adjacent `// <reason>` comment.
