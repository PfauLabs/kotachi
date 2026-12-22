# unused-contract-member

**Profile:** experimental · **Severity:** warning · **Category:** Overwide interfaces · **Precision:** 1.00 (31/31, 95% CI [0.89, 1.00])

A member that every implementation of a project interface has to provide and that no code, tests included, uses through the interface. Overrides in live classes and test doubles keep it alive for [`unwired-code`](unwired-code.md). When no member at all is used through the interface, the interface is reported once.

```text
warning[unused-contract-member]: nothing uses `Store.flush` through `Store`
 --> src/main/kotlin/demo/Store.kt:7:9
  |
7 |     fun flush()
  |         ^^^^^
   = evidence: implemented by DiskStore, FakeStore; no code, tests included, uses it through `Store`
   = evidence: nothing uses the implementations directly either
   = fix: delete `Store.flush` and its implementations
   = legit if: code kotachi cannot see uses it (reflection, a proxy, another build); then say so with `// kotachi-ignore[unused-contract-member]: <who uses it>`
```

## Fix

Remove the member from the interface, and from the implementations that nothing calls directly.

## When it stays silent

Guards are tested under [`tests/fixtures/unused-contract-member/variants/`](../../tests/fixtures/unused-contract-member/variants/):

- Any call, read or `::` reference through the interface, a default member of the interface included.
- Java or sibling bytecode uses it.
- `fun interface`s, sealed interfaces, operators, overrides, framework-annotated or proxied interfaces, `expect`/`actual`, and public API of a published module.
- Interfaces that no live production class implements.

## Suppression

```kotlin
interface Store {
    // kotachi-ignore[unused-contract-member]: called by the admin console through JMX
    fun flush()
}
```

Use `// kotachi-ignore-file[unused-contract-member]: <reason>` for a whole file, or `@Suppress("kotachi:unused-contract-member")` with an adjacent `// <reason>` comment.
