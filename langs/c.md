# C

C builds on [common forms](_common.md) and [C-family types](_c_types.md). Each block tracks its local names and indentation.

## Table of Contents

- [Native operators](#native-operators)
- [Substitutions](#substitutions)
- [Reader forms](#reader-forms)
- [Pointer shorthand](#pointer-shorthand)
- [Numeric literals](#numeric-literals)
- [Variables, literals and calls](#variables-literals-and-calls)
- [Casts and aggregates](#casts-and-aggregates)
- [Callables and pointers](#callables-and-pointers)
- [Local storage](#local-storage)
- [Blocks and conditions](#blocks-and-conditions)
- [Iteration](#iteration)
- [Switches](#switches)
- [If as a statement](#if-as-a-statement)
- [Functions and scope](#functions-and-scope)
- [Includes and macros](#includes-and-macros)
- [Conditional compilation](#conditional-compilation)
- [Type aliases and prototypes](#type-aliases-and-prototypes)
- [Global variables](#global-variables)
- [Structures and enums](#structures-and-enums)
- [Module rules](#module-rules)
- [Dialect](#dialect)

## Native operators

This declaration is the source of truth for native callable operators.
See the [operator declaration format](_common.md#native-operator-declarations).

```edn operators
{"!"    {:prefix true :logical :not}
 "+"    {:prefix true :infix :chain :associativity :left}
 "-"    {:prefix true :infix :chain :associativity :left}
 "*"    {:infix :chain :associativity :left}
 "/"    {:infix :chain :associativity :left}
 "%"    {:infix 2}
 "=="   {:infix 2 :condition true}
 "!="   {:infix 2 :condition true}
 "<"    {:infix 2 :condition true}
 "<="   {:infix 2 :condition true}
 ">"    {:infix 2 :condition true}
 ">="   {:infix 2 :condition true}
 "&&"   {:infix :chain :associativity :left :condition true :logical :and}
 "||"   {:infix :chain :associativity :left :condition true :logical :or}
 "&"    {:infix 2}
 "|"    {:infix 2}
 "<<"   {:infix 2}
 ">>"   {:infix 2}
 "^"    {:infix 2}
 "~"    {:prefix true}
 "+="   {:infix 2 :statement true}
 "-="   {:infix 2 :statement true}
 "*="   {:infix 2 :statement true}
 "/="   {:infix 2 :statement true}
 "%="   {:infix 2 :statement true}
 "&="   {:infix 2 :statement true}
 "|="   {:infix 2 :statement true}
 "^="   {:infix 2 :statement true}
 "<<="  {:infix 2 :statement true}
 ">>="  {:infix 2 :statement true}
 "++"   {:prefix true :statement true}
 "--"   {:prefix true :statement true}
 "__++" {:token "++" :postfix true :statement true}
 "__--" {:token "--" :postfix true :statement true}
 "->"   {:infix 2}}
```

Compound assignments emit the native operation directly. The target and
value each appear once; `set!` remains ordinary assignment.

```clojure input statement
;; input statement
(+= (get counts (next-index)) amount)
```

```c output
// output
counts[next_index()] += amount;
```

Prefix calls use the bare operator; postfix calls put `__` before it.
Statements omit expression parentheses.

```clojure input expression
;; input expression
(++ count)
```

```c output
// output
(++count)
```

```clojure input expression
;; input expression
(__++ count)
```

```c output
// output
(count++)
```

```clojure input statement
;; input statement
(__-- count)
```

```c output
// output
count--;
```

`(-> pointer field)` emits native member access; prefer `pointer->field`
for a direct chain. Expression threading is `(clo/-> value steps...)`.

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:c` as needed.

Native operators above are callable without substitution rows. Optional
aliases use explicit rows; replacement bodies use final native spellings.

Suggested mutation aliases follow the [update-function naming rule](../LANGUAGE.md#mutation-names).
Choose these rows explicitly; the aliases are not compiler built-ins.

```clojure
{(inc! x)               (++ x)
 (dec! x)               (-- x)
 (div! x n)             (/= x n)
 (rem! x n)             (%= x n)
 (bit-and! x n)         (&= x n)
 (bit-or! x n)          (|= x n)
 (bit-xor! x n)         (^= x n)
 (bit-shift-left! x n)  (<<= x n)
 (bit-shift-right! x n) (>>= x n)}
```

`inc!` and `dec!` use prefix operators and return the updated value.
Keep `__++` and `__--` explicit when the previous value is needed.

```clojure
{(not a)       (! a)
 (= a b)       (== a b)
 (not= a b)    (!= a b)
 (and a b ...) (&& a b ...)
 (or a b ...)  (|| a b ...)}
```

```clojure
{nil   NULL
 true  true
 false false
 bool  bool
 FIRST 0}
```

For C pointers, include `<stddef.h>` for `NULL`. Use `<stdbool.h>` for
`bool`, `true` and `false` in C99 through C17. `first` reads element
zero of a nonempty array.

```clojure
{(inc x)    (+ x 1)
 (dec x)    (- x 1)
 (zero? x)  (== x 0)
 (pos? x)   (> x 0)
 (neg? x)   (< x 0)
 (nil? x)   (== x NULL)
 (some? x)  (!= x NULL)
 (first xs) (get xs 0)}
```

Use `<string.h>` for null-terminated strings.

```clojure
{(str/includes? s part) (!= (strstr s part) NULL)}
```

## Reader forms

`##(...)` reads a preprocessor directive. The first symbol selects the
directive and the remaining forms supply its arguments. Shaders use the
same spelling with their own allowed declarations and directives.
See [Includes and macros](#includes-and-macros) for the emitted text.

Place `(__attribute__ ...)` and `(__declspec ...)` after the modifier pipe
on functions, prototypes, variables and typedefs. Clo emits these
specifiers in order and leaves their meaning to the native compiler.

```clojure input
;; input
(defn marker: void | (__attribute__ used noinline) static []
  (__asm__ :volatile ""))
```

```c output
// output
__attribute__((used, noinline)) static void marker(void) {
  __asm__ volatile("");
}
```

## Pointer shorthand

Use `*p` and `&p` on names. For a compound operand, use `#*(lookup id)`
or `#&(get rows i)`. Repeat stars on a name for multiple dereferences,
as in `**slot`. The reader expands these spellings to the internal forms
`deref` and `addr`.
See [Callables and pointers](#callables-and-pointers) for the emitted expressions.
A star on its own remains an operator. A suffix like `int*` belongs to
the [type grammar](_c_types.md#type-expressions).

## Numeric literals

Keep the original spelling and normalize the suffix for type inference.
Read ordinary numbers first so the final `F` in `0xFF` remains a hex digit.
The shorthand `2f` needs a decimal point in the generated code.

## Variables, literals and calls

Native C-family languages opt into pointer members for direct paths and selectors.
The arrow in `->faces` selects a field. The separate `clo/->` form threads an expression.

```clojure input expression
;; input expression
(camera.update dt)
```

```c output
// output
camera.update(dt)
```

C emits declaration qualifiers before the type. Use the
type DSL to qualify a pointer itself. A comma starts a fresh declaration.

```clojure input
;; input
(decl [attempts: int | static = 0])
(defn advance: int [step: int]
  (decl [previous: int | const = attempts,
         delta: int = step])
  (set! attempts (+ previous delta))
  attempts)
```

```c output
// output
static int attempts = 0;
int advance(int step) {
  const int previous = attempts;
  int delta = step;
  attempts = (previous + delta);
  return attempts;
}
```

The first declaration qualifies the integer. The second fixes the pointer.
The third qualifies both layers.

```clojure input
;; input
(defn f: void [src: int*]
  (decl [p: int* | const = src,
         q: (> int * const) = src,
         r: (> int * const) | const = src]))
```

```c output
// output
void f(int *src) {
  const int *p = src;
  int *const q = src;
  const int *const r = src;
}
```

The native expression rules translate each operand once. For example,
`/` uses C division, so the operand types determine the result. Use native
`%`, `&`, `|`, `<<`, `>>` and `~` for remainder and bit operations.
Use `^` for exclusive-or. Native declaration attributes follow `|`.

```clojure input expression
;; input expression
(^ (~ *p) (/ (next-value) 2))
```

```c output
// output
((~(*p)) ^ (next_value() / 2))
```

## Casts and aggregates

Use `(cast value : type)` for all casts, including conversions to
`int`, `unsigned`, `double` and `float`.

```clojure input expression
;; input expression
(cast x : float)
```

```c output
// output
((float)x)
```

---

Use a vector after `=` for a braced initializer. Nested vectors produce
nested braces. Commas between elements are optional. An empty vector
emits `{}`, which requires C23 or a compiler extension in C.

```clojure input
;; input
(decl [origin: Point = [0 0]])
```

```c output
// output
Point origin = {0, 0};
```

Use `init` for a typed compound literal where C needs an expression.

```clojure input expression
;; input expression
(init [x, y] : Point)
```

```c output
// output
(Point){x, y}
```

## Callables and pointers

A closure starts a new return context. An indirect call selects the callee before printing the arguments.

```clojure input expression
;; input expression
*p
```

```c output
// output
(*p)
```

---

```clojure input expression
;; input expression
(call-in handlers [i .update] dt)
```

```c output
// output
handlers[i].update(dt)
```

---

```clojure input expression
;; input expression
#&(get rows i)
```

```c output
// output
(&rows[i])
```

## Local storage

Put specifiers such as `| static` and `| const` after the optional type. A direct
literal can supply the type, as in `(decl [count = 0])`.

```clojure input
;; input
(defn square: int [x: int]
  (decl [y: int | const = (* x x)])
  y)
```

```c output
// output
int square(int x) {
  const int y = (x * x);
  return y;
}
```

## Blocks and conditions

A comparison already includes parentheses. A bare test needs a pair.

```clojure input statement
;; input statement
(when (< x limit) (draw x))
```

```c output
// output
if (x < limit) {
  draw(x);
}
```

## Iteration

Each counter belongs to the loop body. C++ also accepts a range binding.
The loop tests the bound on every pass. Bind a computed count before
the loop to evaluate it once. Names and expressions default to an
`int` index unless you specify a type.

```clojure input statement
;; input statement
(dotimes [i: int, (count-rows)]
  (visit i))
```

```c output
// output
for (int i = 0; i < count_rows(); ++i) {
  visit(i);
}
```

```clojure input statement
;; input statement
(dotimes [i: int, 3
          :decl [offset: int = (* i stride)]]
  (draw offset))
```

```c output
// output
for (int i = 0; i < 3; ++i) {
  int offset = (i * stride);
  draw(offset);
}
```

## Switches

Each arm gets its own scope and a break. Separate labels that share a body with commas.

```clojure input statement
;; input statement
(case mode 1, 2 (draw))
```

```c output
// output
switch (mode) {
  case 1:
  case 2: {
    draw();
    break;
  }
}
```

## If as a statement

Print the test as an expression and each branch as a block of statements. Compare [a value-producing if](_common.md#conditions-and-operators).

```clojure input statement
;; input statement
(if visible (draw) (clear))
```

```c output
// output
if (visible) {
  draw();
} else {
  clear();
}
```

---

```clojure input statement
;; input statement
(while ready (step))
```

```c output
// output
while (ready) {
  step();
}
```

---

```clojure input statement
;; input statement
(do (step) :while ready)
```

```c output
// output
do {
  step();
} while (ready);
```

## Functions and scope

In a non-void function the final form supplies a value. Earlier forms are statements.

Basic assembly is always a statement. Supply one string, optionally preceded
by `:volatile`. Line breaks and indentation inside a multiline string are
part of the assembly text.

```clojure input statement
;; input statement
(__asm__ "nop
nop")
```

```c output
// output
__asm__("nop\nnop");
```

---

```clojure input
;; input
(defn choose: int [visible: int]
  (if visible (draw) (clear))
  (if visible 1 0))
```

```c output
// output
int choose(int visible) {
  if (visible) {
    draw();
  } else {
    clear();
  }
  return (visible ? 1 : 0);
}
```

## Includes and macros

Quoted paths can be remapped by the build. Angle brackets keep the host path. Each directive ends its own line.

```clojure input
;; input
##(include :<> "math.h")
##(define LIMIT 8)
##(undef LIMIT)
```

```c output
// output
#include <math.h>
#define LIMIT 8
#undef LIMIT
```

## Conditional compilation

A single `##(if ...)` can wrap a whole module. Compile its branches with separate sets of declarations. Inside a header, only permitted directives can be nested.

```clojure input
;; input
##(if FAST
    (decl draw-fast: void [])
    (decl draw: void []))
```

```c output
// output
#if FAST
void draw_fast(void);
#else
void draw(void);
#endif
```

## Type aliases and prototypes

Use `decl` for storage and prototypes. An initializer follows `=`. If
there is no initializer, look for a parameter vector after the type and
modifiers. Even an empty vector marks a function. An array type occupies
the type position, so it cannot be mistaken for parameters.

```clojure input
;; input
(decl [count: int,
       shared: int | extern,
       samples: [int 2] = [1 2]])
(decl read-count: int [])
```

```c output
// output
int count;
extern int shared;
int samples[2] = {1, 2};
int read_count(void);
```

Use `defn` for a function with a body.

```clojure input
;; input
(typedef Count: unsigned)
(decl size: Count | (__declspec dllimport) [])
```

```c output
// output
typedef unsigned Count;
__declspec(dllimport) Count size(void);
```

## Global variables

Global declarations return the names they introduce along with the generated text. The next form can use those names.

```clojure input
;; input
(decl [count: int | static = 0,
       mask = 0xFFu,
       scale = 2f])
```

```c output
// output
static int count = 0;
unsigned mask = 0xFFu;
float scale = 2.0f;
```

## Structures and enums

Fields are local to their structure. Enum constants enter the surrounding scope.

```clojure input
;; input
(defstruct Point [x y: float])
(enum Left [Right 2])
```

```c output
// output
struct Point {
  float x;
  float y;
};
enum { Left, Right = 2 };
```

## Module rules

A native module may consist entirely of declarations. A constructor belongs on a source function with no parameters and a void result. A DLL import belongs on a function prototype.

## Dialect

Native dialects extend the C map. [Shader forms](_shader.md) reuse only
the shared module machinery and the handlers they select explicitly.
