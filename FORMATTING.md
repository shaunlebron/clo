# Formatting

## Clojure dialects

List one namespace per line in both `:require` clauses and standalone
`(require ...)` forms. This applies to all Clojure dialects in this repo,
including Babashka and ClojureScript via Squint.

```clojure
(ns clo.generate
  (:require [babashka.fs :as fs]
            [clojure.string :as str]))

(require '[clo.compile :as compile]
         '[clo.compiler :as compiler])
```

## Parinfer invariants

Format Clojure dialects and Clo forms according to
[Parinfer's invariants](https://shaunlebron.github.io/parinfer/#the-rules).
Indentation and delimiters must describe the same nesting: running Indent
Mode should preserve the form's structure, and Paren Mode should preserve
its indentation. Balanced delimiters alone are not enough.

- Indent a continuation inside its containing form. Do not indent it past
  an opening delimiter unless it belongs inside that delimiter.
- When a containing form closes, dedent the following line far enough to
  show that it is outside that form. Align sibling forms consistently.
- Keep closing delimiters in the preceding line's paren trail, before any
  trailing comment. Do not put closing delimiters on a line of their own.
- Preserve intentional indentation inside multiline strings; their contents
  are not code indentation.

```clojure
(when ready
  (draw (position x y)
        color)
  (present))
```

## Clo file headers

In a `#clo` header, write `:langs`, `:subs`, `:globals`, then `:opts`. Omit
unused keys. Without substitutions, use ordinary map formatting.

```clojure
#clo {:langs [:glsl :metal]}

#clo
{:langs [:swift :java]
 :opts  {:swift {:auto-arg-labels? false}}}
```

With substitutions, put `#clo` on its own line. Use `:langs` as the
table header. Align each language keyword with the first character of its
replacements. Start each replacement vector on the same line as its key
and align the opening brackets. Write each replacement as one form in
the language above its column. Keep the delimiters of a compound type
or literal inside the row vector, as in `strings [[String] <List String>]`.
See [the module examples](DESIGN.md#compile-a-module-or-project).

Prefer putting the widest substitution column last so a long replacement
doesn't add padding to every row. When widths are similar, keep the same
language order across related files. If you reorder `:langs`, move the
corresponding columns in every row, including empty ones.

Choose substitution names by what they tell the reader. The `:langs`
header already identifies the targets.

- Use bare symbols for basic vocabulary such as `bool`, `defprotocol`,
  `const`, `var` and `let`. A symbol matches throughout the file, including
  local names. Qualify it if another use needs a different meaning.
- In the language guides, use unqualified calls for `clojure.core` names
  such as `(count xs)` and `str/` for `clojure.string` names such as
  `(str/ends-with? s suffix)`. Group other operations by purpose, as in
  `io/println` and `obj/new`. Always qualify keyword keys.
- Reserve language namespaces for target-specific forms such as
  `swift/prop` and `java/ref`. Avoid naming a substitution after the
  language pair.

When using a namespace, repeat it on each key.
Each row then reads on its own, and searching for a qualified name finds
both its definition and its uses. LLMs make the repetition cheap to
maintain, so we favor readability over saving a few keystrokes.

```clojure
#clo
{:langs [             :swift      :java]
 :subs  {bool        [Bool        boolean]
         defprotocol [defprotocol definterface]
         const       [,           final]
         var         [var,        ]
         let         [let,        ]}
 :opts  {:swift {:auto-arg-labels? false}}}
```

Use a comma to leave a column empty. Keep the remaining replacements
under their language headings. Use the same alignment for call patterns.

```clojure
#clo
{:langs [                      :swift                :java]
 :subs  {bool                 [Bool                  boolean]
         (str/= a b)          [(== a b)              (call a .equals b)]
         (str/ends-with? s x) [(call s .hasSuffix x) (call s .endsWith x)]}
```

Use native literal spellings in single-target modules, such as `null` in
Kotlin or `None`, `True` and `False` in Python. Use literal `:subs` when a
shared module needs one source spelling for different native literals.
Explicit rows keep translations visible; native spellings need no legend.

## Generated code

Use two spaces per indentation level in every target language. The shared
`common/indent-unit` sets the indentation for generated blocks.

When sibling forms print on separate lines, preserve the exact number of
blank lines between them, including zero. This applies at the top level
and inside blocks, member lists and conditional directives. A single form
may expand to several lines. Leave blank lines free of indentation.

## Clo section headers

Use section headers in long Clo files to group related definitions.
Put a short sentence-case title on its own `;; ` line between two
80-character dividers. Each divider starts with `;;` followed immediately
by 78 em dashes. Leave a blank line above and below the three-line block.

```clojure
;;——————————————————————————————————————————————————————————————————————————————
;; Keyboard springs
;;——————————————————————————————————————————————————————————————————————————————
```

Maintain the sections as you edit. Add a heading when a new group emerges,
rename or split a section when its purpose changes, and merge or remove
sections that no longer help navigation. Keep explanatory `;;` comments
with the definitions they describe. Short, single-purpose files can go
without headings.

## Clo conditionals

Native arithmetic and comparison calls come from the language guide's
operator declaration. Portable aliases require explicit module rows.

Prefer native operator calls. Use operator `:subs` when a shared module
needs one source form for different native spellings across its languages.
Do not add operator aliases to a single-target module just to resemble
Clojure. Suggested aliases in the language guides are options, not defaults.
Before sharing a form, check its return value, evaluation behavior and
whether each target permits it in a value or statement position.

Use `if` for two alternatives. Prefer `cond` for a chain of alternatives
that would otherwise nest an `if` in the next else branch. Keep an inner
decision inside its branch when it depends on that branch's setup.
Follow Parinfer indentation. A test and its result are siblings. Put
short pairs on one line each. If a result starts on its own line, align
it with its test and separate pairs with blank lines. Finish a value
with `:else`.

```clojure
(cond
  (< x 0) -1
  (> x 0) 1
  :else 0)

(cond
  (visible? face)
  (draw-face face)

  :else
  (draw-background))
```

## Clo native math

Put `##(include :<> "math.h")` at file scope in the native module or
its host. Spell native functions at the intended precision, as in `(fabsf pitch)`
and `(fminf a b)`. Use `min` and `max` in shared C/GLSL math or when
the native host provides those names.

## Clo preprocessor directives

Preserve `#import` versus `#include` and the original header search order. Use `:<>` for angle
brackets and a bare string for quoted includes.

In a shader, use `##(_include "adapter.metal")` for project-expanded
source. Keep `##(include :<> "metal_stdlib")` for the native compiler.

Keep `##` against the opening parenthesis. Indent the body two spaces
from the opening `(`, including nested directives.

```clojure
##(import :<> "Metal/Metal.h")
##(include :<> "stddef.h")
##(include "camera.h" :refer [render])

##(when PLAY
    ##(when DEBUG (log-frame))
    (render camera))
```

## Clo Objective-C messages

Keep `#[` together. For a selector, start with a keyword and use `_` for
each argument, as in `#[:count]` and `#[:setValue _ :forKey _]`.

For a send, put the receiver first, then a keyword for every method
component. A lone keyword after the receiver sends a zero-argument message. Keep each
label with its argument. For long messages, break after the receiver
and indent the labels two spaces from the opening `[` (three from `#`).
The labels start one column to the right of the receiver.

```clojure
#[enc :endEncoding]
#[enc :setFragmentTexture detail :atIndex 6]
#[compute
   :dispatchThreads (MTLSizeMake width height 1)
   :threadsPerThreadgroup (MTLSizeMake 16 16 1)]
```

## Clo Objective-C classes

Use `objc/deftype` when the fields and methods can stay together. Split
the interface and implementation when an intervening declaration needs
the fields. Indent methods two spaces, leave a blank line between them,
and use symbols for definitions, as in `(count: NSUInteger [] ...)`.
Keep selector keywords for sends and selector literals.

## Clo globals

In a `:globals` clause, start each defining filename on its own line.
For a file with both `:reads` and `:writes`, align the keys under the filename
when wrapping. See the [header example](DESIGN.md#embedding-functions-in-a-native-host).

## Attributes and modifiers

Use native declaration modifiers and annotations. The caret is an
operator where supported, not a metadata prefix.

In Kotlin, Java, Swift and C#, keep the name first in a declaration
vector. Put declaration annotations after `|` in native order, as in
`[socket: Socket? | @Volatile private var = null]` or
`[count: int | #[Obsolete] private static]`. Swift and C# require
declaration attributes before ordinary modifiers.

When an annotation applies to just one name, give that name its own
declaration group. In Swift, keep type attributes on their types and
group a modifier with its argument, as in `count: Int | (private set) var = 0`.

```clojure
(defclass Canvas | @MainActor : NSView []
  (draw | @objc override [_ rect: NSRect] (super.draw rect)))

(defn ready: Bool | @(available iOS 17.0 *) @discardableResult [] true)
```

In native C-family declarations, write attribute calls directly after
the pipe, as in `(decl size: Count | (__declspec dllimport) [])` or
`(defn marker: void | (__attribute__ used noinline) static [] ...)`.
Pass one literal string to `__asm__`. Preserve intentional indentation
inside multiline strings.

In Metal, place binding attributes after the complete parameter or field
type, as in `cube: <texturecube float> #[(texture 0)]`.

Write Swift tuple types as `(Int, String)`. Write a closure parameter as
`handler: @escaping @Sendable (fn: Void [Int])`. Leave argument labels
before the parameter name. Put a Swift default value after the type,
as in `failed: Bool = false`.

## Clo syntax vectors

For module storage and locals, give `decl` one nonempty vector, even for
a single name. Write `(decl [x y: int])` for names sharing a type. Fields and
parameters use the same vector syntax inside their enclosing forms.

Use `decl` for bodyless function signatures, including Kotlin
`(decl reset | expect [])` and Java `(decl reset: void | native [])`.
Keep `defn` for implementations, even empty ones such as
`(defn reset | actual [])`. In classes, omit the `defn` head as usual.

In C, `(decl [count: int])` declares storage. A parameter vector after
the result type and modifiers marks a prototype, as in
`(decl read-count: int | extern [])`. Keep `[]` for zero parameters.
An equals sign introduces an initializer, even when the value is a vector.

Attach the colon to the last name
when a type is present. Introduce native modifiers with one `|` after
the type, or after the names if the type is inferred. Separate modifiers
with spaces. Omit the pipe when there are no modifiers. Keep the initializer last.
Write `(decl [x: int | static = 1])`, `(decl [x | let = 1])` or
`(decl [x = 1])` where the target allows it.
Use `=` before an initializer and commas between
groups. Each group starts fresh. In Python, `(decl [[x y] = pair])` unpacks
one value. In this Swift example, only `x` is mutable.

```clojure
(decl [x | var = 1,
       y | let = 2])
```

Choose binding keywords explicitly in each `decl` group: Swift `let` or
`var`, Kotlin `val` or `var`, JavaScript `const`, `let` or `var`, and Lua
`local` or `global`. Clo does not supply these modifiers. Languages with
ordinary unqualified storage, such as C and Java, need no invented
mutability modifier. Type inference remains separate from this choice.

Swift stored fields also require explicit `let` or `var`. In Swift
conditions, use `:decl [name | let = source]` for optional bindings and
`:case [pattern | let = source]` for pattern matching. A conditional
`:decl` may omit `=` to unwrap the existing name. Pattern vectors in
`match` and `doseq :case` carry their binding modifier after `|`; ordinary
`doseq` bindings keep `[name sequence]` because a sequence is not an
initializer.

Keep field and parameter vectors. Write `[a b c: float]` or
`[a b c: float | private]`. The same order applies to methods and
functions, as in `(render: void | public override [x: int] ...)`
and `(defn square: int | static inline [x: int] (* x x))`.

Start the parameter vector on the signature line of a function, method
or closure. Fit as many complete groups as practical on each line.
Wrap after a comma and align continuations under the first parameter.
Keep names that share a type together. Start the body immediately after
the signature, without a blank line, even when the parameters wrap.

Commas inside a nested type, pattern or default value do not start a
new parameter group.

```clojure
(defn square: float [x: float]
  (decl [result: float = (* x x)])
  result)

(defn sample-channel: float | static [pixels: (> float const *), row stride column: int,
                                      channel channels: int]
  (decl [offset: int = (+ (* row stride) (* column channels) channel)])
  (get pixels offset))
```

Combine adjacent storage declarations in the same scope into one `decl`
vector. Put each comma-separated group on its own line, aligned with the
first name. Keep the original order so later initializers can use earlier
names. Preserve comments and intentional blank lines as group boundaries.
Keep declarations separate when combining them would change the output,
for example by extending an attribute to another name.

Group consecutive uninitialized names when they share a type, qualifiers
and a common purpose. Give each name with an initializer, default, argument
label or individual attribute its own group.

```clojure
(decl [width height: int | static,
       retryCount: int | static])

(defn square-offset: int [x: int]
  (decl [offset: int = (+ x 1),
         square: int = (* offset offset)])
  square)
```

Separate declaration groups with exactly one comma, even across lines.
Each untyped parameter is a group, as in `[x, y]`. Names that share a
type stay together, as in `[x y: Int, :by z: Int]`. A default belongs
to one name. Write `[x: Int, y: Int = 0]` to default only `y`.
Destructuring patterns keep their own syntax inside each group.

Put the comma after the complete declaration. Include the initializer
or default before the comma, as in `[n: Int = 1, ready: Bool = false]`.
Put the result type after the function name, as in `(defn square: Int [x: Int = 2] (* x x))`.
Swift closures and function types put the result on `fn`, as in `(fn: Bool [Int])`.
Separate a typed loop index from its bound with a comma.

```clojure
(defn visit-all: void [values: [(const float) 3], count: int]
  (dotimes [i: int, count]
    (visit (get values i))))
```

Omit the comma before `]` in declaration lists. In a call, separate the
function name and first argument with whitespace only. Commas usually
count as whitespace. Use them deliberately in these contexts.

- Separate declaration groups as in `[x y: int, z: int = 1]`.
- Separate captures as in `[=, &total]` or `[self | weak, title]`. Put the
  capture vector before the parameters in `fnc`. Omit the trailing comma.
- Commas between initializer elements are optional. Both `[x y]` and
  `[x, y]` supply two expressions. See [braced initialization](LANGUAGE.md#braced-initialization).
- Write Python subscripts as `#[:, (inc i)]` or `#[i,]`.
- Write Swift and Python tuples and Lua value lists as `(x, y)`.
  Use `(return x, y)` for an explicit Python or Lua return.
- Separate labels sharing a switch arm as in `(case n 1, 2 (run))`.
- Keep C# array rank commas together, as in `[float,,]`.
- Space JavaScript holes as in `[1, , 3]` and `[x, , z]`.

## Clo type markers

Introduce the type DSL with `:`. Attach it to a parameter,
field, function or alias name. Keep it separate in casts, bridges and initializers, as in
`(cast x : float)` and `(init [x, y, z] : Position)`. Once inside a type,
write nested constructors and arguments without repeating the marker.
Keep the colon on `fn:` even inside a callback type, as in `(* (fn: int [float]))`.
Put a function’s return type after its name, before modifiers, other options
and the parameter vector. Anonymous blocks and lambdas put it after the form
name, as in `(fn: void [] ...)`. Keep `[]` for zero parameters.
In Objective-C++ and headers, use `(objc/block : void [] ...)` for a block
and `fn` or `fnc` for a C++ lambda. See [explicit closure captures](LANGUAGE.md#explicit-closure-captures).
Record exceptions and when to revisit them
in the [design notes](LANGUAGE.md#type-markers).

Prefer the structured type DSL when it already expresses a type clearly.
Use a quoted native spelling for target-specific qualifiers, as in
`(decl [uv: "in vec2"])`. Keep dimensions in the array vector, as in
`(decl [colors: ["uniform vec4" 8]])`.

Use `bool` directly for native Boolean values, including callback signatures
and pointers. Write `int` when the host requires an integer flag.

## Clo expression threading

In a multiline `clo/->` form, align each step with the first expression after
`clo/->`. Keep nested arguments indented relative to their own step.

```clojure
(clo/-> (field.getText)
        (call .toString)
        (call .trim))
```

## Clo type threading

Prefer `>` whenever it reduces the nesting depth of a type. Read from the
base type outward. Put each constructor after the type it wraps. Combine
adjacent pointer layers in one step. A vector step supplies array dimensions.

| Prefer | Equivalent nested type |
| --- | --- |
| `(> float const *)` | `(* (const float))` |
| `(> View struct *)` | `(* (struct View))` |
| `(> Frame const &)` | `(& (const Frame))` |
| `(> char const ***)` | `(*** (const char))` |
| `(> char const * [7])` | `[(* (const char)) 7]` |
| `(> float const [2] *)` | `(* [(const float) 2])` |

Use `View*` for `View *` and `(> View struct *)` for `struct View *`.
Use `typedef` only when declaring an alias.

Use `<Name Arg ...>` for explicit generic arguments, including nested types
such as `<std::vector <Box int>>`.

When nesting depth is equal, use the shorter spelling. Attach pointer
and reference suffixes to type names, including nested names such as
`[float* 2]` and `(* (fn: void* [char**]))`. Keep later steps of a type
thread explicit, as in `(> float* const [2])`.
Apply the same rules to casts, callbacks and template arguments.
Keep the comma after the entire annotation, as in `[p: (> char const *), n: int]`.

## Clo array types

Prefer one vector with dimensions in C order. Write `[float 4 2]` for
four rows of two floats. The nested spelling `[[float 2] 4]` is equivalent.
Keep initializers nested by row. Use `(* [float 2])` for a pointer to a
row and `[float* 2]` for a pair of pointers.

## Clo pointer expressions

Prefer `*p` and `&value` for names and member paths, including `(set! *out value)`
and `&view->frame`. Write `**slot` for a second indirection.
Use `#*(lookup id)` or `#&(get rows i)` for a compound operand.

## Clo member access

Prefer direct member access when the whole chain fits in one symbol.
Use `.` for a value and `->` for a pointer, including on assignment.

| Prefer | Avoid |
| --- | --- |
| `point.x` | `(get point .x)` |
| `cam->position.x` | `(get-in cam [->position .x])` |
| `a.b->c` | `(get-in a [.b ->c])` |
| `(set! a.b->c v)` | `(set-in! a [.b ->c] v)` |
| `(options.complete mask)` | `(call options .complete mask)` |
| `(cam->update dt)` | `(call cam ->update dt)` |

For a computed receiver, use `(call (fetch id) .complete mask)`. In a
`clo/->` chain, use `call` to invoke a method and `get` to read a field.

| Clo | Output |
| --- | --- |
| `(clo/-> (source) (call .read) (call .take 2))` | `source().read().take(2)` |
| `(clo/-> (source) (get .read) (call .take 2))` | `source().read.take(2)` |

In Swift and C#, prefer `obj?.foo` to `(get obj ?.foo)` and `(obj?.foo x)`
to `(call obj ?.foo x)`. For a computed receiver, use `(get (fetch) ?.foo)`
or `(call (fetch) ?.foo x)`. Use `get-in` and `call-in` when an index breaks
the chain. For example, `(call-in app.rows [i ?.cell.refresh] x)` emits
`app.rows[i]?.cell.refresh(x)`. Only the final selector is called.

In the C family, use selectors for indices and computed receivers. Keep
the direct prefix when possible, as in `(get cam->points i)` or
`(get-in cam->points [i .x])`. Use `(get (fetch state) ->progress)` to read
a field and `(call (fetch state) ->update dt)` to invoke a member.

For indexed callbacks in the C family, use `(call handlers i x)` for one index and
`(call-in handlers [i .update] dt)` for a path. Put the arguments after
the selector or path. These targets reject `((get handlers i) x)`.
