# Objective-C++

Add [Objective-C](objc.md) handlers to [C++](cpp.md). A message can supply an argument to a constructor.

Use `(fn: int [] 1)` for a C++ lambda and `(objc/block : int [] 1)` for an
Objective-C block. The two have different capture rules and calling conventions.

Protocol types work inside C++ template arguments. [Headers](header.md) inherit the same combination.

## Table of Contents

- [Substitutions](#substitutions)

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:mm` as needed.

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
{nil   nil
 true  YES
 false NO
 bool  BOOL
 FIRST 0}
```

These rows use Objective-C objects and `BOOL`. For C++ pointers use
`nullptr`. `count` and `first` use `NSArray` messages.

```clojure
{(inc x)    (clo/infix "+" x 1)
 (dec x)    (clo/infix "-" x 1)
 (zero? x)  (clo/infix "==" x 0)
 (pos? x)   (clo/infix ">" x 0)
 (neg? x)   (clo/infix "<" x 0)
 (nil? x)   (clo/infix "==" x nil)
 (some? x)  (clo/infix "!=" x nil)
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
