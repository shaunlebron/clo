# Headers

Headers can be included from every native language. They use the [Objective-C++](objcpp.md) handlers with the `:h` reader key. Constructor functions belong in source files.

Standalone headers use `#pragma once` unless the project specifies a guard.

## Table of Contents

- [Native operators](#native-operators)
- [Substitutions](#substitutions)

## Native operators

This declaration is the source of truth for native callable operators.
See the [operator declaration format](_common.md#native-operator-declarations).

```edn operators
{"!"  {:prefix true :logical :not}
 "+"  {:prefix true :infix :chain :associativity :left}
 "-"  {:prefix true :infix :chain :associativity :left}
 "*"  {:infix :chain :associativity :left}
 "/"  {:infix :chain :associativity :left}
 "%"  {:infix 2}
 "==" {:infix 2 :condition true}
 "!=" {:infix 2 :condition true}
 "<"  {:infix 2 :condition true}
 "<=" {:infix 2 :condition true}
 ">"  {:infix 2 :condition true}
 ">=" {:infix 2 :condition true}
 "&&" {:infix :chain :associativity :left :condition true :logical :and}
 "||" {:infix :chain :associativity :left :condition true :logical :or}
 "&"  {:infix 2}
 "|"  {:infix 2}
 "<<" {:infix 2}
 ">>" {:infix 2}
 "^"  {:infix 2}
 "~"  {:prefix true}}
```

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:h` as needed.

Native operators above are callable without substitution rows. Optional
aliases use explicit rows; replacement bodies use final native spellings.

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

For a C-compatible header, make `NULL`, `bool`, `true` and `false`
available to each including language. `first` reads element zero
of a nonempty array.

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
