# Language design

Clo gives several languages a familiar way to read source. Each
[dialect](langs/) shows the translation beside the code that implements it.
See [Using and extending Clo](DESIGN.md) for the compiler and build
commands, and [Formatting](FORMATTING.md) for layout conventions.

## Philosophy

Start with a program you want to read. What should stand out on the page?
In a loop it might be the dimensions of the iteration. In a function
signature it might be a pointer to read-only storage. In a stylesheet
it might be the relationship between a selector and its nested rules.
The [side-by-side comparisons](COMPARISONS.md) show where the syntax
helps and where it can obscure a simple formula.

1. **Choose the form by what it does.** A loop that fills four output
   slots is `dotimes`. Calling it `for` would suggest a sequence of results.
   `decl` introduces a binding or a forward declaration.
2. **Make departures from Clojure easy to see.** In a statement position,
   `(decl [size: int = 64])` declares a name. Subsequent writes use `set!`.
   The surrounding scope determines whether the name is local.
3. **Extend a pattern before inventing another one.** Keywords are grammar.
   `x: float` reads the same in a parameter list and a binding.
   Write the result beside the function name, as in `(defn size: int [] ...)`.
   Repeating index and bound pairs in `[i 2 j 2 k 2]` visibly adds loops.
4. **Let native details stay visible where they matter.** The author chooses
   `point.x` or `state->progress`. A reader can see which access goes through
   a pointer. Similarly, `0.5f` says which precision the author intended.
   Hiding either choice would make native behavior harder to review.
5. **Keep the generated program unsurprising.** Preserve evaluation order,
   branch placement, storage lifetime and the number of times an expression
   runs. If a rewrite would repeat a call, bind its result once or reject the
   form. Inspect the generated source as part of reviewing the dialect.
6. **Design from actual use.** Start with a function we want to maintain.
   Try the spelling on the whole function, including the awkward lines.
   Consider what the next reader gains and what the compiler now has to
   know. Shorter code is one benefit. Consistency across a related group of
   functions matters too.
7. **Use the `:subs` table like a map legend.** A reader can look up a
   form in the header once and understand its meaning throughout the file.
   An LLM can repeat a row cheaply across modules. Include it when it
   helps someone predict and review the generated code, even for a single
   target.

The first three principles come from the questions in
[Sqwift's philosophy](https://github.com/shaunlebron/sqwift/blob/19f7c9bbcc0023d54703c00da056f7e17e336e1b/README.md#philosophy).

**Proposed amendment for review — Share grammar where the roles match.**
A reader moving between dialects should know where to find a name, its
type and its initial value. A dialect can put those parts in familiar
Clo positions even when the target writes them in a different order.
Keep the target's choices visible whenever they affect what the program
can do. For example, Swift and JavaScript can both read
`(decl [x | let = 1])`. Only JavaScript allows a later reassignment to `x`.

Try the convention on a file written for just one target. Would it still
help someone read the file and predict the generated code? If the only
benefit is making two files identical, keep the native forms. Use
`:subs` for a correspondence specific to a file, or keep the two
implementations separate. See the [declaration trial](MUTABILITY.md#declaration-trial).

**What belongs in the legend?** With `:langs [:js :lua]`, the row
`FIRST [0 1]` tells a reader where indexing starts in each language.
A declaration with a reader conditional can express the same choice,
`(decl [FIRST | const = #?(:js 0 :lua 1)])`. Putting it in the header
lets the reader find it alongside the other differences between targets.

**Audit built-in forms.** Which shared and language-specific forms would
be clearer as [`:subs` rows](DESIGN.md#substitution-rows)? Try each
candidate in real modules. What would a reader have to guess without the
row? Does adding it make other choices harder to find? Check that the
translation preserves evaluation order and behavior.

The [first audit batch](BUILTINS.md) moved script conveniences, JavaScript
equality and Swift type aliases into explicit rows. JavaScript equality
uses call patterns such as `(= a b)`; a bare `=` row would also rewrite
the initializer marker in `(decl [x | const = 1])`. The second batch
prefers native remainder, division and bitwise punctuation. Declaration
annotations now use native forms, freeing `^` for XOR. Kotlin retains native word operators for bitwise operations, with optional
named aliases. See the [audit record](BUILTINS.md)
for the decisions and tests.
Native operators are now declared in each language's Markdown guide and
become callable through generic compiler handlers. Suggested subs retain
portable aliases such as `=` and C-style logical `and`; native arithmetic
needs no module rows. `clo/infix` and `clo/prefix` remain explicit emission
primitives. Only plain-symbol rows apply in the type DSL; array dimensions
remain expressions, preserving pointer and type constructors.

## Where the syntax comes from

Record the source of a new convention and the choice Clo makes.
Put usage examples in the dialect that implements them.

### Names and control flow

Clojure supplies `ns`, `defn`, `if`, `when`, `set!` and the shape of calls.
These names describe operations the target already supports. Clo ships
no runtime library. A call to `sqrt` still needs a definition or import
in the target environment.

- Fennel influenced the goal of readable generated source.
  Hy informed native loop control and evaluation order. Jank inspired
  source diagnostics. Jolt influenced how we thought about compiler passes.
- Clojure’s `cond` pairs tests with results. In a value position every
  path must supply a result, so Clo requires a final `:else`.
  A statement can fall through.
- Clo extends `dotimes` with the repeated bindings familiar from
  `doseq`. In `[i 3 j 4]`, the first index varies slowest. Each
  `:when` or `:while` belongs to the loop immediately before it.
- A `dotimes` bound can be an expression. The target determines when
  it is evaluated. A Swift `stride`
  evaluates its bound once. A C loop can read it on each iteration.
  Bind a computed bound before a shared loop if it must run once.
- A comprehension produces a result. [Python](langs/python.md) chooses
  a collection or generator. [C#](langs/csharp.md) uses LINQ. This is
  why Clo distinguishes `for` from a loop run for its effects.

**Open question.** Shaun found the comma in `[n: int, values]` awkward
and considered `[n: int :in values]` for `doseq` and comprehensions across
dialects. The compiler would accept either spelling, with the formatting
guide calling for `:in` only on typed bindings. Shaun is still weighing
the change. For now, keep the comma.

### Pattern literals

Clojure's `#"..."` marks a pattern and preserves its backslashes. Like
`defn`, it gives a familiar grammar to a role that several targets share.
[JavaScript](langs/javascript.md#regular-expressions) has a regex literal.
[Lua](langs/lua.md#patterns) takes patterns as ordinary strings, so there
is no native literal syntax to displace. Even in a Lua-only file, the
prefix tells the reader which grammar to use.

For example, `#"\d+"` asks Clo to express a run of digits in the target's
pattern language. Lua receives `"%d+"`. An ordinary string passes through
unchanged, so Lua's own `"%b()"` remains available for balanced parentheses.
The caller still chooses the matching function and how to use its result.

Each target opts in to the patterns it can express directly. Lua rejects
alternation and inline flags at compile time. It keeps its byte indexing
and locale rules. Where those differences matter, choose a native pattern
in a reader conditional. Clo adds no matching engine.

### Types and access

[Sqwift’s syntax vectors][sq-types] build on Schema’s `:-`. Shaun proposed
attaching `:` to the declared name and writing a function’s result after
its name. This puts the return type in the same place as the type of a
variable. A pipe introduces modifiers after that type. Clo uses `=` for a parameter
default or field initializer.

The pipe separates function modifiers from the name and type, so the
parser can recognize them without a list of legal words. For Kotlin,
Swift, Java and C# functions and methods, preserve prefix modifiers in
source order and let the target compiler check their legality. Swift
effects such as `throws` follow the parameters.

Use `decl` for a function signature and `defn` for an implementation,
even when its body is empty. This keeps the choice visible without
teaching the compiler which modifiers imply a declaration. For example,
Kotlin uses `(decl reset | expect [])` and `(defn reset | actual [])`.
Class methods omit `defn` and keep `decl` for signatures. Interfaces and
protocols retain their shorthand for requirements.

The [Sqwift selectors][sq-paths] credit js-interop. Clo extends this
pattern to paths like `(get-in camera [->faces i .width])`. Read the path
left to right. The generated access is `camera->faces[i].width`. A write
uses the same path, so a computed index occurs once on the left of an
assignment.

Keep `set!` and `set-in!` as the assignment forms for now. Native compound
assignment calls such as `(+= x amount)` emit the target operation directly;
they can have conversion, overloading and in-place behavior that differs
from a read, arithmetic call and write. Revisit whether ordinary assignment
should also have a native `(= target value)` spelling, and how that would
relate to declaration initializers and explicit equality substitutions.
No native `=` call is installed today.

We borrowed jank’s rule that a type constructor wraps another type.
For example, jank’s `(:* (:* char))` becomes `(* (* char))` in Clo.
Shaun suggested combining adjacent stars as in C. Clo accepts `(** char)`
for the same type. We tried keyword constructors and preferred the lighter
symbol spelling in signatures with several nested types.
Clo implements a subset of [jank’s DSL][jank-types]. For function pointers,
`(* (fn: int [int]))` follows jank’s pointer around a function type.

Shaun proposed threading types from the inside out, inspired by Clojure’s
`->`. Clo spells expression threading `clo/->` to distinguish its source
transformation from native operators. In type position `(> float const *)` means `(* (const float))`.
Moving `const` after the star makes the pointer itself read-only.
A vector step wraps the previous type in an array. `(> float* [2])` is
an array of two pointers. `(> float [2] *)` points to an array of two floats.
A suffix wraps the name it touches, even inside another type. That keeps
`[float* 2]` equivalent to `[(* float) 2]` and leaves the outer pointer
explicit in `(* [float 2])`.

[sq-types]: https://github.com/shaunlebron/sqwift/blob/19f7c9bbcc0023d54703c00da056f7e17e336e1b/syntax.md#declarations-and-type-annotations
[sq-paths]: https://github.com/shaunlebron/sqwift/blob/19f7c9bbcc0023d54703c00da056f7e17e336e1b/syntax.md#L1039-L1075
[jank-types]: https://book.jank-lang.org/cpp-interop/dsl.html

### Native cues

- C and C++ put a star after a type name in `p: float*` and before an
  expression in `*p`. A reference declaration `row: Row&` and the address
  expression `&row` follow the same distinction.
- The preprocessor prefix in `##(when FLAG ...)` marks a build decision.
  A bare flag tests its value. `(defined FLAG)` tests its presence.
- Shaun’s `#[receiver :draw]` spelling combines Objective-C brackets
  with Clojure reader dispatch. [ClojureC](https://github.com/schani/clojurec#objective-c-bridge)
  is a precedent for bare names and keyword labels. The `&` before
  trailing variadic arguments borrows Clojure’s rest marker.
- Java’s `new-proxy` draws on Clojure’s [proxy](https://clojure.github.io/clojure/clojure.core-api.html#clojure.core/proxy).
  A distinct head tells readers to expect an anonymous class body.
  The argument vector separates constructor arguments from its members.
- In Metal, the binding belongs to the parameter because two resources
  of the same type can occupy different slots. Preserve the native
  attribute marker and the order of stacked attributes.

### Documents and stylesheets

[HTML](langs/html.md) uses Hiccup vectors. Huff2 inspired its tag shorthand
and attribute handling. The surrounding tag gives a child its language.
For example, `[.note]` in HTML makes a div with a class. Inside `style`
it names a CSS rule. The reader must know the language before it encounters
a JavaScript array hole or an object with shorthand properties.

[CSS](langs/css.md) builds on Shaun’s Clojure `->css` gist. Spaces between
selector parts keep their CSS meaning. Separate declaration maps allow
repeated properties in source order while preserving the duplicate-key
check within each map.

[Property lists](langs/plist.md) keep the declaration and DOCTYPE visible.
Once inside the root, maps and vectors distinguish dictionaries from
arrays. Both `.plist` and `.mobileconfig` use this grammar. Applications
decide which keys have meaning.

## Explicit closure captures

In `(fnc: int [&total, saved = total] [] (- total saved))`, the closure
reads the current total through a reference and remembers its starting
value. The capture vector lists what the closure takes from its surrounding
scope. The parameter vector lists what the caller supplies on each call.
Giving the two vectors a distinct head, `fnc`, keeps the first vector of
`fn` unambiguously available for parameters, even when the body starts
with another vector.

Captures can introduce names. In [Swift](langs/swift.md#closures-and-overloads),
`[receiver | weak = self.delegate]` creates a weak binding when the closure
is formed. Using the declaration conventions for `|` and `=` keeps the
name first. A comma ends each capture before the next one begins. Captures
omit types and allow native rules that ordinary declarations do not.
In [C++](langs/cpp.md#allocation-lambdas-and-ranges), `[=, &total]` starts
with an unnamed default. The reader already distinguishes standalone `&`
from `&total`. The capture handler interprets the latter as a reference
capture, so ordinary address expressions keep their meaning elsewhere.

An empty capture vector shows why the target matters. C++ `fnc` with
`[]` forbids captures, while plain `fn` emits `[=]`. Swift can still capture
names implicitly when its explicit list is empty.

## Braced initialization

C array declarations already use vectors for braced initializers.
Extending that spelling to `(decl [p: Point = [x, y]])` lets the declaration
supply the type once. Every element is one expression, so commas are
optional. This preserves the meanings of `[]`, `[x]` and `[x y]` without
asking the reader to guess whether the first symbol names a type.
In [C++](langs/cpp.md#braced-initialization), the same list can initialize
a return value, an assignment or a function argument.

Use `(init [x, y] : Point)` when the type belongs to the value itself.
The enclosing form keeps the vector and type together as one argument.
Putting the type inside the vector would make `[x y : Point]` look like
a declaration of two names. The postfix marker follows `(cast x : float)`
and works for compound types such as `(struct Point)`.

The two heads preserve a distinction that affects generated code.
A cast converts an expression. A typed initializer constructs a value
from a list. [C](langs/c.md#casts-and-aggregates) uses a compound literal,
`(Point){x, y}`. C++ uses `Point{x, y}`, since the C spelling requires
an extension there. Shared headers keep the C spelling for plain names
because C translation units include them too. [Metal](langs/metal.md#aggregates)
also puts the type before the braces.

## Type markers

Define each language’s type vocabulary once. Use the same grammar wherever
a type appears, including results, parameters, fields, locals, globals,
aliases, casts, callbacks and generic arguments. Parse the type first,
then apply the rules of its position. A C function can return a pointer
to an array, but it cannot return the array itself.

A C++ `View&` has the same meaning on either side of a function signature.
A parser that recognizes references only on bindings forces an author to
change the API to return a pointer. Keep that choice with the author.
The emitter handles where the name goes, even when a callback or array
requires parentheses around part of the declaration.

Shaun’s rule is to show `:` when switching from ordinary Clo to the type
DSL. Apply it to names, aliases, casts, bridges and initializers. In
`(init [lo, hi] : (struct Range))`, the vector holds expressions and the
marker introduces one type. Nested constructors and template arguments
are already inside the type DSL. Function types keep the colon on `fn:`
so the result annotation has the same spelling in a signature and an
implementation. For example, `(* (fn: int [float]))` emits `int (*)(float)`.

Track exceptions here and revisit them when the corresponding grammar
changes or a new use makes the boundary hard to see.

- In `(decl [p: int* | static const = src])` the colon
  introduces `int*`. The words after `|` modify the declaration. In
  `(decl [x | let = 1])` there is no explicit type. See the
  [declaration trial](MUTABILITY.md#declaration-trial).
- `(defstruct (typedef Request) ...)` names an anonymous struct and
  declares its alias. It shares the spelling of a type constructor.
  Revisit when extending struct declarations.
- GNU label addresses use `&&label` in expressions. C++ rvalue references
  use `T&&` in types. Both are deferred until a native integration needs
  them. Jank represents the latter with `(:&& T)` in its type DSL.

## Target-specific type spellings

Shaun proposed `: "in vec3"` while considering GLSL interfaces. Storage,
precision, interpolation and layout describe separate properties. Nesting
them made the emitted order hard to predict. Preserve the native order in
one string. Array dimensions still wrap the type as in `["uniform vec4" 8]`.
The same escape hatch works for C-family declarations.

A string is an opaque declaration prefix. Clo keeps the name and bounds
structural and leaves type compatibility and qualifier legality to the
target compiler. When a type spelling varies by target, select it
with a reader conditional.

## Reserved forms and native names

The [core vocabulary](langs/_common.md#core-vocabulary) lists the
unqualified names reserved across languages. Languages supply their own
handlers. A language can omit any core form. Only using an unsupported
form is an error. For example, Swift supports `(await (load))` while
`(yield value)` is unavailable in its current grammar. C++20 coroutines
use both forms. Neither form requires a language prefix.

The `str` form keeps expressions in the ordinary grammar. For example,
`(str "Total: " (clo/infix "+" subtotal tax))` needs no special string reader, and
substitutions and reader conditionals work as they do in other calls.
Swift and Kotlin can still emit native interpolation. The common contract
covers building a string. The target determines how a value is printed.

Prefer qualified names for language-specific extensions such as
`objc/bridge` and `cpp/namespace`. These names stay reserved when another
language is active. An unqualified handler is local to its language.
For example, `(discard)` emits `discard;` in GLSL and calls `discard()`
in C. The host compiler resolves ordinary calls.

Use the native spelling `__asm__` for basic assembly. The author supplies
one string with the exact instruction separators. Clo emits a statement
even in return position. Other names such as `__builtin_sqrtf` remain ordinary
calls. Reserve `/` for Clo extensions and use `::` for native C++ scopes.

## Where translation stops

The compiler reads source as data. It checks the structure of forms,
tracks names where the dialect needs them and preserves source locations.
The host compiler resolves names in external headers, overloads, expression
types and conversions. Use the target’s parser or validator to check the
generated document when its contents have a separate schema.

Keep details that affect behavior visible in the source.

| Choice | Why it matters |
| --- | --- |
| `0.5f` or `0.5` | Changing precision can change an overload or a rounded result. |
| `(decl [distance: float = (sqrtf squared)])` | The native compiler knows the return type of a library call. Clo can infer a C declaration from a direct literal. |
| `(1-t)*a + t*b` or `a + t*(b-a)` | Algebraically equivalent expressions can round differently. Keep the original operation order. |
| `static`, `inline`, `extern` | A header may appear in several translation units. The author controls storage and linkage. |
| `:outputs` and `:globals` | One selects generated files. The other records which host files own external state. |

Use reader conditionals where the operations genuinely differ. A module
should produce the same translation for a given output whether that output
is requested alone or alongside others. See the [module example](DESIGN.md#compile-a-module-or-project).

## Mutation names

Shaun proposed naming suggested mutation aliases after the update function.
When a native assignment or update operator corresponds to a Clojure core
function with a word name that could be passed to `swap!`, suggest
`<name>!` as an explicit `:subs` row in that language's guide. The native
operator remains the built-in spelling; the alias is a module choice, not
another compiler handler.

For example, `(inc! x)` maps to `(++ x)` and `(dec! x)` to `(-- x)` where
supported: both return the updated value, like `inc` and `dec` applied by
`swap!`. Postfix `__++` and `__--` return the previous value and must not
use these aliases. Suggested binary updates include `(rem! x n)` for
`(%= x n)` and `(bit-and! x mask)` for `(&= x mask)`. Use `div!` as the readable exception for division assignment;
there is no Clojure core function named `div`. Symbolic functions such as
`+`, `-` and `*` are excluded: use native `+=`, `-=` and `*=` rather than
introducing `+!`, `-!` or `*!`.

These names describe updates, not atomic operations or portable Clojure
semantics. Preserve the target's arithmetic, conversion, overloading and
evaluation rules. Python's `%=` corresponds to `mod!` rather than `rem!`
for negative operands. A statement-only assignment stays statement-only
through an alias. Suggest only rows supported by that language, and do
not expand an update into repeated reads of its target.
This rule concerns functions, not macros: JavaScript's `&&=` and `||=` do
not imply `and!` and `or!` aliases for Clojure's logical macros.

## How a proposal becomes a decision

- Show a real source example, the proposed Clo spelling and the desired
  native output. Include one case where the spelling could mislead.
- Check the smaller alternative first. A local declaration or native helper
  may solve the problem without a new language feature.
- Exercise the relevant targets and check a failure case. Match the original
  behavior on the important boundaries, including floating-point precision.
  Exact assembly comparisons are useful evidence for a migration when the
  toolchain permits them.
- Record the rationale here and the translation in the relevant dialect.
  Follow the [language boundaries](DESIGN.md#language-boundaries) when
  deciding which targets opt in. Keep cross-language and rejection tests
  in the compiler suite.
