# Metal

Metal extends the [shared shader handlers](_shader.md). Use quoted types
for address-space qualifiers such as `"constant Options &"` and `"device Pair *"`.

## Table of Contents

- [Native operators](#native-operators)
- [Substitutions](#substitutions)
- [Aggregates](#aggregates)
- [Binding attributes](#binding-attributes)
- [Namespaces and calls](#namespaces-and-calls)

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
 "~"    {:prefix true}}
```

Compound assignments emit the native operation directly. The target and
value each appear once; `set!` remains ordinary assignment.

```clojure input statement
;; input statement
(+= (get counts (next-index)) amount)
```

```metal output
// output
counts[next_index()] += amount;
```

Prefix calls use the bare operator; postfix calls put `__` before it.
Statements omit expression parentheses.

```clojure input expression
;; input expression
(++ count)
```

```metal output
// output
(++count)
```

```clojure input expression
;; input expression
(__++ count)
```

```metal output
// output
(count++)
```

```clojure input statement
;; input statement
(__-- count)
```

```metal output
// output
count--;
```

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:metal` as needed.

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
{true  true
 false false
 bool  bool
 FIRST 0}
```

Use these numeric predicates on scalars. `first` indexes a
nonempty array.

```clojure
{(inc x)    (+ x 1)
 (dec x)    (- x 1)
 (min a b)  (min a b)
 (max a b)  (max a b)
 (zero? x)  (== x 0)
 (pos? x)   (> x 0)
 (neg? x)   (< x 0)
 (first xs) (get xs 0)}
```

## Aggregates

Write the type after the vector in `init`. Metal places it before the braces.

```clojure input expression
;; input expression
(init [x, y] : Point)
```

```cpp output
// output
Point{x, y}
```

## Binding attributes

Put each binding after the complete parameter or field type. Use a name
for a flag and a call for an indexed binding. Groups keep their source order.

```clojure input
;; input
(defn sampleColor: float4 | fragment [cube: <texturecube float> #[(texture 0)],
                                      s: sampler #[(sampler 0)], pos: float4 #[position]]
  (cube.sample s pos.xyz))
```

```cpp output
// output
fragment float4 sampleColor(texturecube<float> cube [[texture(0)]], sampler s [[sampler(0)]], float4 pos [[position]]) {
  return cube.sample(s, pos.xyz);
}
```

## Namespaces and calls

Use `::` for a scoped value such as `filter::linear`. Method calls reuse [C's indirect call handler](c.md#callables-and-pointers).

```clojure input
;; input
(using-namespace metal)
(defn one: int [] 1)
```

```cpp output
// output
using namespace metal;
int one() {
  return 1;
}
```

---

```clojure input expression
;; input expression
metal::linear
```

```cpp output
// output
metal::linear
```
