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
 "~"    {:prefix true}
 "^^"   {:infix 2}}
```

Compound assignments emit the native operation directly. The target and
value each appear once; `set!` remains ordinary assignment.

```clojure input statement
;; input statement
(+= (get counts (next-index)) amount)
```

```glsl output
// output
counts[next_index()] += amount;
```

Prefix calls use the bare operator; postfix calls put `__` before it.
Statements omit expression parentheses.

```clojure input expression
;; input expression
(++ count)
```

```glsl output
// output
(++count)
```

```clojure input expression
;; input expression
(__++ count)
```

```glsl output
// output
(count++)
```

```clojure input statement
;; input statement
(__-- count)
```

```glsl output
// output
count--;
```

```clojure input expression
;; input expression
(^^ left right)
```

```glsl output
// output
(left ^^ right)
```

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:glsl` as needed.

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
