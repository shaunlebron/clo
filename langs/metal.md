# Metal

Metal extends the [shared shader handlers](_shader.md). Use quoted types
for address-space qualifiers such as `"constant Options &"` and `"device Pair *"`.

## Table of Contents

- [Substitutions](#substitutions)
- [Aggregates](#aggregates)
- [Binding attributes](#binding-attributes)
- [Namespaces and calls](#namespaces-and-calls)

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:metal` as needed.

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
{true  true
 false false
 bool  bool
 FIRST 0}
```

Use these numeric predicates on scalars. `first` indexes a
nonempty array.

```clojure
{(inc x)    (clo/infix "+" x 1)
 (dec x)    (clo/infix "-" x 1)
 (min a b)  (min a b)
 (max a b)  (max a b)
 (zero? x)  (clo/infix "==" x 0)
 (pos? x)   (clo/infix ">" x 0)
 (neg? x)   (clo/infix "<" x 0)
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
