# Using and extending Clo

Clo reads `.clo` files as data and emits source for the selected language.
Run these examples from the Clo directory with [Babashka](https://book.babashka.org/#installation).
A dialect file runs as Babashka code, so use a trusted file.

- [Compile a fragment](#compile-a-fragment) or [build a project](#compile-a-module-or-project).
- Read the [language rationale](LANGUAGE.md), [formatting conventions](FORMATTING.md)
  and [side-by-side comparisons](COMPARISONS.md).
- Set up [Vim highlighting or macOS Quick Look](plugins/README.md).

## Compile a fragment

Pass a dialect ID or a `.clj` path to print a translation to standard output.
Try the same function in C and Swift.

```sh
printf '%s\n' '(defn square: int [x: int] (clo/infix "*" x x))' > square.clo
bb compile c square.clo
bb compile langs/swift.clj square.clo
```

Each dialect in [langs/](langs/) pairs a Babashka implementation with notes,
operator declarations and executable examples. For example, [swift.clj](langs/swift.clj) implements
the forms in [swift.md](langs/swift.md). Existing commands that pass a `.md`
path load the sibling `.clj` file. All entry points also read its native
operator declaration from the Markdown guide.

| Family | Dialects and output IDs |
| --- | --- |
| Native | [C](langs/c.md) `:c`, [C++](langs/cpp.md) `:cpp`, [headers](langs/header.md) `:h` |
| Apple | [Objective-C](langs/objc.md) `:m`, [Objective-C++](langs/objcpp.md) `:mm`, [Swift](langs/swift.md) `:swift` |
| Shaders | [GLSL](langs/glsl.md) `:glsl`, [Metal](langs/metal.md) `:metal` |
| Managed | [Java](langs/java.md) `:java`, [C#](langs/csharp.md) `:cs` |
| Scripts | [JavaScript](langs/javascript.md) `:js`, [Lua](langs/lua.md) `:lua`, [Python](langs/python.md) `:py` |
| Web | [HTML](langs/html.md) `:html`, [CSS](langs/css.md) `:css` |
| Apple property lists | [XML property lists and profiles](langs/plist.md) `:plist`, `:mobileconfig` |

## Compile a module or project

A module starts with `ns` or a `#clo` header. For one output, include
its extension in the filename and any namespace, as in `count.h.clo` and
`count.h`. For multiple outputs, omit the target extension from both. Each output reads the same
body. Use `#?` to select one form and `#?@` to splice a vector of forms.

An output can accept its own options under its output key. For example,
`(ns meter {:outputs [:swift :java] :swift {:auto-arg-labels? false}})` omits
implicit Swift argument labels. Only the Swift emitter sees this setting.
See [Swift signatures](langs/swift.md#function-signatures).

A `#clo` header uses EDN for its settings. List the output IDs in `:langs`.
Each optional `:subs` entry maps a symbol, keyword or call pattern to a
vector with one replacement per language, in the same order. Put per-language
settings in `:opts`. See [header formatting](FORMATTING.md#clo-file-headers).

```clojure
#clo
{:langs [      :swift :java]
 :subs  {bool [Bool   boolean]
         var  [var,   ]}
 :opts  {:swift {:auto-arg-labels? false}}}

(defclass Flag
  [active: bool | var = false]
  (setActive: void [value: bool] (set! active value)))
```

A comma marks a column boundary in a replacement vector. An empty column
omits the matched form. For example, `[, final]` leaves out the Swift
modifier and `[var, ]` leaves out the Java modifier. In `[a,,b]` the middle
language gets no form. Each target reads its own column as one Clo
form. Commas inside that form follow the target's rules. For example,
`<List String>` occupies one Java column and `[]` is a Swift value.

```clojure
#clo
{:langs [              :swift    :java]
 :subs  {strings      [[String]  <List String>]
         (list/empty) [[]        (new <ArrayList>)]}}

#?(:java (import java.util.List))
#?(:java (import java.util.ArrayList))

(defclass Names [items: strings = (list/empty)])
```

The field becomes `let items: [String] = []` in Swift and
`List<String> items = new ArrayList<>();` in Java.

### Substitution rows

Use native literal spellings in single-target modules, such as `null` in
Kotlin and `None`, `True` and `False` in Python. Literal names are ordinary
source symbols; they need no translation when already native. In shared
modules, use explicit `:subs` rows when targets need different spellings.
For example, `nil [nil null]` for `:langs [:swift :kt]` lets both targets
share `(return nil)`.

```clojure
#clo
{:langs [       :kt   :py]
 :subs  {nil   [null  None]
         true  [true  True]
         false [false False]}}

(defn parse-switch [text]
  (cond
    (clo/infix "==" text "on") true
    (clo/infix "==" text "off") false
    :else nil))
```

Fragments and `ns` modules have no substitution table, so use the target
spellings directly. Native operator calls are available without rows;
see [operator declarations](langs/_common.md#native-operator-declarations). Module settings such as `:auto-arg-labels? false`
still use Boolean values.

Define `nil?` and `some?` with call rows when you need them. A `nil` row
only replaces the symbol itself. Each predicate spells out the target's
test for absence or presence.

```clojure
#clo
{:langs [               :js                      :py]
 :subs  {(nil? x)      [(clo/infix "==" x null)  (is x None)]
         (some? x)     [(clo/infix "!=" x null)  (is-not x None)]
         (and a b ...) [(clo/infix "&&" a b ...) (clo/infix "and" a b ...)]}}

(defn just-set [previous, current]
  (and (nil? previous) (some? current)))
```

The [JavaScript](langs/javascript.md) rows treat both `null` and
`undefined` as absent. Use JavaScript's `===` and `!==` if only `null` counts.
The [Python](langs/python.md) rows use identity to bypass overloaded
equality. In both languages `false` and zero count as present.

When writing a module by hand or with an LLM, start with **Substitutions**
near the top of each language guide. Each map suggests replacements for
one language. Pick just the entries the module uses. Write the values
directly in the target's syntax, such as `<List Foo>` in Java or `[Foo]`
in Swift. Native operators come from the guide's `edn operators` block. Suggested
aliases only apply when copied into the module header.

In `:subs`, collect the replacements for each key into a vector in
`:langs` order. These rows come from [JavaScript](langs/javascript.md#substitutions),
[Lua](langs/lua.md#substitutions) and [Python](langs/python.md#substitutions).

```clojure
#clo
{:langs [            :js                   :lua                 :py]
 :subs  {nil        [null                  nil                  None]
         FIRST      [0                     1                    0]
         (= a b)    [(clo/infix "===" a b) (clo/infix "==" a b) (clo/infix "==" a b)]
         (count xs) [(get xs .length)      (lua/len xs)         (len xs)]}}

(defn first-or-nil [xs]
  (if (= (count xs) 0) nil (get xs FIRST)))
```

The guides borrow unqualified call names from `clojure.core` and `str/`
names from `clojure.string`. These are naming conventions. Clo only
applies the rows you copy. Check the native behavior for your data.
For example, Lua's length operator assumes a dense sequence here.

Use a symbol to replace a name throughout the module, including in
local declarations. Use a call pattern to change only calls. For
example, `(min ...)` leaves a variable named `min` alone. It still
matches calls to a local function named `min`.

Put `...` last in a call pattern to capture zero or more arguments.
Use it once as an argument in each replacement to splice them in place.

```clojure
#clo
{:langs [           :js                 :lua]
 :subs  {(add ...) [(clo/infix "+" ...) (clo/infix "+" ...)]
         (min ...) [(Math.min ...)      (math.min ...)]}}

(defn capped-sum [limit, a, b, c]
  (min limit (add a b c)))
```

`(add ...)` forwards every argument. The replacement `clo/infix` still needs at
least two operands. To enforce that minimum in the pattern itself, write
`(add a b ...)` and use `(clo/infix "+" a b ...)` in each column. A pattern without
`...` requires exactly the listed arguments.

Call patterns may overload one name by arity. Exact arities win before a
variadic row, regardless of row order. Reject duplicate exact arities,
multiple variadic rows for one name, and mixing a symbol row with call rows
for that name. A call with no matching arity is an error.

```clojure
#clo
{:langs [             :c]
 :subs  {(- a)       [(clo/prefix "-" a)]
         (- a b ...) [(clo/infix "-" a b ...)]}}
```

Only plain-symbol substitutions apply within the type DSL, including
constructors, callback signatures and generic arguments. For example,
`real [float]` changes `(* real)` to `(* float)`, while a `(* a b ...)`
call row leaves that pointer type alone. Array dimensions are value
expressions, so `(+ n 1)` in `[real (+ n 1)]` uses the native operator
handler and can also use an explicit call row.
Language-specific type arguments, such as the type in `is` or `cpp/new`,
follow the same boundary.
Dialect maps opt these positions in with `:type-arguments`: sets contain
zero-based argument offsets, keyed by a call head or `[head arity]` for
an arity-specific rule.

Native `+`, `-`, `*` and comparisons need no rows. Arity-overloaded subs
remain available for optional conventions and custom vocabulary.

Keep equality aliases as call rows. `(= a b)` never matches the bare
initializer marker in `[x = value]`; a symbol row for `=` would.
Assignment forms such as `set!` keep their dedicated handlers.

Symbols can stand for names, compound types or values. A zero-argument
call can expand to a literal or a constructor.
Keyword rows accept only keywords and empty columns. Use an empty
column to omit a modifier. Write `| var` with a symbol row.
If the row omits the only modifier, the pipe contributes nothing.
The symbol `nil` occupies a column. Only an empty column omits a form.

A call pattern binds distinct names and uses each argument once in
order. Calls with arguments cannot be omitted.
For example, `(str/= a b)` can map to `[(== a b) (call a .equals b)]`.
Qualify keyword keys. Symbol keys and call heads may be bare or qualified.
Replacements do not trigger further substitutions. Write the final
spelling in each column, even if another row already supplies it.

In dialects that support `clo/->`, Clo expands threading before matching
substitution rows. Thus `(clo/-> (items) count)` matches `(count xs)` just
like `(count (items))`. Replacement bodies still do not trigger another
substitution pass.

Save this as `scale.clo`. Only the header gets the two modifiers.

```clojure
(ns scale {:outputs [:h :glsl]})
(defn twice: float | #?@(:h [static inline]) [x: float]
  (clo/infix "+" x x))
```

```sh
bb compile scale.clo build
bb compile --check scale.clo build
```

This writes `build/scale.h` and `build/scale.glsl`, then checks both files.
`--check` reports missing or stale files without writing. Clo validates
all outputs before publishing, skips unchanged files and refuses to
replace handwritten files. Located errors include a filename and caret.

For native debugging, use `bb compile --debug scale.clo build` and compile
the generated code with `-g`. Use the same flags when checking freshness.
Keep debug output local because `#line` directives contain absolute paths.

### Project generation

Put this in `clo.edn` beside a directory named `src` in your project.

```edn
{:app {:roots ["src"]
       :modules {"src/count.h.clo" {:guard "APP_COUNT_H"}}}}
```

Save this as `src/count.h.clo`.

```clojure
(ns count.h {:outputs [:h]})
(defn count-items: int | static inline [] 3)
```

From the project directory, run the following commands with the path to
Clo’s task file. The first generates `src/_clo/count.h`.

```sh
bb --config /path/to/clo/bb.edn generate app
bb --config /path/to/clo/bb.edn generate --check app
```

From Clo itself, use `bb generate --config /path/to/project/clo.edn app`.
Omit target names to build all targets. Paths are relative to the project
configuration. Each target can declare `:depends` on other target keywords,
remap native includes with `:include-paths` and select functions by symbol
with a module option such as `:only #{count-items}`.

To embed a module in a C file, give it a `:c` output and put a line like
`#include_clo "src/math.c.clo"` in `src/main.c.in`. The extension before
`.in` selects the output. The [generator](src/clo/generate.clj) writes
`src/_clo/main.c` and skips the standalone copy of the embedded output.
Include each source once per template. When retiring a template, a module’s
`:previous-section` can identify the old source path after that source is gone.

### Embedding functions in a native host

Document external storage by defining file in the optional `:globals` clause.

```clojure
#clo
{:langs   [:h]
 :globals [["clock.c" :reads [elapsed]]
           ["meter.c" :reads [total] :writes [total]]]}

(defn tick: void | static inline []
  (set! total (clo/infix "+" total elapsed)))
```

Use unqualified names. Count writes through fields, pointers and macros.
Clo checks the clause’s shape. The host supplies the declarations and
storage. The clause emits no code and grants no access.

## Reader forms

[The reader](src/clo/reader.clj) handles tokens, source locations, ordinary collections
and conditional branches. It reads the module header first to find the outputs.
While reading a body, each `#?` or `#?@` branch temporarily switches to the
language named by its key.

Outside strings, a semicolon starts a comment that runs to the end of the
line. The reader skips comments, so they never appear in generated code.

Each language can add entries to its `:readers` map. A handler receives the
language map, the token or collected value, and the source location.
It returns a form for the existing compiler. See [C directives](langs/c.md#reader-forms)
and [Objective-C messages](langs/objc.md#reader-forms). A new delimiter
also needs recognition in the shared scanner and delimiter table.

[HTML](langs/html.md#tag-shorthand) uses `:readers :tokens` to keep an
attached ID in `div#main`. Its `:child-language` handler selects the CSS
or JavaScript reader for forms inside a style or script element.

The base reader recognizes ordinary integers, decimal fractions and
exponents. [C](langs/c.md#numeric-literals) registers `:number` for
suffixes and leading-dot decimals, and `:symbol` for [pointer shorthand](langs/c.md#pointer-shorthand).
Metal reuses the numeric handler. GLSL limits the suffixes it accepts.
Without a symbol handler, `*p` stays a
symbol and the language's identifier rules decide whether it is valid.

Declarations use native modifiers after `|` and language-specific
annotation forms such as `@...` and `#[...]`. The caret is an ordinary
operator in dialects that provide XOR; it no longer attaches metadata.
Languages reserve internal reader symbols and namespaces through `:reader-errors`
so source code cannot bypass the reader by spelling them directly.
Use `:reader-head-errors` to reject a form only in the current language
when its name is still a valid variable, as with `addr` in C.

## Module assembly

[syntax.clj](src/clo/syntax.clj) reads the body once per output.
`emit-forms` calls the dialect’s `:definition` handler in source order.
A handler can return text or a map with `:code` and the names it introduces
(`:globals` or `:function` with `:arity`). Later forms can use those names.
Metal allows overloads with `:overloads?`.

[output.clj](src/clo/output.clj) handles diagnostics and publication.
A dialect can wrap output with `:standalone` and recognize earlier output
with `:previous-output?`. [GLSL](langs/glsl.md#shader-preamble) keeps its
version above the banner. [Headers](langs/header.md) choose a guard or
`#pragma once`.

## How a declaration is compiled

Start with a function that takes an array and an index.

```clojure input
;; input
(defn sample-at: float [values: [(const float) 3], i: int]
  (get values i))
```

```c output
// output
float sample_at(const float values[3], int i) {
  return values[i];
}
```

Follow the function from its name to the module that contains it.

1. **Names and types.** `identifier` turns `sample-at` into `sample_at`.
   In [C-family types](langs/_c_types.md), `expand-type` and `array-type` interpret the type vector. `signature`
   checks the parameters and attaches their types to their names.
2. **Declarations.** `prototype` prints the function signature. For the
   first parameter, `array-declaration` puts `const float` before the name
   and `[3]` after it. Pointers to arrays and function pointers have their
   own rules for where the name belongs.
3. **Function body.** [C](langs/c.md#functions-and-scope) asks for a return
   value. The [shared handler](langs/_common.md) prints `(get values i)`
   as `values[i]`.

## Who asks for a statement?

In `choose`, the first `if` is a statement.
The last one supplies the result of the function.

```clojure input
;; input
(defn choose: int [x: int]
  (decl [y: int])
  (if (clo/infix ">" x 0)
    (set! y (clo/infix "*" x x))
    (set! y x))
  (if (clo/infix "<" y 0) (clo/prefix "-" y) y))
```

Here is the C output. The [checks](src/clo/check.clj) compare it with the source above.

```c output
// output
int choose(int x) {
  int y;
  if (x > 0) {
    y = (x * x);
  } else {
    y = x;
  }
  return ((y < 0) ? (-y) : y);
}
```

The parent chooses the handler. [C](langs/c.md) calls `statement` for
the first `if`. Its handler requests an expression for the condition
and statements for the two blocks. For the return value, C calls
`expr`. The [shared handler](langs/_common.md#conditions-and-operators)
requests three expressions and prints a ternary. Both handlers return
text directly to the [compiler](src/clo/compile.clj).

## Language boundaries

**Let the native language guide the syntax.** Start with a concrete native
example. Preserve the cues a programmer uses to recognize the construct,
even when another Clo target spells it differently. Share a spelling
when the languages agree on its meaning.

Keep the core limited to shared behavior. Emulating a feature everywhere
doesn't make it common. Each language opts in to helpers and handler
maps. Check inherited behavior before changing one. See the
[language rationale](LANGUAGE.md#philosophy).

Module storage and locals use `(decl [...])`. Fields and parameters use the
same vector grammar. Qualifiers retain their native spelling
and meaning. Clo places them according to the target grammar. For
example, Swift `let` prevents reassignment and JavaScript `let` allows
it. Authors can pair Swift `let` with Java `final` through `:subs` when
that equivalence fits a particular file.

The surrounding code determines scope. In C, `(decl [p: int* | const = src])`
emits `const int *p = src;`. To qualify the pointer itself, write
`(decl [p: (> int * const) = src])`. See [C declarations](langs/c.md#variables-literals-and-calls).

When a target uses the same spelling to take a value apart and put it
back together, use one emitter for both. For example, [JavaScript
patterns](langs/javascript.md#objects-and-destructuring) and literals
share one translation. Check binding restrictions separately. Clo
omits destructuring defaults so every pattern can also construct a value.

Reader forms are local to a language. In Objective-C, `#[obj :draw]` is a
message. In [C#](langs/csharp.md), `(defclass Data | #[Serializable])`
uses brackets for an attribute. Both can use the same bracket reader because
the active language supplies the interpretation. Within a reader conditional,
use the language of that branch. A plain vector retains its usual meaning.

**Keep standalone operators unambiguous.** The examples below assume the
suggested arithmetic rows are present in the module. When a language already accepts
a prefix inside a symbol, use that shorthand whenever possible. Reserve
`#` dispatch for operands that cannot use the shorthand. Register the
dispatch prefix in the dialect’s `:prefixes` map. In C,
`*p` and `#*(lookup id)` dereference pointers. In Python, `*args` and
`#*(items)` unpack iterables. In both, `(*(f) x)` and `(* (f) x)` multiply.
Whitespace before a delimiter should never change the operator’s meaning.

**Use special reader forms to group annotations with their target.**
Preserve the native marker, such as Swift's `@objc` or C# `#[In]`.
Where a prefix belongs to the next form, attach ordered metadata to
that form. For example, Swift's `@escaping` belongs to the function type
in `handler: @escaping (fn: Void [Int])`.

In Java, Kotlin, Swift and C#, put declaration annotations after `|`.
The enclosing declaration identifies the target. In
`(draw | @objc override [_ rect: NSRect] ...)`, `@objc` applies to
the method. Attaching it to `override` would lose it if a substitution
removed that word. Give each annotation its own position in the list
and store its payload as metadata so substitutions leave it intact.
Preserve the order of annotations and ordinary modifiers for the native
compiler to check. Reject declaration prefixes so a misplaced annotation
cannot silently disappear.

In C and its native dialects, `__declspec` and `__attribute__` already
look like calls. A list after `|` groups the name and arguments and
preserves its position among specifiers without a reader prefix.

Add a symbol to the [core vocabulary](langs/_common.md#core-vocabulary)
only when every language should reserve it. A language can implement a
form without adding its name to that set. See [reserved forms and native
names](LANGUAGE.md#reserved-forms-and-native-names).

[Shader forms](langs/_shader.md) select statements and declarations
for GLSL and Metal. Each language builds its own `:type-handlers` map from
[C-family type handlers](langs/_c_types.md#type-handlers). C combines
`value-types` and `pointer-types`. Both shaders select `value-types`.
The same parser checks the type in `(decl [p: int*])` and `(decl [p: int* = q])`.
Only languages that include the pointer handler can compile either form.

Pair examples only for code emitted by the matching implementation.
Keep rejection cases and checks across dialects in the
[compiler tests](src/clo/check.clj).

## Add a dialect

Review [Language boundaries](#language-boundaries) when choosing which handlers to reuse.

Start with a concrete example like [Metal aggregates](langs/metal.md#aggregates).
The first word on a fence selects syntax highlighting. The rest tells
[the example reader](src/clo/spec.clj) how to use it.

| Fence | Meaning |
| --- | --- |
| `clojure input` | Compile a complete fragment, including declarations. |
| `clojure input expression` | Print one form as a value. |
| `clojure input statement` | Print one form as a statement. |
| `cpp output` | Compare the preceding input with this text. Use the target language for highlighting. |

Put [substitution suggestions](#substitution-rows) immediately after the table of contents.
Use plain `clojure` fences with separate maps for symbols and
calls so each map can align independently. Show each replacement as it
would appear inside one column, without the surrounding row vector.

For translation pairs, repeat the role and context on the first line
so they stay visible in rendered Markdown. Use `;; input`,
`;; input expression` or `;; input statement`.
Mark output with the target’s comment syntax,
such as `// output` or `<!-- output -->`. The tests
check that each comment matches its fence and omit it from the comparison.

Use matching backtick fences at the start of a line. Untagged examples
are ignored. The tests compare each input’s translation with the paired
output, ignoring trailing newlines. When two pairs follow one another
without a heading or prose between them, separate them with `---` on
its own line with a blank line on each side.

Copy a dialect’s `.clj` and `.md` files. Give them the same base name and
pass the `.clj` path to the CLI. Choose an `:id` for reader conditionals.
For module output, register the base name in `language-names` in
[compile.clj](src/clo/compile.clj) for module output. An `:aliases`
vector gives the same dialect additional output IDs. Prefix shared
helper filenames with `_` and load them before their users.

For a document dialect, see [HTML](langs/html.md) for `:fragment` and
module handlers. For a programming language, start with `:module`,
`:expressions` and `:statements`. Reuse the common maps with
`assoc` or `merge`. For example, a dialect can add null coalescing with one entry.

```clojure
:expressions (assoc common/expressions '?? (common/binary "??"))
```

Ordinary calls need no entry. The author chooses library names in source,
as in `(sqrt (#?(:c fmax :swift max) x 0.0))`. The host supplies the imports.

## Checks

Run `bb toc` after editing dialect headings. Run `bb check` to compare
Markdown examples, test diagnostics and module generation, and compile
and execute representative programs. The full suite uses the macOS
toolchain, a JDK and the [script interpreters](src/clo/checks/scripts.clj).
The [Swift tests](src/clo/checks/swift.clj) exercise AppKit and SwiftUI.
Keep fixtures local so the checks run from a standalone checkout.
