# Objective-C

Add messages, classes and blocks to [C](c.md).

## Table of Contents

- [Native operators](#native-operators)
- [Substitutions](#substitutions)
- [Reader forms](#reader-forms)
- [Protocols and ownership](#protocols-and-ownership)
- [Messages and selectors](#messages-and-selectors)
- [Classes](#classes)
- [Blocks, bridges and scopes](#blocks-bridges-and-scopes)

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

```objective-c output
// output
counts[next_index()] += amount;
```

Prefix calls use the bare operator; postfix calls put `__` before it.
Statements omit expression parentheses.

```clojure input expression
;; input expression
(++ count)
```

```objective-c output
// output
(++count)
```

```clojure input expression
;; input expression
(__++ count)
```

```objective-c output
// output
(count++)
```

```clojure input statement
;; input statement
(__-- count)
```

```objective-c output
// output
count--;
```

`(-> pointer field)` emits native member access; prefer `pointer->field`
for a direct chain. Expression threading is `(clo/-> value steps...)`.

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:m` as needed.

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
{nil   nil
 true  YES
 false NO
 bool  BOOL
 FIRST 0}
```

These rows use Objective-C objects and `BOOL`. Use explicit `BOOL`
declarations with `YES` and `NO`. `count` and `first` use
`NSArray` messages.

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

## Reader forms

`#[...]` starts a message when the first item is a receiver. A leading
keyword selects a method name instead. `@"..."` reads an Objective-C string.
See [Messages and selectors](#messages-and-selectors) for the emitted text.
Objective-C++ inherits these forms.

## Protocols and ownership

A protocol narrows an object type. ARC ownership qualifies storage or the object in a pointer slot.

```clojure input
;; input
(typedef Texture: <id MTLTexture>)
(typedef Names: (* <NSArray NSString*>))
(decl [owner: (objc/weak id) | static])
(typedef Slot: (> Texture objc/strong *))
```

```objective-c output
// output
typedef id<MTLTexture> Texture;
typedef NSArray<NSString *> *Names;
static __weak id owner;
typedef Texture __strong *Slot;
```

## Messages and selectors

A message pairs each label with a value. A selector uses underscores to mark the same argument positions.

```clojure input expression
;; input expression
#[obj :setValue x :forKey key]
```

```objective-c output
// output
[obj setValue:x forKey:key]
```

---

```clojure input expression
;; input expression
#[:setValue _ :forKey _]
```

```objective-c output
// output
@selector(setValue:forKey:)
```

## Classes

A single definition puts the public fields in the interface and the methods in the implementation.

```clojure input
;; input
(objc/deftype Counter: NSObject [number: int]
  (count: int [] number))
```

```objective-c output
// output
@interface Counter : NSObject {
@public
  int number;
}
@end
@implementation Counter
- (int)count {
  return number;
}
@end
```

## Blocks, bridges and scopes

Use `fn` for a block in Objective-C. In Objective-C++ and headers, use
`objc/block` because `fn` declares a C++ lambda there.

These handlers also apply to [Objective-C++](objcpp.md).

```clojure input expression
;; input expression
(fn: int [] 1)
```

```objective-c output
// output
^int() {
  return 1;
}
```

---

```clojure input expression
;; input expression
(objc/bridge handle : id)
```

```objective-c output
// output
((__bridge id)handle)
```

---

```clojure input statement
;; input statement
(objc/autoreleasepool (draw))
```

```objective-c output
// output
@autoreleasepool {
  draw();
}
```

---

```clojure input statement
;; input statement
(objc/synchronized lock (draw))
```

```objective-c output
// output
@synchronized(lock) {
  draw();
}
```
