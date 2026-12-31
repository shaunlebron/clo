# Headers

Headers can be included from every native language. They use the [Objective-C++](objcpp.md) handlers with the `:h` reader key. Constructor functions belong in source files.

Standalone headers use `#pragma once` unless the project specifies a guard.

## Table of Contents

- [Substitutions](#substitutions)

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:h` as needed.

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
{nil   NULL
 true  true
 false false
 bool  bool
 FIRST 0}
```

For a C-compatible header, make `NULL`, `bool`, `true` and `false`
available to each including language. `first` reads element zero
of a nonempty array.

```clojure
{(inc x)    (clo/infix "+" x 1)
 (dec x)    (clo/infix "-" x 1)
 (zero? x)  (clo/infix "==" x 0)
 (pos? x)   (clo/infix ">" x 0)
 (neg? x)   (clo/infix "<" x 0)
 (nil? x)   (clo/infix "==" x NULL)
 (some? x)  (clo/infix "!=" x NULL)
 (first xs) (get xs 0)}
```

Use `<string.h>` for null-terminated strings.

```clojure
{(str/includes? s part) (clo/infix "!=" (strstr s part) NULL)}
```
