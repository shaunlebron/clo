# What should a declaration tell the reader?

**Current trial.** Use [`decl`](FORMATTING.md#clo-syntax-vectors)
for module storage, locals and forward declarations. Clo shares punctuation and grouping.
Qualifiers keep their native meaning. Each file can define its own
equivalences with `:subs`. See [Language boundaries](DESIGN.md#language-boundaries).

When migrating C pointers, replace the old `(const p: int* src)` with
`(decl [p: (> int * const) = src])` to keep the pointer fixed. Using
`(decl [p: int* | const = src])` would qualify the integer instead.

## Declaration trial

**Why require native binding keywords?** We share a declaration grammar,
not a default mutability guarantee. `decl` announces a binding, the vector
puts its name first, and the pipe introduces its native modifiers. This
makes the name recognizable before types and modifiers obscure it. The
extra `let`, `val` or `local` is the cost of making that native choice
visible. Require it where the language needs a binding keyword; do not
invent a modifier for ordinary C or Java storage. Shared modules can use
explicit substitution rows for corresponding native keywords.

The [proposed amendment](LANGUAGE.md#philosophy) grew out of two
different problems. We wanted to recognize a declaration quickly, and
we wanted to share some Swift and Java code. The first problem has a
solution that also helps someone writing for just one language.

**Why try `decl`?** A function can start with two consecutive vectors
when the first statement introduces a local. The parameter vector and
the local can each contain a type and a default or initial value. The
signature can also wrap across lines. Prefixing a local with `decl`
makes it recognizable even when the signature is out of view.

**Why keep the brackets?** Adding a second group to `(decl [x: int])`
only requires a comma and the new group. The first binding stays in
place. The vector uses the same grammar as fields and parameters.
It also recalls Clojure’s `let`, with one important difference. The
form ends after the vector. Subsequent statements use the names in
the surrounding scope. A function declaration starts with its name,
just like a definition, and reserves its vector for parameters.

```clojure
(decl sample: int | extern [i: int])
(defn twice: int [i: int]
  (decl [value: int = (sample i)])
  (* value 2))
```

The same word replaces `declare` for C prototypes and C# partial method
declarations. An equals sign makes an initializer easy to spot. Its
absence alone cannot identify a forward declaration. Compare C storage
`(decl [count: int])`, an external declaration `(decl [count: int | extern])`
and a prototype `(decl count: int [])`. The parameter vector distinguishes
the function. The native modifiers still determine linkage.

**Why we tried bare vectors again.** Fields, parameters, module storage and
locals can now use the same order. The pipe makes a qualified declaration
easier to spot, so we tried the shorter spelling again in real files.

```clojure
[count: int | static = 0]
[active | let = (= count 1)]
[[x y] = pair]
```

The hard case for a reader is an unqualified, inferred binding such as
`[x = 1]`. Compare it with a returned array such as `[x 1]`. Only a
direct type marker, pipe or equals sign signals a declaration in a
statement or module position. A nested comparison in `[(= a b)]` is
an array element. If declarations still blend into data, consider
`.[x = 1]` as a visible cue. The dot may suggest member access.
That trial left the prefix out.

**Why we tried `(def ...)` previously.** Bare vectors reused the shape of fields and
parameters, but at module scope we had to scan inside a vector to tell a
declaration from data. `#def [x: int = 1]` would restore a visible cue
and save the extra parentheses of `(def [x: int = 1])`. The familiar
`(def x: int = 1)` needs only one pair of delimiters and keeps the
name beside `def`, just as it is beside `defn`. Fields and parameters
already have that context. Their vectors stay in place.

**Why put modifiers after the type and before the initializer?** After a
day of weighing the three orders, we picked the middle order as the best
balance to try in real files. This is a judgment call. Revisit it after
reading whole classes and editing declarations with long initializers.

```clojure
[count :private :var : Int = 0]
[count: Int :private :var = 0]
[count: Int = 0 :private :var]
```

These were the three keyword spellings we compared. The first puts visibility early but splits `count: Int`. The last keeps
the initializer beside the type but can hide mutability below a multiline
closure. The middle keeps the name and type together and lets a reader
see whether the field can change before reading the value.

**Current trial — one pipe before the modifiers.** We kept the middle
order and changed the punctuation to make the type colon stand out.

```clojure
[count: Int | private var = 0]
(render: void | public override [x: int] ...)
(Counter | public [n: int] ...)
```

A colon introduces one type, a pipe starts the native modifiers and
`=` starts the value. Each marker can be left out independently.
An inheritance list still follows the class modifiers. A C macro can
supply a type in `(decl [x: MACRO = 1])` or modify the declaration in
`(decl [x | MACRO = 1])`. Clo can distinguish the roles without a
dictionary of project macros.

Unlike joining the words into one token, separate symbols keep each
modifier available to reader conditionals and `:subs`. For instance,
`[count: int | var = 0]` can use `var [var, ]` for Swift and Java.
An empty column leaves the Java field unqualified. The tradeoff shows
up with a single modifier on an inferred binding. Compare `[x | let = 1]`
with the earlier `[x :let = 1]` when reviewing real files.

Commas still separate groups. In `[x: Int, :by y: Int]` the Swift label
belongs to `y`. Rejecting defaults on shared groups avoids guessing whether
a value applies to every name or just the last one.

**What we kept.** An equals sign introduces an initializer or parameter
default. Adding a type to `(decl [x = 1])` gives `(decl [x: int = 1])`. A later
write uses `set!`. In Python, `(decl [x = 1])` and `(set! x 1)` both emit
`x = 1`. The declaration records intent and creates no new scope.

**Why we backed out `:=`.** Jai inspired the idea of keeping a colon in
every declaration, even when the type is inferred. We tried going further
and using the same marker for every initializer and parameter default.

```clojure
[flag: bool = (= a b)]
[flag: bool := (= a b)]
```

The second line made it easier to distinguish initialization from equality.
Across whole files, though, the extra colon competed with type annotations
and qualifiers, especially in groups like `[:private :var n: Int := 0]`.
The cost showed up on every typed initializer. The benefit was clearest
in the occasional initializer that starts with an equality test. We kept
the single equals sign. Parentheses already mark the equality call.

**Why stop at punctuation?** A shared `const` would need to say what is
fixed. A C pointer and its pointee can be qualified independently.
Swift `let` and Java `final` can correspond for a particular local, but
that gives us no general rule for JavaScript `let` or C# compile-time
constants. Keep that choice in the file. A comma starts a fresh group
so a qualifier cannot silently change the next binding. Multiple names
can share a type without an initializer. Requiring a separate initializer
for each avoids guessing how many times a call should run.

---

The remaining sections preserve the earlier discussion and its original
examples, including spellings superseded by this trial.

## Could the vector itself introduce a declaration?

Clojure readers already look inside a `defn` vector for parameters and a
`let` vector for local bindings. Clo uses the same visual cue for
`defclass` fields. In each case the enclosing form tells us what the
vector means. Could a type colon give us enough context to recognize a
declaration on its own?

Here is a proposed C example with a module variable, parameters and a local.

```clojure
[:static attempts: int = 0]

(defn next-attempt: int [step: int]
  [previous: int = attempts]
  (set! attempts (+ previous step))
  attempts)
```

The vector groups the names, the colon introduces the type, and `=`
introduces an initializer. Placement supplies the scope. Each dialect
could keep its native qualifiers. A shared file could use `:subs` to
pair Swift’s `:let` with Java’s `:final` where the author wants that
equivalence. The same spelling could work for a field and a local.

```clojure
(defclass Counter
  [:sj/var count: int = 0]

  (advance: void []
    [:sj/const previous: int = count]
    (set! count (+ previous 1))))
```

Before deciding, try this on a complete function and a class in each
target. In particular, check these cases.

- Can an inferred binding such as `[:let x = 10]` be distinguished from
  a vector literal? What about `[x = 10]` in a function’s return position?
- Should `[x y: float]` and `[x: int = 1, y: int = 2]` work outside
  parameter and field lists? Can the second initializer refer to the first?
- When a declaration moves between scopes, is the change in storage
  lifetime obvious enough without a separate `def` marker?
- Can a reader tell which C pointer layer is constant, and whether a C#
  field is `:readonly` or `:const`, without consulting the compiler?

## A snapshot of a connection

Suppose a connection records its current attempt ID before closing a socket.
The ID on the connection can change. The local copy should keep its original
value so a late callback can tell which attempt it belongs to.

| Target | Clo today | Native declaration |
| --- | --- | --- |
| Swift | `(let was: int id)` | `let was: Int = id` |
| Java | `(var :final was: int id)` | `final int was = id;` |

A shared substitution like `let [let var]` reads well but loses a
guarantee. A later `(set! was nextId)` would fail in Swift and compile in
Java. The tests could agree for years without exposing the difference.
The question is what a reader should be able to infer just by looking at
the declaration.

## Two reasons to choose a spelling

Clo’s [design philosophy](LANGUAGE.md#philosophy) values both native
fluency and a familiar vocabulary across languages. Here those goals pull
in different directions.

Clo already has a precedent in C. Inside a function, `(var x: int)`
emits `int x;`. The type introduces the variable in C. Clo supplies
`var` to make the declaration easy to recognize before the reader reaches
the type. A thin translation can preserve the native declaration even
when the introductory word exists only in Clo.

By the same reasoning, `const` could tell the reader that the local cannot
be reassigned after initialization. Each target would have to enforce
that promise directly. It says nothing about whether the objects reachable
through the binding can change.

Following Swift’s `let` makes the generated code easy to predict. Following
JavaScript’s `let` does too. Yet a reader moving between those two files
has to reverse their answer to “Can this name be assigned again?”

A shared form could answer that question consistently, much as `when`
tells the reader when a body runs. It would also give the reader one more
translation to learn. The case for sharing depends on how precisely we can
state the guarantee and how directly each target can express it.

## What stays constant?

Consider a local named `connection`. Replacing it with another connection
and closing the socket through the existing connection are different
operations.

- Java’s `final` and JavaScript’s `const` prevent reassignment. An object
  reached through the reference can still change.
- Swift’s `let` behaves similarly for a class instance. For a struct it
  also prevents changing a stored property or calling a mutating method
  on the bound value. Changing a class into a struct can therefore change
  which operations compile even if the local declaration stays the same.
- C can qualify the pointer and its target independently.

| Clo local today | Emitted C | Assign to `p`? | Assign through `*p`? |
| --- | --- | --- | --- |
| `(var p: int* src)` | `int *p = src;` | Yes | Yes |
| `(const p: int* src)` | `int *const p = src;` | No | Yes |
| `(var p: (> int const *) src)` | `const int *p = src;` | Yes | No |
| `(const p: (> int const *) src)` | `const int *const p = src;` | No | No |

In the third row another writable pointer may still change the integer.
Even the phrase “constant value” needs care. A compiler that simply puts
`const` before a C type can qualify the wrong thing for a binding rule.
The placement of type qualifiers carries information worth preserving.

## How declarations and the C type DSL fit together

The [type thread](langs/_c_types.md) builds a type from left to right.
In `(> int const *)`, the qualifier applies to the integer before the
pointer exists. In `(> int * const)`, it applies to the pointer. The
[local declaration](langs/c.md) already applies `const` to the completed
type. That gives us all four rows above without inventing any new syntax.

**Proposed rule.** A declaration says whether the binding can be
reassigned. The type expression can qualify each layer below it. Keep
the full type DSL available where a type stands on its own, such as in
a typedef or a function signature.

Two current behaviors complicate that rule.

### A mutable declaration can hide a constant binding

Today `(var p: (> int * const) src)` emits `int *const p = src;`. A reader
who stops at `var` gets the wrong answer about whether `p` can change.

If we adopt the rule, reject an explicit `var` when the outermost type
is visibly const-qualified. Suggest `(const p: int* src)` in this example.
Keep `(var p: (> int const *) src)` valid because only the integer is
qualified. A second outer `const` on a `const` declaration is redundant
and can be normalized to one qualifier.

Limit this check to information Clo has. A typedef from a native
header can hide a qualifier. Arrays also need their own explanation.
C arrays cannot be assigned as a whole, and Clo applies `const` to
their elements. For arrays, `var` cannot promise whole-array assignment.

### Local and module const qualify different layers

Today `(const p: int* src)` fixes the pointer, but
`(def :const p: int* NULL)` emits `const int *p = NULL;` and leaves the
pointer writable. The [module emitter](langs/c.clj) prints a specifier
before the type. Combining that specifier with `(> int const *)` even
produces `const const int *p`.

Have module `:const` apply the same outer qualification as local `const`.
Keep linkage and storage modifiers such as `:extern` and `:static`
independent. **Migrate existing pointer declarations before changing
the emitter.** A mechanical change to the emitter alone reverses which
writes the native compiler allows.

| Intent | Proposed module declaration | C |
| --- | --- | --- |
| Preserve the old pointer-to-const behavior | `(def p: (> int const *) NULL)` | `const int *p = NULL;` |
| Fix the pointer alone | `(def :const p: int* NULL)` | `int *const p = NULL;` |
| Qualify both layers | `(def :const p: (> int const *) NULL)` | `const int *const p = NULL;` |

## What does an unqualified declaration mean?

The current trial uses `decl` for both module storage and local bindings.
The enclosing form supplies the scope. Moving a binding can change when
it initializes, how long it lives and who shares it.

| Target | Local `(decl [x = 1])` | Explicit alternative |
| --- | --- | --- |
| C | `int x = 1;` | `(decl [x: int \| const = 1])` |
| Swift | `let x = 1` | `(decl [x \| var = 1])` |
| Java | `var x = 1;` | `(decl [x \| final = 1])` |
| C# | `var x = 1;` | `(decl [x: int \| const = 1])` |
| Lua | `local x = 1` | `(decl [x \| const = 1])` |
| Python | `x = 1` | `(decl [x: int = 1])` adds an annotation |
| JavaScript | Requires a binding keyword | `(decl [x \| let = 1])` or `(decl [x \| const = 1])` |

**Open question.** Should every language supply a default? A fixed default
per language keeps short declarations readable. A file option would make
a reader consult the header to understand even a local. JavaScript is a
useful test. Defaulting to `const` would require an explicit `| let` for
an uninitialized binding. Defaulting to `let` would make initialized
bindings mutable. Avoid silently switching modes based on the initializer.

For shared Swift and Java code, a bare binding already differs in whether
it permits reassignment. Use an explicit substitution when that distinction
matters. Fields have separate rules for ownership and visibility.

## Choosing between const and final

For a shared Swift and Java local, **`const` is the stronger candidate**.
It pairs naturally with `var`, and Clo already uses it for declarations
in several dialects. The proposed `(const was: int id)` would produce the
two native declarations above. Its narrow promise would be that after
initialization the local cannot be reassigned.

`final` also has precedent. Java and Dart both use it for single-assignment
variables. But Swift already uses `final` on classes and members to restrict
inheritance and overriding, as do Java and C++ in similar contexts. A Swift
reader would have little reason to predict that a local `final` means `let`.

`const` has its own cost. C# requires a compile-time constant for a
`const` local. A snapshot of a live connection ID would fail that test.
And in JavaScript choosing between `var` and `let` also selects different
scope rules. A single mutability switch cannot express all those choices.

## Proposed JavaScript mapping

If Clo adopts the shared local forms, use block-scoped JavaScript
declarations for both. Stop emitting JavaScript `var` for locals.

| Clo | JavaScript today | Proposed JavaScript |
| --- | --- | --- |
| `(var x 1)` | `var x = 1;` | `let x = 1;` |
| `(const x 1)` | `const x = 1;` | `const x = 1;` |

Before migrating existing files, check for reads before declaration,
repeated declarations, uses outside the declaring block and closures
that capture loop variables. Decide separately whether to retain Clo
`let` as an alias for a mutable JavaScript local.

## Where to draw the boundary

Three alternatives to standalone declaration vectors remain worth comparing.

1. **Keep native declarations.** Use Swift `let` and Java `var :final`.
   A shared file can spell out the two declarations in a reader conditional
   when their guarantees matter. This keeps each translation visible.
2. **Let individual languages opt into a common local form.** Start with
   Swift and Java. Keep native spellings available. Require a direct native
   declaration that enforces the guarantee without changing scope or
   introducing runtime checks.
3. **Use the same vocabulary for locals and declaration modifiers.** A local
   `const` could correspond to a `:const` modifier on a field or a top-level
   `def`. Before adopting this, work through field initialization, class
   versus instance storage, and compile-time constants separately. A Java
   `final` field can belong to each instance. Making it `static` changes
   who owns it.

## A test for revisiting the decision

Try a runtime snapshot, a mutable class instance, a Swift struct and both
C pointer qualifications. For each, write down which assignments should
compile, inspect the generated declaration and check that the native
compiler rejects the prohibited operation. Include a single-language file
in the exercise. Would the spelling still help someone reading that file
if the code were never shared?
