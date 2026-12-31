# C++

Start with [C](c.md) and extend its handler maps.

## Table of Contents

- [Native operators](#native-operators)
- [Substitutions](#substitutions)
- [Namespaces](#namespaces)
- [Scoped names and templates](#scoped-names-and-templates)
- [References](#references)
- [Using declarations and type aliases](#using-declarations-and-type-aliases)
- [Coroutines](#coroutines)
- [Braced initialization](#braced-initialization)
- [Allocation, lambdas and ranges](#allocation-lambdas-and-ranges)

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

```cpp output
// output
counts[next_index()] += amount;
```

Prefix calls use the bare operator; postfix calls put `__` before it.
Statements omit expression parentheses.

```clojure input expression
;; input expression
(++ count)
```

```cpp output
// output
(++count)
```

```clojure input expression
;; input expression
(__++ count)
```

```cpp output
// output
(count++)
```

```clojure input statement
;; input statement
(__-- count)
```

```cpp output
// output
count--;
```

`(-> pointer field)` emits native member access; prefer `pointer->field`
for a direct chain. Expression threading is `(clo/-> value steps...)`.

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:cpp` as needed.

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
{nil   nullptr
 true  true
 false false
 bool  bool
 FIRST 0}
```

Use `nullptr` for pointers. `std::min` and `std::max` need `<algorithm>`.
`first` assumes a nonempty indexed container.

```clojure
{(inc x)    (+ x 1)
 (dec x)    (- x 1)
 (min a b)  (std::min a b)
 (max a b)  (std::max a b)
 (zero? x)  (== x 0)
 (pos? x)   (> x 0)
 (neg? x)   (< x 0)
 (nil? x)   (== x nullptr)
 (some? x)  (!= x nullptr)
 (first xs) (get xs 0)}
```

Use `std::string` from `<string>`. Prefix and suffix checks need C++20.

```clojure
{(str/starts-with? s prefix) (call s .starts_with prefix)
 (str/ends-with? s suffix)   (call s .ends_with suffix)
 (str/includes? s part)      (!= (call s .find part) std::string::npos)}
```

## Namespaces

Compile the enclosed declarations in the current module settings.

```clojure input
;; input
(cpp/namespace parts ##(include "mesh.h"))
```

```cpp output
// output
namespace parts {
#include "mesh.h"
}
```

## Scoped names and templates

Use `<Name Arg ...>` for a type, a constructor or a function with explicit
template arguments. The earlier list spelling still works in type positions.
Keep `::` between native scope names, as in `std::chrono::milliseconds`.
Template arguments can be types or integer literals.
Reserve `id` and the `objc` namespace for Objective-C forms so that a missing ownership qualifier cannot silently become a template.

```clojure input
;; input
(using Rows: <std::array <Box int> 2>)
```

```cpp output
// output
using Rows = std::array<Box<int>, 2>;
```

## References

The suffix `View&` expands to `(& View)`. Use either spelling in signatures,
storage declarations, fields, aliases, casts and template arguments.
To refer to a constant value, write `(> View const &)`.

```clojure input
;; input
(decl draw: void [v: View&])
(defn borrow: View& [v: View&] v)
```

```cpp output
// output
void draw(View &v);
View &borrow(View &v) {
  return v;
}
```

## Using declarations and type aliases

Bring selected names into scope with `using`. Inside `cpp/namespace` the
names stay local to that namespace. This lets C++ resolve overloads at
each call. Grouping several names in one declaration requires C++17.

```clojure input
;; input
(using std::sin std::cos)
```

```cpp output
// output
using std::sin, std::cos;
```

A colon after the name introduces a type alias.

```clojure input
;; input
(using Count: unsigned)
```

```cpp output
// output
using Count = unsigned;
```

## Coroutines

In C++20 a coroutine returns through its promise. A final `yield` suspends
and then falls through. A final value produces `co_return`. Nested lambdas
and Objective-C blocks have their own return rules.

```clojure input
;; input
(defn events: Stream []
  (await (ready))
  (yield 42))
```

```cpp output
// output
Stream events(void) {
  co_await ready();
  co_yield 42;
}
```

## Braced initialization

A vector emits a braced list in declarations, assignments, arguments and
returns. Use `[]` for `{}`. The surrounding C++ code determines the type.
Use `(init [x, y] : ns::Point)` when the type must be explicit, for example
to select an overload.

```clojure input
;; input
(defn origin: Point []
  [])
```

```cpp output
// output
Point origin(void) {
  return {};
}
```

Typed initializers use direct-list initialization in C++ and Objective-C++.
Shared headers retain the C compound literal spelling for plain names.

```clojure input expression
;; input expression
(init [] : Point)
```

```cpp output
// output
Point{}
```

## Allocation, lambdas and ranges

Capture by value and put the result type after the parameter list.
For `doseq`, reuse the [C iteration handler](c.md#iteration) with a range binding.

```clojure input expression
;; input expression
(cpp/new <Point float> x y)
```

```cpp output
// output
new Point<float>(x, y)
```

---

```clojure input expression
;; input expression
(fn: int [x: int] (+ x 1))
```

```cpp output
// output
[=](int x) -> int {
  return (x + 1);
}
```

---

Use `fnc` to supply a capture vector before the parameters. Separate captures
with commas and omit their types. Start with `=` or `&` for a default, or use
`[]` to capture nothing. Write `&name` for a reference and `name = expression`
for an initialized capture. Plain `fn` keeps its `[=]` default.

```clojure input expression
;; input expression
(fnc: int [=, &total, initial = total] []
  (- total initial))
```

```cpp output
// output
[=, &total, initial = total]() -> int {
  return (total - initial);
}
```
