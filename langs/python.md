# Python

Use `:py` for Python 3 scripts. Hy's imports, unpacking and context managers
map directly to Python. Use `decl` for annotated bindings
and `set!` for reassignment. Python loops keep the enclosing scope.

## Table of Contents

- [Native operators](#native-operators)
- [Substitutions](#substitutions)
- [Imports and calls](#imports-and-calls)
- [Sequences and comprehensions](#sequences-and-comprehensions)
- [Classes and assignments](#classes-and-assignments)
- [Resources and iteration](#resources-and-iteration)

## Native operators

This declaration is the source of truth for native callable operators.
See the [operator declaration format](_common.md#native-operator-declarations).

```edn operators
{"not"    {:prefix true :logical :not}
 "+"      {:prefix true :infix :chain :associativity :left}
 "-"      {:prefix true :infix :chain :associativity :left}
 "*"      {:infix :chain :associativity :left}
 "/"      {:infix :chain :associativity :left}
 "%"      {:infix 2}
 "=="     {:infix :chain :associativity :comparison :condition true}
 "!="     {:infix :chain :associativity :comparison :condition true}
 "<"      {:infix :chain :associativity :comparison :condition true}
 "<="     {:infix :chain :associativity :comparison :condition true}
 ">"      {:infix :chain :associativity :comparison :condition true}
 ">="     {:infix :chain :associativity :comparison :condition true}
 "and"    {:infix :chain :associativity :left :condition true :logical :and}
 "or"     {:infix :chain :associativity :left :condition true :logical :or}
 "**"     {:infix :chain :associativity :right :signed-operands true}
 "&"      {:infix 2}
 "|"      {:infix 2}
 ">>"     {:infix 2}
 "^"      {:infix 2}
 "//"     {:infix 2}
 "is"     {:infix 2}
 "in"     {:infix 2}
 "is-not" {:infix 2 :token "is not"}
 "not-in" {:infix 2 :token "not in"}
 "+="     {:infix 2 :statement :only}
 "-="     {:infix 2 :statement :only}
 "*="     {:infix 2 :statement :only}
 "/="     {:infix 2 :statement :only}
 "%="     {:infix 2 :statement :only}
 "&="     {:infix 2 :statement :only}
 "|="     {:infix 2 :statement :only}
 "^="     {:infix 2 :statement :only}
 "<<="    {:infix 2 :statement :only}
 ">>="    {:infix 2 :statement :only}
 "//="    {:infix 2 :statement :only}
 "**="    {:infix 2 :statement :only}
 "@="     {:infix 2 :statement :only}
 "<<"     {:infix 2}
 "@"      {:infix 2}
 "~"      {:prefix true}}
```

Compound assignments emit the native operation directly. The target and
value each appear once; `set!` remains ordinary assignment.

```clojure input statement
;; input statement
(+= (get counts (next-index)) amount)
```

```python output
# output
counts[next_index()] += amount
```

Compound assignments are statements and cannot supply a value.

```clojure input statement
;; input statement
(@= matrix rhs)
```

```python output
# output
matrix @= rhs
```

```clojure input expression
;; input expression
(@ left right)
```

```python output
# output
(left @ right)
```

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:py` as needed.

Native operators above are callable without substitution rows. Optional
aliases use explicit rows; replacement bodies use final native spellings.

Suggested mutation aliases follow the [update-function naming rule](../LANGUAGE.md#mutation-names).
Choose these rows explicitly; the aliases are not compiler built-ins.

```clojure
{(div! x n)             (/= x n)
 (mod! x n)             (%= x n)
 (bit-and! x n)         (&= x n)
 (bit-or! x n)          (|= x n)
 (bit-xor! x n)         (^= x n)
 (bit-shift-left! x n)  (<<= x n)
 (bit-shift-right! x n) (>>= x n)}
```

These assignments are statement-only. No `inc!` or `dec!` row is suggested
because this target has no native prefix increment or decrement operator.

Use `mod!` for Python’s modulo assignment; `rem!` would suggest different
behavior for negative operands.

```clojure
{(= a b)            (== a b)
 (not= a b)         (!= a b)
 (py/floor-div a b) (// a b)
 (py/is-not a b)    (is-not a b)}
```

The `**` call emits [native exponentiation](https://docs.python.org/3/reference/expressions.html#the-power-operator).
Chains associate to the right: `(** 2 3 2)` is `512`. Nest the left
call to compute `64`: `(** (** 2 3) 2)`. Negative bases remain
grouped, so `(** -2 2)` is `4`.

The `<`, `<=`, `>` and `>=` calls accept [native comparison chains](https://docs.python.org/3/reference/expressions.html#comparisons).
For example, `(< a b c)` emits `(a < b < c)`. Python evaluates `b` once
and skips the last operand if the first comparison fails.

```clojure
{nil   None
 true  True
 false False
 bool  bool
 FIRST 0}
```

Use `None`, `True` and `False` directly in Python fragments. The
identity tests preserve false values. `first` needs a nonempty
sequence.

```clojure
{(inc x)    (+ x 1)
 (dec x)    (- x 1)
 (min ...)  (min ...)
 (max ...)  (max ...)
 (zero? x)  (== x 0)
 (pos? x)   (> x 0)
 (neg? x)   (< x 0)
 (nil? x)   (is x None)
 (some? x)  (is-not x None)
 (count xs) (len xs)
 (first xs) (get xs 0)}
```

Using `find` keeps `s` before `part` and counts a match at index zero.

```clojure
{(str/starts-with? s prefix) (call s .startswith prefix)
 (str/ends-with? s suffix)   (call s .endswith suffix)
 (str/includes? s part)      (>= (call s .find part) 0)
 (str/trim s)                (call s .strip)
 (str/upper-case s)          (call s .upper)
 (str/lower-case s)          (call s .lower)}
```

## Imports and calls

Import one module per form, optionally with `:as` and an alias. A vector selects its names. In a call, a
keyword introduces a named argument. Use strings for positional string
arguments. A vector parameter supplies a default value. Prefix a name
with `*` for positional arguments or `**` for keyword arguments. Both
also work in parameter lists. Use `#*` to unpack a form and `#**` to unpack
a mapping in a call or dictionary.

```clojure input
;; input
(import pathlib [Path])
(import math)
(defn forward [f, *args, **opts]
  (f *args **opts))
(defn report [values] (print #*(map int values) #**(options)))
(defn read-text [path, [encoding "utf-8"]]
  (call (Path path) .read_text :encoding encoding))
```
```python output
# output
from pathlib import Path
import math
def forward(f, *args, **opts):
  return f(*args, **opts)
def report(values):
  return print(*map(int, values), **options())
def read_text(path, encoding="utf-8"):
  return Path(path).read_text(encoding=encoding)
```

Write generic types as `<list str>` or `<dict str <list int>>`. Python
emits square brackets. A result annotation follows the function name.
Separate parameters with commas, including untyped parameters.
An untyped `(decl [x = value])` emits the same assignment as `(set! x value)`.


```clojure input
;; input
(decl [xs: <list int> = [1 2]])
(defn names: <list str> [n: int, label: str = "x"]
  (decl [out: <list str> = [label]])
  (* out n))
```

```python output
# output
xs: list[int] = [1, 2]
def names(n: int, label: str = "x") -> list[str]:
  out: list[str] = [label]
  return (out * n)
```

Use identity checks against `None` to distinguish it from `False`, zero
and empty sequences, even when a class overrides equality.

```clojure input expression
;; input expression
(and (is previous None) (is-not current None))
```
```python output
# output
((previous is None) and (current is not None))
```

## Sequences and comprehensions

Write `()` for an empty tuple, `(x,)` for a singleton and `(x, y)` for
a pair. A comma after the first form selects a tuple. Later commas in
calls are whitespace, so `(f x, y)` calls `f` with two arguments.
The explicit `(tuple x y)` form also works. In an explicit return,
`(return x, y)` emits `return x, y` and packs the same tuple as `(return (x, y))`.

Use native zero-based indices. Inside `#[...]`, write a slice as one
token, omitting any bound. The stop is exclusive. Separate dimensions
with spaces or commas. For a computed bound, use a standalone colon
between forms. Use a comma to separate a full slice from a computed
index. A trailing comma keeps a single index in a tuple.
Outside `#[...]`, `:end` is still a keyword. The older `py/slice` form
accepts `None` or `nil` for an omitted endpoint.

```clojure input
;; input
(decl [prefix = (get xs #[:end]),
       backwards = (get xs #[::-1]),
       middle = (get xs #[(+ i 1) : (- n 2)]),
       block = (get matrix #[: 1:4]),
       column = (get matrix #[: 0]),
       prefix-at = (get xs #[: (+ i 1)]),
       column-at = (get matrix #[:, (+ i 1)]),
       row = (get matrix #[i,]),
       trimmed = (get-in xs [#[1:] #[::2]])])
(set! xs #[start:stop] values)
```
```python output
# output
prefix = xs[:end]
backwards = xs[::-1]
middle = xs[(i + 1):(n - 2)]
block = matrix[:, 1:4]
column = matrix[:, 0]
prefix_at = xs[:(i + 1)]
column_at = matrix[:, (i + 1)]
row = matrix[i,]
trimmed = xs[1:][::2]
xs[start:stop] = values
```

Comprehensions accept nested bindings
and `:when` filters. Vectors unpack results, including nested vectors
and a single `*rest` target per level. Use `*items` in lists and `**options`
in dictionaries. A binding can also assign to an attribute (`obj.x`) or
a subscript (`get` or `get-in`). Each iteration updates that target.

Bare `for` emits a generator. Select a collection with `:list`, `:set` or
`:dict`. Give `:dict` a single-entry map or a mapping unpack such as `**m`.
Unpacking in the result of a comprehension requires Python 3.15 or newer.
Put `:async` before each binding that iterates an asynchronous source.
Use `:decl` in `doseq` and `dotimes` for per-iteration assignments.
Python `for` comprehensions have no declaration clause.

Unmarked bindings iterate synchronously. Use `:when` after either kind.
The older `py/list` and `py/gen` forms still work.

```clojure input
;; input
(defn positives [values]
  (for :list [x values :when (> x 0)] (* x x)))
(defn names | async [pages]
  (for :list [:async page pages user page] user.name))
(decl [projections = (for :list [camera.fov angles] camera.projection),
       samples = (for :list [(get a 0) values] (get a 0)),
       totals = (for [row rows] (sum row)),
       unique = (for :set [row rows x row] x),
       squares = (for :dict [x values] {x (* x x)}),
       merged = (for :dict [m maps] **m),
       flat = (for :list [row rows] *row),
       options = {**defaults :width 1920},
       [head *tail] = [0 *values]])
```
```python output
# output
def positives(values):
  return [(x * x) for x in values if (x > 0)]
async def names(pages):
  return [user.name async for page in pages for user in page]
projections = [camera.projection for camera.fov in angles]
samples = [a[0] for a[0] in values]
totals = (sum(row) for row in rows)
unique = {x for row in rows for x in row}
squares = {x: (x * x) for x in values}
merged = {**m for m in maps}
flat = [*row for row in rows]
options = {**defaults, "width": 1920}
head, *tail = [0, *values]
```

## Classes and assignments

Use `defclass` with a vector of bases and ordinary method definitions.
The first parameter is explicit. Use `| classmethod` after the optional return type
for a method bound to the class. In an expression, `py/bind` performs
Python's assignment expression. `py/floor-div` rounds down.

```clojure input
;; input
(defclass Scale []
  (defn half | classmethod [cls, n]
    (// n 2)))
```
```python output
# output
class Scale():
  @classmethod
  def half(cls, n):
    return (n // 2)
```

## Resources and iteration

```clojure input
;; input
(defn dimensions [path]
  (py/with [image (path.open "rb")]
    (set! [width height] (map int (call (image.readline) .split))))
  (width, height))
```
```python output
# output
def dimensions(path):
  with path.open("rb") as image:
    width, height = map(int, image.readline().split())
  return (width, height)
```
