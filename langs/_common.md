# Common forms

C and Swift share calls, member selection and operators. These examples use C.

## Table of Contents

- [Core vocabulary](#core-vocabulary)
- [Generic applications](#generic-applications)
- [Grouped names](#grouped-names)
- [Names and calls](#names-and-calls)
- [Conditions and operators](#conditions-and-operators)
  - [Infix emission](#infix-emission)
- [Simple function bodies](#simple-function-bodies)
- [Assignments and loops](#assignments-and-loops)

## Core vocabulary

These unqualified names belong to Clo in every language. Each language
chooses its own syntax and implementation. If a form is unavailable, report
an error instead of calling a host function with the same name.

Use `(str "Open " host ":" port "?")` to build a string. With no arguments
`str` returns the empty string. One argument converts a value to text.
Several arguments concatenate their text in order, so `(str 1 2)` produces
`"12"`. Each argument appears once in the emitted expression.

Swift and Kotlin emit string templates. Java uses string concatenation,
and C# uses `string.Concat`. JavaScript, Lua and Python also support `str`.
Each target retains its own conversion rules for values such as booleans
and nulls. For example, Swift uses `(str nil)`, Java uses `(str null)`
and Python uses `(str None)`. Languages without a handler reject `str`.

Wrap a single binding vector in `decl` for module storage and locals.
Fields and parameters keep their vectors. In Python, `(decl [[x y] = pair])` unpacks a value and
`[[x y]]` is data.
Use `=` before an initializer. A comma starts a new group with its
own qualifiers. The target determines which qualifiers are available
and what they mean.

Introduce modifiers with `|` after the optional type and before `=`. The colon
introduces one type expression. Java infers the type in `(decl [x | final = value])` and
uses the explicit type in `(decl [x: int | final = value])`. A compound type
such as `(> int * const)` occupies one position. Use the same symbol
key in `:subs` for modifiers on fields and locals.

| Target | Example | Output |
| --- | --- | --- |
| C | `(decl [x: int \| const = 1])` | `const int x = 1;` |
| C# | `(decl [x = 1])` | `var x = 1;` |
| Java | `(decl [x: int \| final = 1])` | `final int x = 1;` |
| Swift | `(decl [x \| let = 1])` | `let x = 1` |
| JavaScript | `(decl [x \| let = 1])` | `let x = 1;` |
| Lua | `(decl [x \| local const = 1])` | `local x <const> = 1` |
| Python | `(decl [x = 1])` | `x = 1` |

Separate fields and parameters with commas. A shared type makes
`[x y: int]` one group. A default requires its own declaration, as in
`[x: int, y: int = 0]`. For untyped parameters write `[x, y]`.

The set reserves names only. A language can implement either, both or
neither of `yield` and `await`. Check support when the form is used.

## Generic applications

Languages opt into `<Name Arg ...>` for explicit generic arguments.
Keep the name against the opening bracket. A token starting with `<` and
a letter or underscore opens a generic. In `(< a b)`, the space keeps `<`
a comparison. Only the immediate level of a generic consumes `>` as a
closer, so `<Box (> float const *)>` can end with a type thread.
Member access still works in `(<p->make int> x)`.

The surrounding form determines whether this names a type or a callee.
The language checks the argument types and decides how to spell the name.

## Grouped names

In a typed list, `[x y: float, count: int]` gives each name its own
complete type. Languages choose where to accept groups. Write a separate
declaration for each initializer, argument label or per-name attribute.

## Names and calls

An ordinary call such as `(sqrt x)` uses the dialect's call handler.
Only operators and forms with their own syntax need entries here.

Wherever `get` or `get-in` accepts a member selector, it also accepts a
dotted member path. `x.link.open`, `(get x .link.open)` and
`(get-in x [.link .open])` select the same field. A computed receiver
appears once in the output. The same rule applies to member selectors
in `set!` and `set-in!` where the language supports those forms.

```clojure input expression
;; input expression
(get (lookup k) .link.open)
```

```c output
// output
lookup(k).link.open
```

[Native C-family languages](c.md#variables-literals-and-calls) also accept
an arrow for pointer members, as in `(get p ->link.open)`. Swift and C#
keep their optional access syntax. Other selectors index the previous value.

```clojure input expression
;; input expression
(get-in camera [.faces i .width])
```

```c output
// output
camera.faces[i].width
```

## Conditions and operators

Use native `%`, `&`, `|`, `<<` and `>>` where the dialect supports them.
Java also supports `>>>`. C-family native code, Java and C# use `~` for
bitwise complement. Use `^` for XOR in C-family dialects, Swift, Java,
C#, JavaScript and Python. It no longer introduces reader metadata.
Kotlin keeps its named bitwise forms. Logical `and` and `or` are now
explicit substitution conventions rather than implicit value handlers.

`%` retains the target's sign and numeric rules. For example, `(% -5 2)`
is `-1` in C, Swift and JavaScript, and `1` in Python and Lua. It does not
provide a portable remainder contract. Write native `/` for division;
the operand types still determine whether it is integer or floating-point.

The former `rem`, C-family `quot` and punctuation aliases have no implicit
handlers. Native forms usually read better in a single-target module.
If a module benefits from a named convention, define a call row such as
`(rem a b) [(% a b)]` or `(quot a b) [(/ a b)]` in its header. Call rows
retain an exact argument count; native `/` also accepts infix chains.

### Infix emission

Use `(clo/infix "operator" a b ...)` to emit a parenthesized native infix
expression with at least two operands. The operator must be a literal
punctuation token or words such as `is not`. Choose the spelling and
semantics supported by the target. Each operand is emitted once in order;
short-circuiting follows the selected target operator.

```clojure input expression
;; input expression
(clo/infix "&&" ready enabled)
```

```c output
// output
(ready && enabled)
```

The language guides suggest `and`/`or` call rows using this primitive.
Copy the rows a module needs into `:subs`; Markdown supplies no implicit
definitions. Fragments use `clo/infix` directly. Prefix `not` and the
existing native arithmetic forms are unchanged. CSS query conditions
and preprocessor flag conditions retain their structural grammar.

In an expression, all three children of `if` must produce values. Nested branches follow the same rule. See [C statements](c.md#if-as-a-statement) for the other context.

```clojure input expression
;; input expression
(if visible 1 0)
```

```c output
// output
(visible ? 1 : 0)
```

---

```clojure input expression
;; input expression
(if ready (if wide 2 1) 0)
```

```c output
// output
(ready ? (wide ? 2 : 1) : 0)
```

---

```clojure input expression
;; input expression
(cond ready (-> x inc) :else 0)
```

```c output
// output
(ready ? inc(x) : 0)
```

## Simple function bodies

The [fragment helpers](_common.clj) let [Swift](swift.md) supply its own declarations and loop headers. C uses its own block and scope rules.

## Assignments and loops

The target and the assigned value are expressions. The enclosing dialect supplies its statement terminator.

```clojure input statement
;; input statement
(set-in! pixels [i .alpha] 1)
```

```c output
// output
pixels[i].alpha = 1;
```

Both `doseq` and `dotimes` process bindings from left to right. Each
binding starts a nested loop. Directives apply to everything that follows
them in the vector and to the body.

- `:decl [name = value]` inserts a local `decl` at this point in the
  current iteration. Use the target's ordinary declaration syntax.
  Later groups, filters, nested loops and the body can use the names.
- `:when test` runs the remaining forms only if the test succeeds.
- `:while test` stops the innermost loop so far when the test fails.
