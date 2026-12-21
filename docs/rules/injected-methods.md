# injected-methods

**Profile:** experimental · **Severity:** warning · **Category:** Hollow layers

Constructor injecting multiple methods of the same collaborator as separate function-typed parameters (`() -> T`, `(A) -> B`, `suspend (...) -> ...`, or Java functional interfaces like `Supplier`/`Function`/`Consumer`/`Runnable`) instead of taking the collaborator directly.

```text
warning[injected-methods]: constructor `Shipper` injects 2 methods of `demo.CoreLink` as separate function parameters (`ready`, `send`)
 --> src/main/kotlin/demo/Main.kt:12:7
  |
12 | class Shipper(
   |       ^^^^^^^
   = evidence: parameters `ready`, `send` receive methods of the same `demo.CoreLink` instance at all 1 production call site
   = evidence: bound methods: `ready`, `send`
   = fix: inject `CoreLink` directly into `Shipper` instead of passing `ready`, `send` as separate function parameters
   = legit if: these function parameters represent independent behaviors that vary across callers — suppress with `// kotachi-ignore[injected-methods]: <reason>`
```

Recognizes bound callable references (`link::ready`, `this::flush`, `this.db::write`, unqualified `::flush`, `Registry::worlds`) and single-collaborator lambdas — both pure forwarding (`{ link.ready() }`, `{ link.send(it) }`, `{ a, b -> link.call(a, b) }`) and adapting lambdas over a single instance or Kotlin `object` (`{ task -> scheduler.runSync("demo", Runnable { task() }) }`, `{ Registry.worlds[it] }`, `{ Registry.materials.values }`), including implicit `it`, named arguments, default arguments, and trailing lambdas. Test call sites do not suppress a finding when every production call site binds the same collaborator.

## Fix

Accept the collaborator directly in the constructor and call its methods instead of threading individual bound method references or forwarding lambdas through every call site. When the collaborator lives in another Gradle module that the class's module does not depend on, extract a narrow interface in the class's module and implement it on the collaborator.

## When it stays silent

Guards are tested under [`tests/fixtures/injected-methods/variants/`](../../tests/fixtures/injected-methods/variants/):

- Single function-typed constructor parameter (single callbacks, lazy factories, retry actions), or multiple lambdas that all call the **same** single method with different constant keys/presets (e.g. `{ resolver.resolve(KEY_A) }, { resolver.resolve(KEY_B) }`).
- Parameters receiving methods of **different** instances of the same type (e.g. `Diff(left::size, right::size)`).
- Parameters whose production call sites pass distinct behaviors, lambdas combining multiple collaborators (e.g. `{ renderer.append(formatter.format(it)) }`), lambdas mutating external state alongside a collaborator, or calls through dynamically looked-up service locators.
- Unbound references (`CoreLink::ready`), static/companion/top-level references (`System::currentTimeMillis`, `Instant::now`, `System::nanoTime`), safe calls on nullable receivers (`{ nullable?.ok() }`), and constructor references (`::Shipper`).
- `data class`, `value class`, `enum class`, `abstract` or `sealed` classes, pure callback holder classes with no methods or `init` calls (e.g. Compose action bundles), classes with secondary constructors, and classes instantiated only from tests or DI/reflection (0 production call sites).
- Public classes that are part of a published library API (or a module depended on by an excluded module), or non-private classes referenced from sibling JVM bytecode or Java sources.
- Receivers whose own type is functional (`kotlin.Function*`, `java.util.function.*`).

## Suppression

```kotlin
// kotachi-ignore[injected-methods]: callbacks decouple independent lifecycle hooks
class Shipper(
    private val ready: () -> Boolean,
    private val send: (Batch) -> CompletableFuture<Boolean>,
)
```

Use `// kotachi-ignore-file[injected-methods]: <reason>` for a whole file, or `@Suppress("kotachi:injected-methods")` with an adjacent `// <reason>` comment.
