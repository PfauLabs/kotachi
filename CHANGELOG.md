# Changelog

All notable changes to `kotachi` are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses
[Semantic Versioning](https://semver.org/).

## [Unreleased]

## [0.14.0] - 2026-12-28

### Added

- `kotachi check --since origin/main` reports only the findings that a branch adds, also those in files that it did not
  touch. The GitHub Action has the input `since`. JSON reports have the new number `preexisting`.

## [0.13.3] - 2026-12-26

### Changed

- A name in Java sources keeps a Kotlin declaration alive only if it can mean one. Names that resolve to Java or to a
  library no longer do, so an unrelated `Box.of()` in Java does not hide an unused `Catalog.of`
  ([#12](https://github.com/PfauLabs/kotachi/issues/12)). All rules that look at Java sources benefit
  (`FACTS_FORMAT_VERSION` bumped to 35).

### Fixed

- `unwired-code` no longer reports a property that Java uses through its getter or setter, or a function it calls by the
  name in `@JvmName`.
- Findings no longer depend on whether the project's Java is compiled. With compiled classes, `unwired-code` reported
  constants that Java uses and functions that a Java subclass inherits and calls.

## [0.13.2] - 2026-12-26

### Fixed

- `install.ps1` no longer replaces variables such as `%JAVA_HOME%` in the user's `PATH` with their current values.
- A Java class no longer hides a class of the same name from modules that do not see it. kotachi stopped with exit 2 and
  "Unresolved reference" when two unrelated modules had such a class, as they do when both generate Java from one
  `.proto` ([#50](https://github.com/PfauLabs/kotachi/issues/50)). Stand-ins for platform classes, such as
  `src/test/java/android/util/Log.java`, are now read like any other source file (`FACTS_FORMAT_VERSION` bumped to 34).

## [0.13.1] - 2026-12-25

### Changed

- `repeated-logic` finds more of the code that was copied and changed. It now also compares properties and `init` blocks,
  finds a block that one function has twice, and lines up copies when one of them has a line in between, passes one more
  argument, names its arguments or does one thing more with a value. A block may give back up to three values, or end the
  function early with a constant. All the blocks that the same functions share are one finding, and so are three copies
  of one function. On the corpus it reports 347 findings instead of 223, at a precision of 0.93 instead of 0.91.
- `repeated-logic` leaves alone code that only lists constants, as a schema or a table of settings does, and pairs such as
  `prevLeaf` and `nextLeaf`.
- `semantic-clone` reports copies from 7 expressions on, down from 11: 76 on the corpus instead of 66.
- Source sets named `integration`, `functional`, `acceptance`, `e2e` and `it` hold tests, for every rule.

### Fixed

- `private` members of classes that `allopen` or the Spring plugin opens count as final: nothing can override them.
- `repeated-logic` sent code that uses the instance of an outer class to its companion.
- Two findings about different blocks of the same functions could have one fingerprint, so a baseline hid both
  (`FACTS_FORMAT_VERSION` bumped to 33).

## [0.13.0] - 2026-12-24

### Added

- `repeated-logic` (`experimental`, `warning`): code that was copied and then changed. It finds functions that are the
  same but for a few places, code that writes out what an existing function does, and blocks that several functions
  share, and says what differs, what a shared function would take and where it could go.

### Changed

- `semantic-clone` compares functions as trees with every name, receiver and type resolved. It now finds copies in one
  file, shorter ones, and copies that call copies of each other's helpers, so it reports more than before. It leaves
  functions with annotations that a framework or Java code relies on alone (`FACTS_FORMAT_VERSION` bumped to 31).
- Messages name a member of a companion by its class, `Parser.clean`, and no longer `Companion.clean`.
- The GitHub Action is called `kotachi-lint` in the Marketplace. `uses: PfauLabs/kotachi@v<version>` stays the same.

## [0.12.1] - 2026-12-24

### Added

- GitHub Action: `uses: PfauLabs/kotachi@v<version>` checks a Gradle build and annotates the pull request. It runs
  the kotachi plugin of the build if there is one, and otherwise that version of kotachi. It takes `path`,
  `profile`, `only`, `ignore`, `baseline`, `sarif` and `fail-on-findings`.

### Fixed

- Modules with Gradle's `ivy-publish` plugin count as published, so their public API is no longer reported as dead code.

## [0.12.0] - 2026-12-22

### Added

- Seven rules, found by studying agent-written repositories and their bug fixes. `constant-parameter`,
  `unproduced-variant` and `semantic-clone` are in the `slop` profile, so `--profile slop` reports more than before; the
  others are `experimental`:
  - `unread-property`: constructor properties that production code fills in and never reads.
  - `constant-parameter`: parameters a function or class branches on that have one value at every call in the
    program, followed through functions that only pass them on.
  - `unproduced-variant`: enum entries, classes and objects that production code checks for and never produces.
  - `semantic-clone`: functions in different files whose parameters and bodies are the same once locals are renamed
    and names are resolved.
  - `unused-contract-member`: interface members that are implemented but never used through the interface.
  - `test-without-subject`: tests that never reach production code, such as those checking a private copy of it.
  - `skipped-test`: JUnit Jupiter tests that never run, because their inferred result is not `Unit` or they are
    private.

### Changed

- References to `entries`, `values()` and `valueOf()` of an enum are marked as generated, and destructuring a data
  class reads the constructor properties it names (`FACTS_FORMAT_VERSION` bumped to 25).

### Fixed

- Plugins whose host creates their entry class (a Burp Suite `BurpExtension`) are no longer reported as dead code: a
  public class that extends a type from a `compileOnly` library, can be created without arguments and is created
  nowhere in the program is an entry point.
- A member function with a library annotation kotachi does not know (IntelliJ's `@McpTool`) is live when its class is.
- The public API of a project that a published module exposes, through an `api` dependency or a `compileOnly` one whose
  classes it ships in its own jar, is public API too.
- Loading the build model no longer fails on Android Gradle Plugin 8.5 (`No signature of method: ArrayList.get()`).

## [0.11.1] - 2026-12-21

### Changed

- Publish `io.pfaulabs.kotachi:kotachi-cli`, `kotachi-semantic`, and `kotachi-engine-api` to Maven Central,
  and switch the Gradle plugin (`io.pfaulabs.kotachi`) from downloading the release `.tar.gz` directly from
  GitHub Releases to resolving the analyzer through an isolated Gradle `kotachiAnalyzer` configuration
  (supporting corporate Maven/Artifactory mirrors, Gradle dependency caching, `--offline`, and incremental
  updates without re-downloading unchanged K2 Analysis API jars; `-Pkotachi.home` remains supported for
  local installs).

## [0.11.0] - 2026-12-21

### Added

- Add standalone Windows PowerShell installer (`install.ps1`) published alongside GitHub Releases and verified against a local release server in CI.

### Changed

- Scope sibling-language and inactive-variant identifier matching (`otherLangIdentifiers`) per Gradle unit
  (including transitive dependents and `-Xfriend-paths` friends) instead of globally across unrelated modules,
  and classify non-type member hits as deferred so colliding field names (`id`, `name`, `apply`) do not
  resurrect dead enclosing classes (bumping `FACTS_FORMAT_VERSION` to 19).
- `blocking-in-async`: detect blocking synthetic Java property getters (`urlConnection.inputStream`,
  `dataSource.connection`) and propagate offloading/`runBlocking` semantics through closed, non-escaping
  project wrapper functions.
- `inert-config-field`: check Kotlin `object` config singletons (excluding self-registering DSL tables) in
  addition to classes.
- `time-in-test`: track measured-duration local `val`s (`val elapsed = System.nanoTime() - start`) into
  assertions while staying silent on bare timestamps (`val now = Instant.now()`), and tokenize slow-suite
  names on CamelCase/separator boundaries so unit tests like `WorkflowReloadCommandTest` or `HttpDownloadTest`
  are no longer skipped.
- `injected-methods`: ignore `@JvmInline value class` captures and `const val` reads on Kotlin `object`s, and
  allow fluent property/extension/data chains on a single collaborator's return value.

### Fixed

- `blocking-in-async`: honor enclosing `withContext(Dispatchers.IO)` / `runBlocking` / caller-offloaded
  contexts across nested context-inheriting scopes (`withTimeout`, `coroutineScope`, `withContext(NonCancellable)`,
  implicit-receiver `launch`/`async`), resolve `CoroutineScope(Dispatchers.IO + ...).launch` receiver
  dispatchers, and check `non_blocking_calls` against the static dispatch receiver type so inherited methods
  like `ByteArrayOutputStream.write(ByteArray)` are not flagged.
- `single-impl-abstraction`: recognize test mocks with inferred reified type arguments (`repo = mockk()`).
- `unwired-code`: preserve `internal` declarations referenced by `--exclude`d `-Xfriend-paths` modules (and
  fix KMP nested `classes/kotlin/<target>/<sourceSet>` friend-path matching), recognize self-registering
  delegated DSL properties (`val ext by extending { ... }`), and keep `private` functions/properties exempt
  from Java identifier fallbacks in `overwide-contract` and `write-only-state`.
- `injected-methods`: skip public constructors in published/outside-API modules and Java/bytecode-referenced
  classes.
- `time-in-test`: recognize `for`-loop polling exits via `return`, exclude cold `flow`/`channelFlow`/`callbackFlow`
  builders and lambdas assigned to fixture properties, and stop clock-flow propagation across string templates
  and unrelated domain calls (e.g. `repo.revoke(id, System.currentTimeMillis()).shouldBeRight()`).

## [0.10.1] - 2026-12-19

### Changed

- `injected-methods`: recognize adapting single-collaborator lambdas (e.g. curried/wrapped arguments) and
  Kotlin `object` singleton receivers (including property/index chains) when two or more constructor
  parameters bind distinct members of the same collaborator (bumping `FACTS_FORMAT_VERSION` to 18).

### Fixed

- `injected-methods`: skip pure callback holder classes with no methods or `init` logic (such as Jetpack
  Compose action bundles), and ignore lambdas that combine multiple collaborators, mutate external state
  alongside a collaborator, or call through dynamically looked-up service locators.

## [0.10.0] - 2026-12-19

### Added

- Add `injected-methods` (`experimental`, `warning`) rule detecting constructors that inject two or more
  methods of the same collaborator instance as separate function-typed parameters (`link::ready`, `link::send`,
  or pure forwarding lambdas) at every production call site (bumping `FACTS_FORMAT_VERSION` to 17).

### Changed

- Upgraded `io.pfaulabs:deslop-jvm-core` to `0.1.5` and resolved it directly from Maven Central (removing the custom GitHub Pages Maven repository).

## [0.9.2] - 2026-12-18

### Changed

- Upgraded `io.pfaulabs:deslop-jvm-core` to `0.1.4` (hardened TOML/bytecode/resource scanners and JSpecify
  `@NullMarked` API nullability).

### Fixed

- `kotachi fix`: always restore modified files on disk when every candidate fix fails compilation, and replace
  the empty-file regex with a Kotlin header scanner so code after `package`/`@file:` annotations or nested
  block comments is never deleted.
- `kotachiCheck`: reject invalid `--format` values with exit code 2 (matching `kotachi check`), avoid
  invalidating the Gradle configuration cache on unrelated `kotachi.toml` edits, close replaced `URLClassLoader`
  instances in the worker daemon, add HTTP download timeouts, clamp worker heap sizing, and fall back cleanly
  when filesystems disallow `ATOMIC_MOVE`.
- `semantic`: scope annotation/supertype caches per unit to avoid cross-module classpath poisoning, prevent
  `expect` declarations from overwriting `actual` supertypes/overrides, fix `Ref.compareTo` total ordering,
  guard Android variants without a `*Debug` variant in the Gradle init script, and use UTF-8 consistently
  across child processes and model JSON I/O.
- `rules`: keep `unwired-code` reachability roots immutable across analysis passes, cache `productionLive`
  once per `Program`, fix package-less callee handling and `delay` matching in `time-in-test`, and preserve
  multi-module duplicate-FQCN config interfaces in `inert-config-field`.

## [0.9.1] - 2026-12-17

### Fixed

- `inert-config-field`: exclude database entity classes annotated with `[boilerplate] entity_annotations`
  (such as `@Entity`, `@EntityJdbc`, `@Table`) from name-based `*Settings`/`*Config` heuristics.
- `single-impl-abstraction`: skip empty marker interfaces (no members, no supertypes) and abstractions whose
  sole implementation is already unreachable in production (`unwired-code`).
- `unwired-code`:
  - DI-instantiated types (`instantiated_annotations`) and generated adapters/proxies no longer keep unused
    overrides of dead project interfaces alive; overrides stay live only when the overridden declaration is
    live or external.
  - Generated subtypes (e.g. KSP/APT proxies, repository implementations, mappers) now come alive with their
    project supertypes instead of acting as unconditional roots that mask dead annotated types.
  - Upgraded `deslop-jvm-core` to `0.1.3` with tighter Kora model classifications (`Component`/`Module` as
    `instantiated_annotations`, `AopAnnotation`/`Cacheable`/`Retry` as `proxy_type_annotations`, and removing
    non-root entity/serializer/`@Query` entries).

## [0.9.0] - 2026-12-17

### Added

- Declarative JVM/Kotlin library models powered by `io.pfaulabs:deslop-jvm-core` (42 built-in `.toml` packs),
  configurable in `kotachi.toml` (`disable_models`, `meta_annotations = "all" | "project" | "off"`,
  `[models] files = [...]` with glob support, and inline `[models.<section>]` overrides) and in the
  `kotachi { }` Gradle settings DSL (`disableModels`, `modelsFiles`, `metaAnnotations`).
- Split `entry_annotations` vs `instantiated_annotations` rooting so DI-constructed beans (`@Component`,
  `@Service`, `@Repository`, `@Singleton`, Koin `@Single`/`@Factory`) keep the type and its interface overrides
  live while checking unused public helpers.
- Declarative `proxy_type_annotations` support (with inheritance and meta-annotations) protecting proxied
  abstractions (`@Transactional`, `@Async`, `@Retryable`, `@PreAuthorize`, `@Validated`) in
  `single-impl-abstraction` and excluding them from custom-annotation hints.
- Annotation attribute reference resolution (`member_ref_attributes` for Resilience4j `fallbackMethod`, Spring
  `@Bean(initMethod/destroyMethod)`, JUnit `@MethodSource`, and SpEL `expr_ref_attributes` for `@bean.member`,
  `#root.target.*`, and `T(pkg.Type).*`).
- Actionable `= legit if:` hints in `unwired-code` and `write-only-state` naming unmodeled custom annotations
  with the exact `[models.roots]` key to configure (excluding inert, telemetry, validation, and proxy annotations).
- Shared `ExternalResourceScanner`, `GraphqlSchemaScanner`, and `BytecodeRefScanner` integration for
  `META-INF/services`, `spring.factories`, `AutoConfiguration.imports`, `plugin.yml`/`paper-plugin.yml`,
  GraphQL schemas (`*.graphqls`), and exact compiled Java/Groovy/Scala sibling bytecode references.

### Changed

- Removed hardcoded library/framework lists across `Program`, `UnwiredRoots`, `WriteOnlyState`,
  `InertConfigField`, `BlockingInAsync`, `TimeInTest`, and `SingleImplAbstraction` in favor of declarative
  `LibraryModels` and `SemanticModels` (`FACTS_FORMAT_VERSION` bumped to 15; `SemanticModels.fingerprint()`
  folded into the per-unit cache key).

## [0.8.1] - 2026-12-17

### Changed

- Republished the Gradle plugin (`io.pfaulabs.kotachi`) to the Gradle Plugin Portal after `pfaulabs.io`
  domain verification.

## [0.8.0] - 2026-12-16

### Changed

- Substantially sped up analysis, model loading, and `kotachi fix` without changing diagnostics or determinism:
  - Partitioned classpath JARs into exact `(jvmTarget, usingUnits)` equivalence classes so shared dependencies
    are indexed once per session instead of once per source set.
  - Added a content-addressed per-unit incremental facts cache under `~/.cache/kotachi/units` (outside the
    analyzed project; override with `KOTACHI_CACHE_DIR` or disable with `KOTACHI_NO_CACHE=1`) that skips
    re-analyzing unchanged source sets and bypasses the K2 session on full cache hits.
  - Scoped `kotachi fix` verification to edited source sets and their transitive dependents.
  - Kept the CLI's Gradle init script and model output under `~/.cache/kotachi` so builds with Gradle's
    configuration cache and isolated projects reuse cached configuration; removed `:kotachiCleanModel`
    serialization, emitted compact model JSON, skipped unused variant artifact resolution when no modules are
    excluded, and read JDK versions from `release` in the CLI launcher.
  - Reduced redundant semantic pass work: skipped `KtCallExpression` invoke-reference resolution on direct
    function/constructor calls, gated `CallArguments` on targets with nullable parameters or receivers, filtered
    reference resolution to referenceable PSI types, eliminated redundant file walks, consumer-gated `Ref`
    metadata (`FACTS_FORMAT_VERSION` bumped to 14), and switched Java identifier scanning to a single-pass
    character scanner.

## [0.7.1] - 2026-12-16

### Changed

- Updated repository, Homebrew tap, SARIF/docs, and Gradle Plugin Portal metadata URLs (`website` and `vcsUrl`) to `https://github.com/PfauLabs/kotachi`.

## [0.7.0] - 2026-12-16

### Changed

- Renamed the Kotlin/Java packages, Maven group, and Gradle plugin ID from `io.github.onemorelint.kotachi` to `io.pfaulabs.kotachi`.

## [0.6.0] - 2026-12-15

### Added

- The Gradle plugin takes its settings from a `kotachi { }` block in `settings.gradle(.kts)`: `profile`,
  `only`, `ignore`, `exclude`, `excludePaths` and `rules { register("<rule>") { enabled = … } }`, the keys of
  `kotachi.toml`. `kotachiCheck` options override the block as the CLI's flags override the file. The plugin
  still reads `kotachi.toml` when the block sets nothing; a build that has both fails.
- `kotachi fix` and the plugin's `kotachiFix` task make the mechanical changes findings ask for: they delete
  dead clusters (`unwired-code`) with their comments, imports and overrides; make overwide parameters
  non-null (`overwide-contract`) and remove the `?.`, `!!`, `?:` and `if (x == null)` guards the new type
  makes needless; delete write-only properties whose assignments have no effects (`write-only-state`); and
  remove unused suppressions. The result is compiled with kotachi's frontend, and changes that break it are
  bisected out and listed. `fix` refuses a work tree with uncommitted changes unless `--allow-dirty`, and
  `--dry-run` (`--preview` for the task) puts every file back. `check` says how many findings `fix` can take,
  and each finding in `--format json` has `fixable`.

### Changed

- The Gradle plugin no longer runs the `kotachi` command: `kotachiCheck` calls the analyzer of the same
  release in a Gradle worker process, which stays up between builds, so a later check skips the JVM start
  and the analyzer's warm-up. The worker's heap is a quarter of the memory, as the CLI's JVM takes by
  default, and `KOTACHI_OPTS` adds JVM options as it does for the CLI. The CLI's undocumented `--model`
  option, which only the plugin used, is gone.

## [0.5.0] - 2026-12-14

### Added

- Kotlin Multiplatform modules with an Android or JVM target: kotachi analyzes the common sources with
  those of the Android target (`androidTarget()` or `com.android.kotlin.multiplatform.library`), or else
  of the JVM target, pairs `expect` with `actual` across intermediate source sets, and scans the other
  targets' sources for names, so code only iOS or JS uses is not reported. An `expect` that nothing
  uses is reported with its `actual`. Before, any multiplatform module had to be left out with `--exclude`.

### Fixed

- `blocking-in-async` finds blocking calls in a local function (`suspend fun read() = file.readText()`
  inside another function) and in an array initializer (`LongArray(n) { … }`), which run in place.
- `unwired-code` no longer keeps a declaration alive for `@Composable`, `@Stable` or another annotation of
  Compose's runtime, for `@SuppressLint`, or for an opt-in or DSL marker (`@ExperimentalMaterial3Api`):
  none of them makes anything call the declaration. A dead composable is reported now; `@Preview` still
  keeps one alive.
- `unwired-code` with `--exclude`: only the public API of the modules an excluded module depends on
  counts as used. Before, excluding any module, even a vendored library that uses nothing of the
  project, kept the public API of every module alive.
- `unwired-code` reports dead classes in Dagger, Hilt and Guice modules: `@Inject`, `@Singleton`,
  `@HiltViewModel` and `@AndroidEntryPoint` no longer keep a class alive there, nor do the factories
  Dagger generates for every injectable class. A class is alive when an injection site names it.
- `unwired-code` again keeps constructor properties alive in modules with Jackson, Gson, Moshi or
  Firebase on the classpath: 0.4.0 never recognized those libraries.
- `unwired-code` counts the imports of source code held in a string, which an annotation processor's
  test compiles, as uses: the annotations such a test applies are not reported.

## [0.4.0] - 2026-12-13

### Changed

- The Gradle plugin works with isolated projects, and says so on the Plugin Portal: each project's model
  task reads only that project, and kotachi joins the projects' models itself. The plugin now needs
  Gradle 8.8 or newer; the command-line tool still runs any Gradle build.
- `overwide-contract` also checks a nullable extension receiver and the constructor parameters of a
  final class with one constructor, and treats a parameter passed on unchanged from another overwide one
  as non-null, so the function that holds the dead null handling is reported with its wrappers
  ([#6](https://github.com/OneMoreLint/kotachi/issues/6), [#7](https://github.com/OneMoreLint/kotachi/issues/7), [#8](https://github.com/OneMoreLint/kotachi/issues/8)).
- `blocking-in-async` follows a call to an interface or abstract member into its implementation when
  production has exactly one, and knows Bukkit's `YamlConfiguration` file reads and writes ([#3](https://github.com/OneMoreLint/kotachi/issues/3), [#4](https://github.com/OneMoreLint/kotachi/issues/4)).
- `inert-config-field` checks Kora configuration interfaces (`@ConfigSource`, `@ConfigMapper`) ([#9](https://github.com/OneMoreLint/kotachi/issues/9)).
- `unwired-code` reports an unread constructor property of a plain class like a body property, where no
  data-class machinery, framework or reflective serializer can read it ([#16](https://github.com/OneMoreLint/kotachi/issues/16)).

### Fixed

- `blocking-in-async` reads the dispatcher a call moves to from its value, followed through `val`s, not
  from its name: `Dispatchers.Default` no longer counts as an offload under any name, and a dedicated
  pool (`executor.asCoroutineDispatcher()`) does under any name ([#5](https://github.com/OneMoreLint/kotachi/issues/5), [#17](https://github.com/OneMoreLint/kotachi/issues/17)).
- `unwired-code` no longer keeps a class alive for a framework annotation on one of its members when
  nothing creates or registers the class, for a codec annotation (`@Serializable`, `@Json`) or a generated
  codec when nothing else names it, for an annotation the project declares that nothing reads, or for
  names in Java comments and protocol buffer stubs ([#11](https://github.com/OneMoreLint/kotachi/issues/11), [#12](https://github.com/OneMoreLint/kotachi/issues/12), [#13](https://github.com/OneMoreLint/kotachi/issues/13), [#14](https://github.com/OneMoreLint/kotachi/issues/14)).
- `write-only-state` reports an increment that ends a lambda whose result is thrown away
  (`synchronized(lock) { hits++ }`), and in a class with a dependency injector's annotation
  (`@Component`) or an annotation the project declares that nothing reads ([#10](https://github.com/OneMoreLint/kotachi/issues/10), [#14](https://github.com/OneMoreLint/kotachi/issues/14), [#15](https://github.com/OneMoreLint/kotachi/issues/15)).
- `long-file` no longer counts KDoc lines as code ([#18](https://github.com/OneMoreLint/kotachi/issues/18)).

- `time-in-test` also reports a clock reading nested in another call inside the assertion
  (`assertThat(Duration.ofNanos(System.nanoTime() - start))`, `assertTrue(expires.isAfter(Instant.now()))`)
  and one passed to a fluent AssertJ assertion (`assertThat(expires).isAfter(Instant.now().plus(ttl))`)
  ([#1](https://github.com/OneMoreLint/kotachi/issues/1), [#2](https://github.com/OneMoreLint/kotachi/issues/2)).

## [0.3.1] - 2026-12-13

### Changed

- The Gradle plugin works with the configuration cache, and says so on the Plugin Portal: the model
  tasks capture what they read from the build while it is configured and no longer touch projects
  when they run. The first build with the plugin no longer invalidates the cache entry it stores.
- The README leads with the Gradle plugin; the command-line tool's install moved under a fold.

### Fixed

- The model init script no longer calls `DomainObjectCollection.findAll(Closure)`, which Gradle 10
  removes.

## [0.3.0] - 2026-12-13

### Added

- Gradle plugin `io.github.onemorelint.kotachi`: apply it in `settings.gradle(.kts)` and run
  `./gradlew kotachiCheck`, which every `check` task also runs. It runs the kotachi release of its own
  version, downloaded once and checked by SHA-256, on the same build model as the CLI.
- `kotachi check --model <dir>` reads a build model the plugin already wrote instead of running Gradle.

## [0.2.0] - 2026-12-13

### Added

- `suppress` in each JSON finding: the ready comment `// kotachi-ignore[<rule>]: <reason>`. The SARIF help
  of every rule names it too.

### Changed

- Every rule runs by default, as in tsuka and korsai; `--profile slop` keeps the old default.

## [0.1.0] - 2026-12-13

### Added

- `kotachi check`: a deterministic whole-program linter for Kotlin/JVM Gradle builds, on the K2 Kotlin
  Analysis API. It reads the build's own model (source sets, classpaths, compiler arguments, compiler
  plugins) and analyzes every module and test source set together.
- `slop` profile (the default): `unwired-code`, `overwide-contract`, `blocking-in-async`.
- `architecture` profile (opt-in): `package-cycle`, `long-file`, `wide-directory`.
- `experimental` profile (opt-in), for rules that have not reached the default profile's bar yet
  (precision of 0.80 or more over at least 30 labeled findings on the corpus):
  `time-in-test`, `single-impl-abstraction` (interfaces and abstract classes with one implementation and
  no test double), `inert-config-field` (configuration fields and Clikt options production never reads),
  `fake-implementation` (constant bodies under a placeholder comment that production reaches) and
  `write-only-state` (properties assigned and never read).
- Text, JSON and SARIF 2.1.0 output; `--profile`, `--only`, `--ignore`, `--exclude`, `--color`,
  `--baseline`, `--write-baseline`; `kotachi.toml` configuration, where `--profile` or `--only` on the
  command line replaces the file's rule selection.
- Inline (`// kotachi-ignore[rule]: reason`) and file-wide suppressions; `@Suppress("unused")` is
  honored at every level, and a blanket suppression without a reason is reported with what it hides.
- `@Suppress("kotachi:<rule>")` on a declaration, an expression or a file, with a comment saying why. Without
  the comment it is ignored with a note, and one that silences nothing is reported as unused.
- Distribution: a platform-independent archive for JDK 17+, `install.sh`, and a Homebrew formula.
- Android modules (AGP 8 and AGP 9 built-in Kotlin): one debug variant per module with its unit and
  instrumented tests; manifest-declared classes are entry points, and names used only by other flavors
  are kept. Java-only modules of the build are read (with their annotation processors' output) so
  Kotlin code that uses them resolves, and the build's Java toolchain is the JDK analyzed against.

[unreleased]: https://github.com/OneMoreLint/kotachi/compare/v0.14.0...HEAD
[0.14.0]: https://github.com/OneMoreLint/kotachi/compare/v0.13.3...v0.14.0
[0.13.3]: https://github.com/OneMoreLint/kotachi/compare/v0.13.2...v0.13.3
[0.13.2]: https://github.com/OneMoreLint/kotachi/compare/v0.13.1...v0.13.2
[0.13.1]: https://github.com/OneMoreLint/kotachi/compare/v0.13.0...v0.13.1
[0.13.0]: https://github.com/OneMoreLint/kotachi/compare/v0.12.1...v0.13.0
[0.12.1]: https://github.com/OneMoreLint/kotachi/compare/v0.12.0...v0.12.1
[0.12.0]: https://github.com/OneMoreLint/kotachi/compare/v0.11.1...v0.12.0
[0.11.1]: https://github.com/OneMoreLint/kotachi/compare/v0.11.0...v0.11.1
[0.11.0]: https://github.com/OneMoreLint/kotachi/compare/v0.10.1...v0.11.0
[0.10.1]: https://github.com/OneMoreLint/kotachi/compare/v0.10.0...v0.10.1
[0.10.0]: https://github.com/OneMoreLint/kotachi/compare/v0.9.2...v0.10.0
[0.9.2]: https://github.com/OneMoreLint/kotachi/compare/v0.9.1...v0.9.2
[0.9.1]: https://github.com/OneMoreLint/kotachi/compare/v0.9.0...v0.9.1
[0.9.0]: https://github.com/OneMoreLint/kotachi/compare/v0.8.1...v0.9.0
[0.8.1]: https://github.com/OneMoreLint/kotachi/compare/v0.8.0...v0.8.1
[0.8.0]: https://github.com/OneMoreLint/kotachi/compare/v0.7.1...v0.8.0
[0.7.1]: https://github.com/OneMoreLint/kotachi/compare/v0.7.0...v0.7.1
[0.7.0]: https://github.com/OneMoreLint/kotachi/compare/v0.6.0...v0.7.0
[0.6.0]: https://github.com/OneMoreLint/kotachi/compare/v0.5.0...v0.6.0
[0.5.0]: https://github.com/OneMoreLint/kotachi/compare/v0.4.0...v0.5.0
[0.4.0]: https://github.com/OneMoreLint/kotachi/compare/v0.3.1...v0.4.0
[0.3.1]: https://github.com/OneMoreLint/kotachi/compare/v0.3.0...v0.3.1
[0.3.0]: https://github.com/OneMoreLint/kotachi/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/OneMoreLint/kotachi/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/OneMoreLint/kotachi/releases/tag/v0.1.0
