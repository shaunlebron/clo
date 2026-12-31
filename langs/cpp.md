# C++

Start with [C](c.md) and extend its handler maps.

## Table of Contents

- [Substitutions](#substitutions)
- [Namespaces](#namespaces)
- [Scoped names and templates](#scoped-names-and-templates)
- [References](#references)
- [Using declarations and type aliases](#using-declarations-and-type-aliases)
- [Coroutines](#coroutines)
- [Braced initialization](#braced-initialization)
- [Allocation, lambdas and ranges](#allocation-lambdas-and-ranges)

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:cpp` as needed.

Arithmetic, comparisons and logical operations use explicit call rows.
Copy the rows the module needs; fragments use the primitives directly.

```clojure
{(not a)       (clo/prefix "!" a)
 (+ a b ...)   (clo/infix "+" a b ...)
 (- a)         (clo/prefix "-" a)
 (- a b ...)   (clo/infix "-" a b ...)
 (* a b ...)   (clo/infix "*" a b ...)
 (/ a b ...)   (clo/infix "/" a b ...)
 (% a b)       (clo/infix "%" a b)
 (= a b)       (clo/infix "==" a b)
 (not= a b)    (clo/infix "!=" a b)
 (< a b)       (clo/infix "<" a b)
 (<= a b)      (clo/infix "<=" a b)
 (> a b)       (clo/infix ">" a b)
 (>= a b)      (clo/infix ">=" a b)
 (and a b ...) (clo/infix "&&" a b ...)
 (or a b ...)  (clo/infix "||" a b ...)}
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
{(inc x)    (clo/infix "+" x 1)
 (dec x)    (clo/infix "-" x 1)
 (min a b)  (std::min a b)
 (max a b)  (std::max a b)
 (zero? x)  (clo/infix "==" x 0)
 (pos? x)   (clo/infix ">" x 0)
 (neg? x)   (clo/infix "<" x 0)
 (nil? x)   (clo/infix "==" x nullptr)
 (some? x)  (clo/infix "!=" x nullptr)
 (first xs) (get xs 0)}
```

Use `std::string` from `<string>`. Prefix and suffix checks need C++20.

```clojure
{(str/starts-with? s prefix) (call s .starts_with prefix)
 (str/ends-with? s suffix)   (call s .ends_with suffix)
 (str/includes? s part)      (clo/infix "!=" (call s .find part) std::string::npos)}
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
(fn: int [x: int] (clo/infix "+" x 1))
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
  (clo/infix "-" total initial))
```

```cpp output
// output
[=, &total, initial = total]() -> int {
  return (total - initial);
}
```
