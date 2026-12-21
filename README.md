<p align="center">
  <img src="assets/banner.jpg" alt="kotachi — Compiler-grade anti-slop linter for Kotlin." width="900" />
</p>

<p align="center">
  <a href="https://github.com/PfauLabs/kotachi/releases/latest"><img src="https://img.shields.io/github/v/release/PfauLabs/kotachi?style=flat-square&color=7f52ff" alt="Latest release"></a>
  <a href="https://plugins.gradle.org/plugin/io.pfaulabs.kotachi"><img src="https://img.shields.io/gradle-plugin-portal/v/io.pfaulabs.kotachi?style=flat-square&color=7f52ff" alt="Gradle plugin"></a>
  <a href="https://github.com/PfauLabs/kotachi/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/PfauLabs/kotachi/ci.yml?style=flat-square&label=CI" alt="CI"></a>
  <a href="#install"><img src="https://img.shields.io/badge/Kotlin%202.2%2B-JDK%2017%2B-334155?style=flat-square" alt="Analyzes Kotlin 2.2+, runs on JDK 17+"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-334155?style=flat-square" alt="MIT license"></a>
</p>

<p align="center">
  <a href="#install">Install</a> ·
  <a href="#measured-on-402k-lines-of-kotlin">Benchmarks</a> ·
  <a href="#coding-agents--ci">Coding agents</a> ·
  <a href="#how-it-works">How it works</a> ·
  <a href="#what-it-catches">What it catches</a> ·
  <a href="#configuration--suppressions">Config</a>
</p>

> **`kotlinc` compiles. `detekt` and `ktlint` are silent. Every test is green — and cross-module bugs still ship.**

`kotlinc`, `ktlint`, and `detekt` look at one file at a time. Coding agents fail across files and modules: helpers nothing wires into production, `String?` parameters no caller ever passes `null` to, `var` state written and never read, and `suspend` functions that block a dispatcher thread three calls down.

**kotachi** loads your Gradle build model, resolves every module, sibling Java module, and test source set together on the **Kotlin K2 Analysis API**, and **proves cross-module bugs and AI-generated bloat deterministically**:

- **Sees the whole build** — traces reachability, nullability, and blocking calls across JVM, Android, and Kotlin Multiplatform modules plus sibling Java bytecode.
- **Zero LLMs, byte-identical output** — deterministic K2 analysis backed by 42 built-in [`deslop-jvm-core`](https://github.com/PfauLabs/deslop-jvm-core) framework packs (Spring, Ktor, Hilt, Compose, Serialization, JPA, Parcelize).
- **Leaves your build untouched** — runs as a Gradle settings plugin (Configuration Cache &amp; Isolated Projects ready) or standalone CLI, caching per-unit facts outside the repo.
- **K2-verified `kotachiFix`** — mechanically removes dead declarations and emptied files, tightens overwide `T?` parameters (plus needless `?.`, `!!`, and `?:`), strips pure write-only `var`s, and bisects out any breaking edit.

<p align="center">
  <img src="assets/demo.gif" width="900" alt="detekt and ktlintCheck pass cleanly, then kotachi check --profile slop catches blocking-in-async, overwide-contract, and unwired-code, and kotachi fix cleans up mechanical findings verified by K2">
</p>

## Install

The Gradle settings plugin is the recommended setup. Add it to `settings.gradle.kts` (also wires into `./gradlew check`):

```kotlin
plugins {
    id("io.pfaulabs.kotachi") version "0.11.1"
}
```

Then run from your project root (runs on **JDK 17+**, analyzes **Kotlin 2.2+** JVM, Android, and KMP builds; tested on Gradle 8.14 and 9.9):

```bash
./gradlew kotachiCheck                      # lint the entire build (all 12 rules)
./gradlew kotachiCheck --rule-profile=slop  # only the highest-precision rules
./gradlew kotachiFix --preview              # preview mechanical fixes
./gradlew kotachiFix                        # apply fixes, verified by K2
```

Or install the standalone CLI to run `kotachi` outside Gradle on **macOS**, **Linux**, or **Windows**:

```bash
# macOS / Linux (Homebrew)
brew install PfauLabs/tap/kotachi

# macOS / Linux (shell)
curl -LsSf https://github.com/PfauLabs/kotachi/releases/latest/download/install.sh | sh
```

```powershell
# Windows (PowerShell)
irm https://github.com/PfauLabs/kotachi/releases/latest/download/install.ps1 | iex
```

<details>
<summary><b>Standalone CLI flags, manual ZIP &amp; environment variables</b></summary>

```bash
kotachi check . --profile slop
kotachi check . --only blocking-in-async,unwired-code
kotachi check . --ignore long-file,wide-directory
kotachi check . --format json
kotachi check . --format sarif > kotachi.sarif
kotachi check . --write-baseline kotachi-baseline.json
kotachi check . --baseline kotachi-baseline.json
kotachi fix . --dry-run
```

**Manual ZIP:** download `kotachi-<version>.zip` from [GitHub Releases](https://github.com/PfauLabs/kotachi/releases), unpack it, and put `bin/` on `PATH`.

Supports `--profile`, `--only`, `--ignore`, `--exclude`, `--format` (`text`, `json`, `sarif`), `--baseline`, `--write-baseline`, `--dry-run`, `--allow-dirty`, and `--color`. Exit codes: `0` clean, `1` findings, `2` compiler or config error. Uses `KOTACHI_JAVA_HOME` / `JAVA_HOME`, extra JVM flags via `KOTACHI_OPTS`, reads `kotachi.toml` at the build root, and pins installer versions with `KOTACHI_VERSION=<version>`.

</details>

## Measured on 402K lines of Kotlin

Evaluated across **21 pinned open-source Kotlin + Gradle repositories** (**402 KLOC** of production Kotlin, **344 hand-labeled findings** in [`scripts/corpus/`](scripts/corpus/)). Across the `slop` profile, agent-written repositories average **1.04 findings/KLOC** versus **0.47** for reference apps and **0.15** for reference libraries, with **89%–100% hand-labeled precision**. Total wall time across all 21 builds: **431s** on Apple M5 Pro (including Gradle model loading).

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/leaderboard-dark.png">
    <img src="assets/leaderboard-light.png" width="880" alt="slop findings per 1,000 lines of Kotlin across 21 real repositories (402 KLOC)">
  </picture>
</p>

<details>
<summary><b>Full 21-repository corpus &amp; hand-labeled precision tables</b></summary>

| Repository | Kind | Prod KLOC | `slop` | All | `slop`/KLOC | Wall time |
|---|---|---:|---:|---:|---:|---:|
| [`kora-projects/kora`](https://github.com/kora-projects/kora) | reference library | 27.7 | 0 | 5 | 0.00 | 36.9s |
| [`pinterest/ktlint`](https://github.com/pinterest/ktlint) | reference library | 28.2 | 2 | 9 | 0.07 | 24.8s |
| [`JetBrains/Exposed`](https://github.com/JetBrains/Exposed) | reference library | 54.9 | 12 | 32 | 0.22 | 40.7s |
| [`square/kotlinpoet`](https://github.com/square/kotlinpoet) | reference library | 4.4 | 1 | 4 | 0.23 | 17.0s |
| [`square/moshi`](https://github.com/square/moshi) | reference library | 12.1 | 3 | 5 | 0.25 | 26.5s |
| [`sksamuel/hoplite`](https://github.com/sksamuel/hoplite) | reference library | 9.8 | 3 | 7 | 0.31 | 21.5s |
| [`android/nowinandroid`](https://github.com/android/nowinandroid) | reference app | 15.1 | 6 | 8 | 0.40 | 32.3s |
| [`facebook/ktfmt`](https://github.com/facebook/ktfmt) | reference app | 12.4 | 6 | 9 | 0.48 | 11.4s |
| [`fwcd/kotlin-language-server`](https://github.com/fwcd/kotlin-language-server) | reference app | 7.6 | 4 | 6 | 0.53 | 12.5s |
| [`spring-petclinic/spring-petclinic-kotlin`](https://github.com/spring-petclinic/spring-petclinic-kotlin) | reference app | 1.1 | 1 | 1 | 0.91 | 6.8s |
| [`lspahija/kotlin-agent-guardrails`](https://github.com/lspahija/kotlin-agent-guardrails) | agent-written | 0.9 | 0 | 0 | 0.00 | 6.7s |
| [`AieatAssam/android-network-tools`](https://github.com/AieatAssam/android-network-tools) | agent-written | 64.1 | 18 | 39 | 0.28 | 41.9s |
| [`androidbroadcast/Koin-Detekt`](https://github.com/androidbroadcast/Koin-Detekt) | agent-written | 5.2 | 2 | 2 | 0.38 | 11.6s |
| [`rawo/ktson`](https://github.com/rawo/ktson) | agent-written | 4.5 | 2 | 3 | 0.44 | 9.6s |
| [`NosFabrica/vespa-eventstore`](https://github.com/NosFabrica/vespa-eventstore) | agent-written | 49.3 | 27 | 61 | 0.55 | 28.9s |
| [`getdictus/dictus-android`](https://github.com/getdictus/dictus-android) | agent-written | 46.1 | 48 | 70 | 1.04 | 47.3s |
| [`adobe/ClawDEA`](https://github.com/adobe/ClawDEA) | agent-written | 45.6 | 98 | 120 | 2.15 | 22.2s |
| [`3x3xX3N0N/castellan`](https://github.com/3x3xX3N0N/castellan) | agent-written | 3.7 | 9 | 10 | 2.43 | 6.8s |
| [`DolphinsAreWeird/athena-mcp-kt`](https://github.com/DolphinsAreWeird/athena-mcp-kt) | agent-written | 1.3 | 4 | 6 | 3.08 | 6.7s |
| [`shubhamjaggi/gentepede-mcp`](https://github.com/shubhamjaggi/gentepede-mcp) | agent-written | 2.4 | 8 | 9 | 3.33 | 9.1s |
| [`inu-appcenter/ultimate-sugang-server`](https://github.com/inu-appcenter/ultimate-sugang-server) | agent-written | 5.7 | 22 | 24 | 3.86 | 10.1s |

*One additional manifest repo (`splice`) is excluded because its Gradle wrapper runs only through `bun`. Reproduce with `python3 scripts/corpus/run.py`.*

Hand-labeled precision ([`precision.md`](scripts/corpus/results/precision.md), 95% Wilson CI):

| Rule | Profile | TP | FP | Precision | 95% CI | Repos |
|---|---|---:|---:|---:|---|---:|
| `unwired-code` | `slop` | 205 | 0 | **1.00** | `[0.98, 1.00]` | 16 |
| `overwide-contract` | `slop` | 31 | 1 | **0.97** | `[0.84, 0.99]` | 12 |
| `blocking-in-async` | `slop` | 32 | 4 | **0.89** | `[0.75, 0.96]` | 6 |
| `single-impl-abstraction` | `experimental` | 8 | 0 | **1.00** | `[0.68, 1.00]` | 3 |
| `write-only-state` | `experimental` | 6 | 0 | **1.00** | `[0.61, 1.00]` | 3 |
| `inert-config-field` | `experimental` | 3 | 0 | **1.00** | `[0.44, 1.00]` | 1 |
| `fake-implementation` | `experimental` | 2 | 0 | **1.00** | `[0.34, 1.00]` | 2 |
| `time-in-test` | `experimental` | 33 | 19 | **0.63** | `[0.50, 0.75]` | 7 |

</details>

## Coding agents &amp; CI

Every finding (`--format json`) is structured as a repair contract — `evidence`, `fix`, `legit_if`, a ready-to-paste `suppress` comment, and a declaration-keyed `fingerprint` (or `--format sarif` for GitHub Code Scanning).

Install the [**deslop-linters** agent plugin](https://github.com/PfauLabs/linters-agent-plugins) once for Claude Code, Codex, and Antigravity so coding agents run `kotachiFix` first and repair structural issues instead of muting warnings:

```bash
# Claude Code
claude plugin install deslop-linters --marketplace PfauLabs/linters-agent-plugins
# Codex
codex plugin marketplace add PfauLabs/linters-agent-plugins && codex plugin add deslop-linters@deslop-linters
# Antigravity
agy plugin install https://github.com/PfauLabs/linters-agent-plugins
```

Without the plugin, add one line to `AGENTS.md` / `CLAUDE.md`:

> After Kotlin changes, run `./gradlew kotachiCheck` and fix what it reports (or add `// kotachi-ignore[<rule>]: <reason>` only when `legit if` holds).

## How it works

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/arch-dark.png">
    <img src="assets/arch-light.png" width="880" alt="Two-phase kotachi architecture: K2 Analysis API per-unit extraction into ProgramFacts and whole-program analysis with deslop-jvm-core models">
  </picture>
</p>

- **Published libraries stay safe.** Modules publishing artifacts (`maven-publish`, plugin publishing, explicit API mode) keep their public API, while internal declarations and closed-world apps are checked in full.
- **Frameworks, Android, KMP, Java &amp; codegen understood.** Loads your build's compiler plugins (serialization, all-open/Spring, no-arg/JPA, Parcelize, Lombok), respects Android manifests, other build variants/KMP targets, Multi-Release JARs, `-Xfriend-paths`, sibling Java bytecode, service/GraphQL resources, and test source sets, and never flags generated code.
- **No partial results.** If a module fails to compile, `kotachi` prints the K2 compiler errors and exits with code `2` — never reporting from an incomplete program.

## What it catches

All **12 rules** run by default. Rules graduate to the **`slop`** profile only after proving **≥ 80% precision** across **≥ 30** hand-labeled findings on real repositories:

- **Async &amp; coroutines** — [`blocking-in-async`](docs/rules/blocking-in-async.md) (`suspend` functions and coroutine bodies transitively reaching blocking I/O without `Dispatchers.IO`).
- **Dead &amp; unwired code** — [`unwired-code`](docs/rules/unwired-code.md) *(autofix)* (dead declarations and clusters unreachable from any entry point, or test-only), [`write-only-state`](docs/rules/write-only-state.md) *(autofix)* (`var` state assigned and never read), [`inert-config-field`](docs/rules/inert-config-field.md) (config classes and `object` singletons with fields never read), [`fake-implementation`](docs/rules/fake-implementation.md) (placeholder bodies returning stub/constant success).
- **Contracts &amp; abstractions** — [`overwide-contract`](docs/rules/overwide-contract.md) *(autofix)* (`T?` parameters no caller ever passes `null` to), [`single-impl-abstraction`](docs/rules/single-impl-abstraction.md) (internal interfaces with one impl and no test double), [`injected-methods`](docs/rules/injected-methods.md) (constructors injecting multiple methods of the same collaborator as separate function parameters).
- **Architecture &amp; tests** — [`package-cycle`](docs/rules/package-cycle.md), [`long-file`](docs/rules/long-file.md), [`wide-directory`](docs/rules/wide-directory.md), [`time-in-test`](docs/rules/time-in-test.md) (wall-clock sleeps and time-dependent assertions in tests).

<details>
<summary><b>Full rule catalog (3 <code>slop</code> + 3 <code>architecture</code> + 6 <code>experimental</code> rules)</b></summary>

| Rule (`slop`) | Precision | Autofix | Catches |
|---|---:|:---:|---|
| [`unwired-code`](docs/rules/unwired-code.md) | 100% | Yes | Dead declarations and clusters unreachable from any entry point (or test-only) |
| [`overwide-contract`](docs/rules/overwide-contract.md) | 97% | Yes | Nullable parameters of internal functions that no caller passes `null` to |
| [`blocking-in-async`](docs/rules/blocking-in-async.md) | 89% | — | `suspend` functions and coroutines reaching blocking I/O without `Dispatchers.IO` |

| Group | Rules (`architecture` &amp; `experimental`) |
|---|---|
| **Architecture** | [`package-cycle`](docs/rules/package-cycle.md) · [`long-file`](docs/rules/long-file.md) · [`wide-directory`](docs/rules/wide-directory.md) |
| **Hollow layers &amp; stubs** | [`single-impl-abstraction`](docs/rules/single-impl-abstraction.md) *(100%)* · [`injected-methods`](docs/rules/injected-methods.md) · [`fake-implementation`](docs/rules/fake-implementation.md) *(100%)* |
| **Dead state &amp; settings** | [`write-only-state`](docs/rules/write-only-state.md) *(autofix, 100%)* · [`inert-config-field`](docs/rules/inert-config-field.md) *(100%)* |
| **Tests** | [`time-in-test`](docs/rules/time-in-test.md) *(63%)* |

</details>

## Configuration &amp; suppressions

Every option is optional. Configure in `settings.gradle.kts` when you want to narrow profiles or exclude modules:

```kotlin
kotachi {
    profile = "slop"                     // slop, architecture, experimental, or all (default)
    ignore = listOf("overwide-contract")
    exclude = listOf(":samples")
    excludePaths = listOf("src/main/kotlin/legacy/**")
    disableModels = listOf("spring")     // disable specific built-in deslop-jvm-core packs
    modelsFiles = listOf("models/*.toml")
    metaAnnotations = "all"              // all (default), project, or off
    rules {
        register("package-cycle") { enabled = true }
    }
}
```

<details>
<summary><b><code>kotachi.toml</code> (standalone CLI &amp; inline library models)</b></summary>

Used by the standalone CLI, or by the Gradle plugin when `kotachi { }` sets nothing (having both fails). Built-in framework knowledge comes from [`deslop-jvm-core`](https://github.com/PfauLabs/deslop-jvm-core)'s 42 declarative `.toml` packs and can be extended with files or inline `[models.<section>]` tables:

```toml
profile = "slop"
ignore = ["overwide-contract"]
exclude = [":samples"]
exclude_paths = ["src/main/kotlin/legacy/**"]
disable_models = ["spring"]
meta_annotations = "all"

[rules.package-cycle]
enabled = true

[models]
files = ["models/*.toml"]

[models.roots]
entry_annotations = ["com.acme.CustomEndpoint"]
instantiated_annotations = ["com.acme.ServiceBean"]
member_ref_attributes = ["com.acme.Workflow#onFailure"]
expr_ref_attributes = ["com.acme.Authorize#value"]

[models.async]
blocking_calls = ["com.acme.LegacyClient#execute"]
```

</details>

Suppressions always require a reason; unused ones are flagged as notes and removed by `kotachiFix`:

```kotlin
// kotachi-ignore[unwired-code]: called by the plugin host through reflection
class LegacyHook

// kotachi-ignore-file[long-file]: cohesive protocol state table
```

`@Suppress("kotachi:<rule>")` works the same with an adjacent `// <reason>` comment (`unwired-code` also honors `@Suppress("unused")`).

Adopt gradually on existing builds with `--write-baseline=kotachi-baseline.json` / `--baseline=kotachi-baseline.json` (keyed by declaration, not line number), or emit SARIF 2.1.0 with `--format=sarif --output=build/kotachi.sarif` for GitHub code scanning.

---

Part of the [Pfau Labs `#deslop` linters](https://github.com/orgs/PfauLabs/repositories?q=topic:deslop) alongside [`tsuka`](https://github.com/PfauLabs/tsuka) (TypeScript), [`korsai`](https://github.com/PfauLabs/korsai) (Rust), and [`jakiri`](https://github.com/PfauLabs/jakiri) (Java). Architecture &amp; contributor invariants live in [`AGENTS.md`](AGENTS.md). Licensed under [MIT](LICENSE).
