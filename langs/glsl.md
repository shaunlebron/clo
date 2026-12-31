# GLSL

Start with the [shared shader handlers](_shader.md). GLSL selects arrays
and value types. It accepts unsuffixed numbers, unsigned integers (`u`)
and floats (`f`). The same rules apply to local and global declarations.

## Table of Contents

- [Substitutions](#substitutions)
- [Shader preamble](#shader-preamble)
- [Interface variables and macros](#interface-variables-and-macros)
- [Discard](#discard)

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:glsl` as needed.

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
nonempty array. GLSL has no null value.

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

## Shader preamble

Keep version and extension directives ahead of precision and variable declarations.

```clojure input
;; input
##(version 300 es)
##(extension GL_EXT_clip_cull_distance :enable)
(glsl/precision highp float)
(decl [uv: "in vec2"])
```

```glsl output
// output
#version 300 es
#extension GL_EXT_clip_cull_distance : enable
precision highp float;
in vec2 uv;
```

## Interface variables and macros

Keep consecutive declarations together. A GLSL macro can expand to an expression, and a version test can guard a definition.

## Discard

Discard ends the current fragment.

```clojure input statement
;; input statement
(when (clo/infix "<" alpha cutoff) (discard))
```

```glsl output
// output
if (alpha < cutoff) {
  discard;
}
```
