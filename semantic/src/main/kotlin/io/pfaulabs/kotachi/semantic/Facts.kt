package io.pfaulabs.kotachi.semantic

import kotlinx.serialization.Serializable

/**
 * Bumped on every change to the shape or meaning of [ProgramFacts]. Facts with another
 * version are never read: they come from another kotachi and are treated as absent.
 */
const val FACTS_FORMAT_VERSION = 34

/** Prefix on [Ref.to], [Decl.overrides], [Decl.supertypes], and [Frame.callee] for targets outside the project. */
const val EXT_PREFIX = "ext|"

/** [Frame.dispatcher] of a dispatcher kotachi cannot follow: a parameter, a `var`, a project function's result. */
const val INJECTED_DISPATCHER = "<injected>"

/** Compiler diagnostic factory names for null handling that the static type already rules out. */
object NullWarnings {
    const val UNNECESSARY_SAFE_CALL = "UNNECESSARY_SAFE_CALL"
    const val UNNECESSARY_NOT_NULL_ASSERTION = "UNNECESSARY_NOT_NULL_ASSERTION"
    const val USELESS_ELVIS = "USELESS_ELVIS"
    const val USELESS_ELVIS_RIGHT_IS_NULL = "USELESS_ELVIS_RIGHT_IS_NULL"
    const val SENSELESS_COMPARISON = "SENSELESS_COMPARISON"
    const val SENSELESS_NULL_IN_WHEN = "SENSELESS_NULL_IN_WHEN"

    val ALL: Set<String> = setOf(
        UNNECESSARY_SAFE_CALL,
        UNNECESSARY_NOT_NULL_ASSERTION,
        USELESS_ELVIS,
        USELESS_ELVIS_RIGHT_IS_NULL,
        SENSELESS_COMPARISON,
        SENSELESS_NULL_IN_WHEN,
    )
}

/**
 * Everything the rules know about a program, extracted in one run from one build model.
 *
 * Pointer-free and totally ordered: every list is sorted by a total key before it leaves
 * the extractor, so two runs over the same sources serialize to identical bytes.
 *
 * Declaration keys have the form `<unit>|<kind>|<qualified name>[(<parameter types>)]`,
 * for example `:core/main|fun|demo.core.over(kotlin.Int)`. The unit prefix keeps equal
 * names in different modules and source sets apart; the parameter list keeps overloads
 * apart. Targets outside the project are `ext|<qualified name>`.
 */
@Serializable
data class ProgramFacts(
    val formatVersion: Int,
    val units: List<UnitFacts>,
    val files: List<FileFacts>,
    val decls: List<Decl>,
    /** References to project declarations, plus [RefKind.CALL] references to external (`ext|...`) targets. */
    val refs: List<Ref>,
    val suppressions: List<Suppression>,
    /** External references from resources, GraphQL schemas, sibling sources, and compiled sibling bytecode. */
    val externalRefs: ExternalRefs = ExternalRefs(),
    /** Functions whose body only returns a constant and that carry a comment; see [Stub]. */
    val stubs: List<Stub>,
    /** Ways production code uses whole values of project classes, one per class, unit and way; see [ValueUse]. */
    val valueUses: List<ValueUse> = emptyList(),
)

@Serializable
data class ExternalRefs(
    /** Per-unit identifiers from uncompiled sibling sources and inactive Kotlin variants/targets, keyed by unit id. */
    val otherLangIdentifiersByUnit: Map<String, List<String>> = emptyMap(),
    /** Fully-qualified names in resources, SPI/Spring registrations, `plugin.yml`, manifests, and string literals. */
    val resourceFqNames: List<String> = emptyList(),
    /** GraphQL SDL `typeName -> fieldNames` mappings from `*.graphql` / `*.graphqls` / `*.gql`. */
    val graphqlTypeFields: Map<String, List<String>> = emptyMap(),
    /** Types referenced in compiled sibling Java/Groovy/Scala bytecode. */
    val bytecodeTypes: List<String> = emptyList(),
    /** Methods referenced in compiled sibling bytecode (`Owner#name(params)`). */
    val bytecodeMethods: List<String> = emptyList(),
    /** Fields referenced in compiled sibling bytecode (`Owner#field`). */
    val bytecodeFields: List<String> = emptyList(),
    /** Supertype FQCN to implementing class/lambda markers from compiled sibling bytecode. */
    val bytecodeImplementorsBySuperFq: Map<String, List<String>> = emptyMap(),
    /** True when at least one compiled sibling `.class` file was parsed. */
    val scannedOtherBytecode: Boolean = false,
)

@Serializable
data class UnitFacts(
    val id: String,
    val projectPath: String,
    val sourceSet: String,
    val isTest: Boolean,
    val isLibrary: Boolean,
    val mainClasses: List<String>,
    /** File names of the libraries on the unit's classpath, as `jackson-databind-2.17.2.jar`. */
    val libraries: List<String> = emptyList(),
    /** Resolved external Maven dependency coordinates (`group:artifact:version`). */
    val externalArtifacts: List<String> = emptyList(),
    /**
     * Library types that classes of this unit extend and that the program loading it brings (`compileOnly`): such a
     * program finds the classes and creates them, as Burp Suite does with a `BurpExtension`.
     */
    val hostTypes: List<String> = emptyList(),
    /** Units this unit compiles against (direct project dependencies). */
    val dependencies: List<String> = emptyList(),
    /** Units this unit can see `internal` declarations of (`-Xfriend-paths`, e.g. `:app/test -> :app/main`). */
    val friends: List<String> = emptyList(),
)

@Serializable
data class FileFacts(
    val path: String,
    val unit: String,
    val packageName: String,
    val isGenerated: Boolean,
    val directives: List<Directive> = emptyList(),
    /** Lines that hold code, not blank and not only a comment. */
    val codeLines: Int = 0,
)

/** A `kotachi-ignore` comment. */
@Serializable
data class Directive(
    val pos: Pos,
    /** `line` silences the next declaration or code line; `file` silences the whole file. */
    val scope: String,
    val rules: List<String>,
    val reason: String?,
    /** Inclusive 1-based line range a `line` directive covers; `0` when nothing follows it. */
    val startLine: Int = 0,
    val endLine: Int = 0,
)

/** A source range: 1-based lines and columns (UTF-16 units, like the Kotlin compiler). */
@Serializable
data class Pos(val file: String, val line: Int, val col: Int, val endLine: Int, val endCol: Int) : Comparable<Pos> {
    override fun compareTo(other: Pos): Int {
        var cmp = file.compareTo(other.file)
        if (cmp != 0) {
            return cmp
        }

        cmp = line.compareTo(other.line)
        if (cmp != 0) {
            return cmp
        }

        cmp = col.compareTo(other.col)
        if (cmp != 0) {
            return cmp
        }

        cmp = endLine.compareTo(other.endLine)
        if (cmp != 0) {
            return cmp
        }

        return endCol.compareTo(other.endCol)
    }

    override fun toString(): String = "$file:$line:$col"
}

@Serializable
enum class DeclKind {
    CLASS,
    INTERFACE,
    OBJECT,
    COMPANION,
    ENUM_CLASS,
    ANNOTATION_CLASS,
    ENUM_ENTRY,
    FUN,
    PROPERTY,
    TYPEALIAS,
}

@Serializable
data class Decl(
    val key: String,
    val kind: DeclKind,
    val name: String,
    val fqName: String,
    val unit: String,
    /** Enclosing declaration (class for members), or null at top level. */
    val parent: String?,
    /** The name identifier. */
    val pos: Pos,
    /** The whole declaration, its KDoc, annotations and modifiers included; null for a constructor property. */
    val extent: Pos? = null,
    val visibility: String,
    val modality: String,
    /**
     * Sorted markers: override, suspend, abstract, operator, ctor-property, main, var, delegated,
     * custom-getter, custom-setter, pure-initializer (a property whose initializer, if any, has no effects),
     * returns-value (a function whose result type, inferred or declared, is not `Unit`), reads-type-argument (a
     * function with `T::class` for its reified `T`), ...
     */
    val flags: List<String> = emptyList(),
    /** Annotations on this declaration, with transitive meta-annotations and string attributes. */
    val annotationUses: List<AnnotationFact> = emptyList(),
    /** Members this one overrides directly: project keys or `ext|...`. */
    val overrides: List<String> = emptyList(),
    /** Supertypes of a class with their type arguments, as project keys or `ext|...` plus `<args>`. */
    val supertypes: List<String> = emptyList(),
    /** A function's value parameters; a class's primary constructor parameters, when it has no other constructor. */
    val params: List<Param> = emptyList(),
    /** A function's extension receiver, as `Int?` in `fun Int?.percentOf()`, named `this`. */
    val receiver: Param? = null,
    val returnType: String? = null,
    /** Ids of the [Suppression]s in effect for this declaration at any enclosing scope. */
    val suppressedBy: List<String> = emptyList(),
    /**
     * For a delegated property: the innermost call of the delegate expression, as a project key or `ext|...`
     * (`ext|com.github.ajalt.clikt.parameters.options.option` for `by option("--x").int()`).
     */
    val delegate: String? = null,
    /**
     * For non-open production project functions with functional parameters: non-empty enclosing call [Frame]
     * chains at every direct invocation of parameter `index` inside the function's body, populated only when
     * the parameter does not escape (no non-call references) and every invocation is inside at least one frame.
     */
    val paramInvokeFrames: Map<Int, List<List<Frame>>> = emptyMap(),
    /** For a production function or property with a body of some length: what it does; for a class, its `init`. */
    val code: Code? = null,
)

/** One annotation application on a declaration or parameter, with its meta-annotations and string arguments. */
@Serializable
data class AnnotationFact(
    val fqName: String,
    /** Transitive meta-annotation FQ names (excluding `kotlin.annotation.*` and `java.lang.annotation.*`). */
    val metaAnnotations: List<String> = emptyList(),
    /** Named string (and string-array) attribute values, sorted by attribute name. */
    val attrStrings: Map<String, List<String>> = emptyMap(),
) {
    val simpleName: String get() = fqName.substringAfterLast('.')

    fun allStringArgs(): List<String> = attrStrings.values.flatten()
}

@Serializable
data class Param(
    val name: String,
    val type: String,
    val nullable: Boolean,
    val hasDefault: Boolean,
    val isVararg: Boolean,
    val pos: Pos,
    /** The declared type, as `String?` in `name: String? = null`. */
    val typePos: Pos? = null,
    /** The default value, as `null` in `name: String? = null`. */
    val defaultPos: Pos? = null,
    /** Annotations on this parameter (for reflective payload detection, etc.). */
    val annotationUses: List<AnnotationFact> = emptyList(),
    /** True when the parameter's expanded type is a function type or functional (SAM) interface. */
    val isFunctional: Boolean = false,
    /** The default value when it is a [Arg.constant]. */
    val defaultConstant: String? = null,
    /** Where the body of the function or class first branches on it: `if (p)`, `p == null`, `when (p)`, `p ?: x`. */
    val branch: Pos? = null,
)

@Serializable
enum class RefKind { CALL, READ, WRITE, TYPE, CALLABLE_REF, SUPERTYPE, IMPORT, ANNOTATION, DELEGATE, OPERATOR }

@Serializable
data class Ref(
    /** Enclosing non-local declaration, or null for file-level positions (imports). */
    val from: String?,
    val to: String,
    val kind: RefKind,
    val pos: Pos,
    /**
     * `test`: from a test unit. `generated`: from generated code or to a plugin-generated member.
     * Calls: `polling` (in the body of a `while`/`do-while` loop, of a `for` loop that `break`s or
     * `return`s, or of a `repeat` that `return`s), plus declarative model flags (`blocking`, `sleep`,
     * `wall-clock`).
     * `argument-name`: the name of a named argument, as `port` in `Config(port = 1)`; it passes a value in.
     * `matched`: the name of a type or object that a value is only compared with: `is X`, `X ->`, `== X`.
     * `class-literal`: a type named in `X::class`. `type-argument`: a type named in `decode<X>()`.
     * `value-used`: a `++`/`--` whose result is used, as in `"thread${count++}"`; it reads as well as writes.
     */
    val flags: List<String> = emptyList(),
    /**
     * For calls to project functions or constructors that have at least one nullable parameter or extension
     * receiver, a `Boolean` one, one with a constant default or one the body branches on: the arguments that
     * were passed (absent ones used defaults). Empty otherwise.
     */
    val args: List<Arg> = emptyList(),
    /** For [RefKind.CALL] references: lambdas, local functions and object literals up to [from], innermost first. */
    val frames: List<Frame> = emptyList(),
    /**
     * For project-target references: the function whose argument contains the reference
     * (the value flows into that call), or whose type argument it is (`mockk<Service>()`).
     */
    val argOf: String? = null,
    /**
     * For `wall-clock` external calls in test units: every call the result flows into within its statement
     * (and across measured-duration local `val`s), innermost first, through arguments, operators, nested
     * calls and receivers, and the calls a fluent chain is built from:
     * `[plus, isAfter, assertThat]` for `Instant.now` in `assertThat(x).isAfter(Instant.now().plus(ttl))`.
     */
    val flowsInto: List<String> = emptyList(),
    /**
     * For a write: the statement that makes it (`x = 1`, `this.x += 2`, `x++`), when it stands alone in a block
     * and nothing in it has an effect besides the write, so deleting it deletes nothing else.
     */
    val statement: Pos? = null,
    /**
     * For calls to project class constructors with `>= 2` functional parameters: each argument bound to an
     * instance method via a callable reference (`link::send`) or pure forwarding lambda (`{ link.send(it) }`),
     * non-empty only when at least two arguments at this call site are bound methods.
     */
    val boundMethodArgs: List<BoundMethodArg> = emptyList(),
    /**
     * For test [RefKind.CALL] references whose callee returns a type parameter (`mockk()`, `mock()`, `spyk()`):
     * the inferred project class/interface key of the substituted return type, if any.
     */
    val inferredReturnType: String? = null,
) : Comparable<Ref> {
    override fun compareTo(other: Ref): Int = compareRef(this, other)
}

/** A constructor argument bound to an instance method of a collaborator (`link::send` or `{ link.send(it) }`). */
@Serializable
data class BoundMethodArg(
    /** Index into the constructor's [Decl.params]. */
    val param: Int,
    /** Deterministic identity of the receiver expression within the call site (`var:link`, `prop:...`, `this:...`). */
    val receiverKey: String,
    /** Fully-qualified erased type name of the receiver instance (`demo.CoreLink`). */
    val receiverTypeFq: String,
    /** Simple name of the bound or forwarded instance method (`ready`, `send`). */
    val methodName: String,
)

@Serializable
data class Arg(
    /** Index into the callee's [Decl.params], or [RECEIVER_ARG] for its extension receiver. */
    val param: Int,
    /** The argument's type admits null (nullable or a platform type). */
    val nullable: Boolean,
    val nullLiteral: Boolean,
    val pos: Pos,
    /** The argument is the caller's own parameter at this index, passed on as it is (`put(item)` in `putOne(item)`). */
    val forwards: Int? = null,
    /** `true`, `false`, `null`, `""`, `emptyList()` or an enum entry's qualified name, when it is written as one. */
    val constant: String? = null,
)

/** [Arg.param] of the extension receiver: `x` in `x.f()`. */
const val RECEIVER_ARG = -1

@Serializable
data class Frame(
    /** `lambda`, `local-fun` or `object`. */
    val kind: String,
    /** For a lambda passed to a call: the callee, as a project key or `ext|...`. */
    val callee: String? = null,
    /** Names in the callee's other arguments (`Dispatchers.IO`), resolved; a parameter or local as `local|<name>`. */
    val calleeArgs: List<String> = emptyList(),
    /**
     * The dispatcher the callee or its arguments select, followed through `val`s: an `ext|` property or the call
     * that made it (`ext|kotlinx.coroutines.asCoroutineDispatcher`), or [INJECTED_DISPATCHER]. Null if none.
     */
    val dispatcher: String? = null,
    val suspend: Boolean = false,
    /** The callee is inline and runs the lambda in place, in the caller's context. */
    val inline: Boolean = false,
    /**
     * The lambda inherits its enclosing coroutine dispatcher without selecting a new one
     * (e.g. `coroutineScope`, `withTimeout`, `withContext(NonCancellable)`, or an implicit-receiver
     * `launch`/`async` inside an enclosing coroutine block).
     */
    val inheritsContext: Boolean = false,
    /** Index of the callee's value parameter that received this lambda, when resolved. */
    val paramIndex: Int? = null,
    /**
     * Calls applied to the callee's result, and `arg:`-prefixed targets of their arguments; for a dispatcher,
     * where it comes from, as in [dispatcher] (`flowOn(Dispatchers.IO)`).
     */
    val chained: List<String> = emptyList(),
    /** Source span of the lambda, local function or object expression. */
    val pos: Pos? = null,
)

/** One `@Suppress` / `@SuppressWarnings` annotation. */
@Serializable
data class Suppression(
    val id: String,
    val pos: Pos,
    val ids: List<String>,
    /** `file` for `@file:Suppress`, otherwise `declaration` (an annotated expression included). */
    val scope: String,
    /** Comment next to the annotation that says why, if any. */
    val reason: String?,
    /** What the annotation applies to: the file, the declaration or the expression. */
    val covers: Pos,
)

/**
 * A function whose whole body is a constant: `= null`, `return emptyList()`, `Result.success(Unit)`, an
 * enum entry, a constructor call with constant arguments, or nothing at all for a `Unit` function. Only
 * calls that log, print or wait may come before it. Recorded only when the function has a comment, on it,
 * inside it, or on its class.
 */
@Serializable
data class Stub(
    val decl: String,
    /** The constant as written; empty for a `Unit` function that does nothing. */
    val returns: String,
    /** The function's own comments (above it, inside it, after it), cleaned of comment markers, in source order. */
    val comments: List<String>,
    /** The body. */
    val pos: Pos,
    /** The comments above its class and the class's KDoc: they describe the class, not only this function. */
    val classComments: List<String> = emptyList(),
)

/** How code uses a whole value of a class, so that every property of it may matter. */
@Serializable
enum class ValueUseKind {
    /** Handed to code that takes any value, or turned into text: a serializer, a logger, a string template. */
    OPAQUE,

    /** Compared or hashed: `==`, a `Set` element, a `Map` key. */
    EQUALITY,
}

/** The first place in [unit] where a value of the project class [type] is used as a whole in the way of [kind]. */
@Serializable
data class ValueUse(val type: String, val kind: ValueUseKind, val unit: String, val pos: Pos)

private inline fun <T> compareList(a: List<T>, b: List<T>, compare: (T, T) -> Int): Int {
    val common = minOf(a.size, b.size)
    for (i in 0 until common) {
        val cmp = compare(a[i], b[i])
        if (cmp != 0) {
            return cmp
        }
    }

    return a.size.compareTo(b.size)
}

private fun compareArg(a: Arg, b: Arg): Int {
    var cmp = a.param.compareTo(b.param)
    if (cmp != 0) {
        return cmp
    }

    cmp = a.nullable.compareTo(b.nullable)
    if (cmp != 0) {
        return cmp
    }

    cmp = a.nullLiteral.compareTo(b.nullLiteral)
    if (cmp != 0) {
        return cmp
    }

    cmp = a.pos.compareTo(b.pos)
    if (cmp != 0) {
        return cmp
    }

    cmp = compareValues(a.forwards, b.forwards)
    if (cmp != 0) {
        return cmp
    }

    return compareValues(a.constant, b.constant)
}

private fun compareRef(a: Ref, b: Ref): Int {
    val head = compareValuesBy(a, b, Ref::pos, Ref::to, Ref::kind, Ref::from)
    if (head != 0) {
        return head
    }

    val flagsCmp = compareList(a.flags, b.flags, String::compareTo)
    if (flagsCmp != 0) {
        return flagsCmp
    }

    val argsCmp = compareList(a.args, b.args, ::compareArg)
    if (argsCmp != 0) {
        return argsCmp
    }

    val framesCmp = compareList(a.frames, b.frames, ::compareFrame)
    if (framesCmp != 0) {
        return framesCmp
    }

    return compareRefTail(a, b)
}

private fun compareRefTail(a: Ref, b: Ref): Int {
    val argOfCmp = compareValues(a.argOf, b.argOf)
    if (argOfCmp != 0) {
        return argOfCmp
    }

    val flowsCmp = compareList(a.flowsInto, b.flowsInto, String::compareTo)
    if (flowsCmp != 0) {
        return flowsCmp
    }

    val stmtCmp = compareValues(a.statement, b.statement)
    if (stmtCmp != 0) {
        return stmtCmp
    }

    val boundCmp = compareList(a.boundMethodArgs, b.boundMethodArgs, ::compareBoundMethodArg)
    if (boundCmp != 0) {
        return boundCmp
    }

    return compareValues(a.inferredReturnType, b.inferredReturnType)
}

private fun compareFrame(a: Frame, b: Frame): Int {
    val head = compareValuesBy(
        a,
        b,
        Frame::kind,
        Frame::callee,
        Frame::dispatcher,
        Frame::suspend,
        Frame::inline,
        Frame::inheritsContext,
        Frame::paramIndex,
        Frame::pos,
    )
    if (head != 0) {
        return head
    }

    val argsCmp = compareList(a.calleeArgs, b.calleeArgs, String::compareTo)
    if (argsCmp != 0) {
        return argsCmp
    }

    return compareList(a.chained, b.chained, String::compareTo)
}

private fun compareBoundMethodArg(a: BoundMethodArg, b: BoundMethodArg): Int {
    var cmp = a.param.compareTo(b.param)
    if (cmp != 0) {
        return cmp
    }

    cmp = a.receiverKey.compareTo(b.receiverKey)
    if (cmp != 0) {
        return cmp
    }

    cmp = a.receiverTypeFq.compareTo(b.receiverTypeFq)
    if (cmp != 0) {
        return cmp
    }

    return a.methodName.compareTo(b.methodName)
}

/** What a node of a [Code] does. */
enum class CodeKind(val id: String) {
    /** The function, property or `init`: its receiver and parameters as [BIND]s, then its statements. */
    FUNCTION("fun"),

    /** Statements. A block of one statement that binds nothing is that statement. */
    BLOCK("block"),

    /** The place where a local gets its name: a parameter, a `val`, an implicit `it` or `this` of a lambda. */
    BIND("bind"),

    /** A use of a local, a `this` that a lambda or an extension function brings included. */
    LOCAL("local"),
    LITERAL("literal"),

    /** `val x = value`: the value, then the [BIND]s. */
    LET("let"),

    /** An enum entry, an `object` or a `const val`. */
    CONSTANT("constant"),

    /** The instance of an enclosing class. */
    THIS("this"),
    SUPER("super"),

    /** A property that always gives the same value: a `val` without a getter of its own. */
    GET("get"),

    /** Any other property. */
    READ("read"),
    CALL("call"),
    NEW("new"),

    /** A named or spread argument. */
    ARGUMENT("argument"),
    OPERATOR("operator"),

    /** `&&`, `||` and `?:`, which may skip their right side. */
    LAZY("lazy"),
    ASSIGN("assign"),
    TYPE("type"),

    /** `is A` and `in x` of a `when` branch. */
    PATTERN("pattern"),
    LAMBDA("lambda"),
    IF("if"),
    WHEN("when"),
    ENTRY("entry"),
    LOOP("loop"),
    RETURN("return"),

    /** A `return` from a lambda; the label says how many lambdas are between the two. */
    YIELD("yield"),

    /** `break` and `continue`; the label says how many loops are between the jump and its own. */
    BREAK("break"),
    THROW("throw"),
    TEMPLATE("template"),

    /** Anything else; the label has its keywords. */
    OTHER("other"),
    ;

    companion object {
        private val BY_ID = entries.associateBy { it.id }

        /** Of a label in [Code.labels]: its first word. */
        fun of(label: String): CodeKind = BY_ID.getValue(label.substringBefore(' '))
    }
}

/**
 * The parameters and body of a function as a tree in which every name is resolved: a local is a number, any other
 * name the key of its declaration, and a receiver that the source leaves out is written out. Two functions whose trees
 * are equal do the same thing.
 */
@Serializable
data class Code(
    /** What nodes are, each once: the id of a [CodeKind], then what tells it apart, as `call ext|kotlin.text.trim`. */
    val labels: List<String>,
    /** Types of expressions and locals, each once; the type parameters of the function by their position. */
    val types: List<String>,
    /** The names of the locals; those of the parameters come first. */
    val locals: List<String>,
    /**
     * The nodes in the order of the source, parents first, [NODE_FIELDS] numbers for each: its label, its type or -1,
     * its local or -1, the number of the node after its last descendant, and where it starts and ends in [text].
     */
    val nodes: List<Int>,
    /** The source of the function. */
    val text: String,
    /** Where [text] starts. */
    val line: Int,
    val col: Int,
) {
    companion object {
        const val NODE_FIELDS = 6

        /** In a label, before the name of something that has no key: a member of an object written in a function. */
        const val UNNAMED = "??"

        /** A [CodeKind.TYPE] under a call of an inline function that asks for its type arguments at run time. */
        const val REIFIED = "reified"
    }
}
