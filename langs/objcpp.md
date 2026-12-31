# Objective-C++

Add [Objective-C](objc.md) handlers to [C++](cpp.md). A message can supply an argument to a constructor.

Use `(fn: int [] 1)` for a C++ lambda and `(objc/block : int [] 1)` for an
Objective-C block. The two have different capture rules and calling conventions.

Protocol types work inside C++ template arguments. [Headers](header.md) inherit the same combination.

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

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:mm` as needed.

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
{nil   nil
 true  YES
 false NO
 bool  BOOL
 FIRST 0}
```

These rows use Objective-C objects and `BOOL`. For C++ pointers use
`nullptr`. `count` and `first` use `NSArray` messages.

```clojure
{(inc x)    (+ x 1)
 (dec x)    (- x 1)
 (zero? x)  (== x 0)
 (pos? x)   (> x 0)
 (neg? x)   (< x 0)
 (nil? x)   (== x nil)
 (some? x)  (!= x nil)
 (count xs) #[xs :count]
 (first xs) #[xs :firstObject]}
```

Use these `str/` rows with `NSString`.

```clojure
{(str/starts-with? s prefix) #[s :hasPrefix prefix]
 (str/ends-with? s suffix)   #[s :hasSuffix suffix]
 (str/includes? s part)      #[s :containsString part]
 (str/upper-case s)          #[s :uppercaseString]
 (str/lower-case s)          #[s :lowercaseString]}
```
