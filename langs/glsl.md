# GLSL

Start with the [shared shader handlers](_shader.md). GLSL selects arrays
and value types. It accepts unsuffixed numbers, unsigned integers (`u`)
and floats (`f`). The same rules apply to local and global declarations.

## Table of Contents

- [Native operators](#native-operators)
- [Substitutions](#substitutions)
- [Shader preamble](#shader-preamble)
- [Interface variables and macros](#interface-variables-and-macros)
- [Discard](#discard)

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
 "^"  {:infix 2}}
```

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:glsl` as needed.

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
{true  true
 false false
 bool  bool
 FIRST 0}
```

Use these numeric predicates on scalars. `first` indexes a
nonempty array. GLSL has no null value.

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
(when (< alpha cutoff) (discard))
```

```glsl output
// output
if (alpha < cutoff) {
  discard;
}
```
