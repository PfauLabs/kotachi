# time-in-test

**Profile:** experimental · **Severity:** warning · **Category:** Tests · **Precision:** 0.63 (33/52, 95% CI [0.50, 0.75]; below 0.80 bar)

Unit tests that sleep on the wall clock (`Thread.sleep`, `TimeUnit.sleep`, or `delay` outside `runTest`) before asserting, or assert against wall-clock readings (`System.nanoTime`, `currentTimeMillis`, `Instant.now()`, `Clock.System.now()`, `measureTime*`, `markNow`).

```text
warning[time-in-test]: test code `CacheTest.blockingDelay` sleeps for real (`delay`) and then asserts
  --> src/test/kotlin/demo/CacheTest.kt:71:9
   |
71 |         delay(10)
   |         ^^^^^
   = evidence: `kotlinx.coroutines.delay` at src/test/kotlin/demo/CacheTest.kt:71:9 waits on the wall clock, outside `runTest`'s virtual time
   = evidence: assertions in `CacheTest.blockingDelay`: src/test/kotlin/demo/CacheTest.kt:72:9
   = fix: run the test in `runTest { }`, where `delay` skips ahead in virtual time
   = legit if: the test measures real timing on purpose; then move it to an integration-test source set or add `// kotachi-ignore[time-in-test]: <why>`
```

Recognizes assertions from `kotlin.test`, JUnit, AssertJ, Hamcrest, Truth, Kotest, Strikt, and MockK (`assert*`, `should*`, `expect*`, `verify`, `fail`), including nested calls, fluent assertion chains, and local immutable `val`s holding measured durations (`val elapsed = System.nanoTime() - started; assertTrue(elapsed < 1_000)`). Kept in `experimental` because tests waiting for external clocks (e.g. DB `CURRENT_TIMESTAMP` or filesystem mtimes) are indistinguishable statically.

## Fix

Use `runTest` with `delay`, `TestTimeSource`, or an injected `Clock`; synchronize on a condition (`CountDownLatch`, `CompletableDeferred`, `join()`) instead of sleeping.

## When it stays silent

Guards are tested under [`tests/fixtures/time-in-test/variants/`](../../tests/fixtures/time-in-test/variants/):

- `delay` inside `runTest` virtual time (unless dispatched to `Dispatchers.IO`/`Default`); suspend helpers inherit their caller's clock.
- Clock reads passed an explicit clock (`Instant.now(clock)`), interpolated into strings, passed into project domain calls (even when an assertion is chained on the result), saved in bare non-duration `val`s (`val now = Instant.now()`), or read outside assertions (e.g. logging).
- Sleeps pacing a polling loop (`while`/`do-while`, `for` with `break` or `return`, `repeat` with `return`, including inside lambdas).
- Sleeps inside concurrent workers (`launch`, `async`, `thread`, `Thread`, executors), cold flow builders (`flow`, `channelFlow`, `callbackFlow`), lambdas assigned to fixture/stub properties, or callbacks/fakes handed to the code under test (local functions inside tests are still checked).
- Tests without assertions, or slow-suite source sets/Gradle project paths (`integration`, `functional`, `e2e`, `acceptance`, `system`, `perf`, `benchmark`, `benchmarks`, `load`, `stress`, `soak`, `smoke`, `jmh`) and slow-suite test file basenames (those tokens excluding `load`/`system`, `*IT`, or `LoadTest`/`LoadTests`/`SystemTest`/`SystemTests`; package subdirectories and substrings like `Reload`/`Download` are not exempted).

## Suppression

```kotlin
// kotachi-ignore[time-in-test]: waits for filesystem mtime granularity
Thread.sleep(50)
```

Use `// kotachi-ignore-file[time-in-test]: <reason>` or `@Suppress("kotachi:time-in-test")` with a `// <reason>` comment.
