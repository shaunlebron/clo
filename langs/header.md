# Headers

Headers can be included from every native language. They use the [Objective-C++](objcpp.md) handlers with the `:h` reader key. Constructor functions belong in source files.

Standalone headers use `#pragma once` unless the project specifies a guard.

## Table of Contents

- [Substitutions](#substitutions)

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:h` as needed.

Logical `and` and `or` are supplied by explicit call rows:

```clojure
{(and a b ...) (clo/infix "&&" a b ...)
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
{(inc x)    (+ x 1)
 (dec x)    (- x 1)
 (zero? x)  (= x 0)
 (pos? x)   (> x 0)
 (neg? x)   (< x 0)
 (nil? x)   (= x NULL)
 (some? x)  (not= x NULL)
 (first xs) (get xs 0)}
```

Use `<string.h>` for null-terminated strings.

```clojure
{(str/includes? s part) (not= (strstr s part) NULL)}
```
