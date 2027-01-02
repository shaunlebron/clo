# JavaScript

Use `:js` for JavaScript scripts and ES modules. Squint's direct browser
interop becomes plain dotted names, `get`, `set!` and `new`. Vectors and
maps create native arrays and objects. Use `| export` and `| async` after
the function name. The compiler adds no runtime imports.

## Table of Contents

- [Native operators](#native-operators)
- [Substitutions](#substitutions)
- [Modules and callbacks](#modules-and-callbacks)
- [Objects and destructuring](#objects-and-destructuring)
- [Spread and optional access](#spread-and-optional-access)
- [Regular expressions](#regular-expressions)
- [Browser interop](#browser-interop)
- [Loops and statements](#loops-and-statements)

## Native operators

This declaration is the source of truth for native callable operators.
See the [operator declaration format](_common.md#native-operator-declarations).

```edn operators
{"!"          {:prefix true :logical :not}
 "+"          {:prefix true :infix :chain :associativity :left}
 "-"          {:prefix true :infix :chain :associativity :left}
 "*"          {:infix :chain :associativity :left}
 "/"          {:infix :chain :associativity :left}
 "%"          {:infix 2}
 "=="         {:infix 2 :condition true}
 "!="         {:infix 2 :condition true}
 "<"          {:infix 2 :condition true}
 "<="         {:infix 2 :condition true}
 ">"          {:infix 2 :condition true}
 ">="         {:infix 2 :condition true}
 "&&"         {:infix :chain :associativity :left :condition true :logical :and}
 "||"         {:infix :chain :associativity :left :condition true :logical :or}
 "==="        {:infix 2}
 "!=="        {:infix 2}
 "**"         {:infix :chain :associativity :right :signed-operands true}
 "&"          {:infix 2}
 "|"          {:infix 2}
 "<<"         {:infix 2}
 ">>"         {:infix 2}
 "^"          {:infix 2}
 "+="         {:infix 2 :statement true}
 "-="         {:infix 2 :statement true}
 "*="         {:infix 2 :statement true}
 "/="         {:infix 2 :statement true}
 "%="         {:infix 2 :statement true}
 "&="         {:infix 2 :statement true}
 "|="         {:infix 2 :statement true}
 "^="         {:infix 2 :statement true}
 "<<="        {:infix 2 :statement true}
 ">>="        {:infix 2 :statement true}
 "++"         {:prefix true :statement true}
 "--"         {:prefix true :statement true}
 "__++"       {:token "++" :postfix true :statement true}
 "__--"       {:token "--" :postfix true :statement true}
 ">>>="       {:infix 2 :statement true}
 ">>>"        {:infix 2}
 "??"         {:infix 2}
 "in"         {:infix 2}
 "instanceof" {:infix 2}
 "~"          {:prefix true}
 "typeof"     {:prefix true}
 "void"       {:prefix true}
 "delete"     {:prefix true}
 "**="        {:infix 2 :statement true}
 "&&="        {:infix 2 :statement true}
 "||="        {:infix 2 :statement true}
 "??="        {:infix 2 :statement true}}
```

Compound assignments emit the native operation directly. The target and
value each appear once; `set!` remains ordinary assignment.

```clojure input statement
;; input statement
(+= (get counts (next-index)) amount)
```

```javascript output
// output
counts[next_index()] += amount;
```

Prefix calls use the bare operator; postfix calls put `__` before it.
Statements omit expression parentheses.

```clojure input expression
;; input expression
(++ count)
```

```javascript output
// output
(++count)
```

```clojure input expression
;; input expression
(__++ count)
```

```javascript output
// output
(count++)
```

```clojure input statement
;; input statement
(__-- count)
```

```javascript output
// output
count--;
```

```clojure input statement
;; input statement
(??= cache.item (load))
```

```javascript output
// output
cache.item ??= load();
```

```clojure input expression
;; input expression
(typeof value)
```

```javascript output
// output
(typeof value)
```

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:js` as needed.

Native operators above are callable without substitution rows. Optional
aliases use explicit rows; replacement bodies use final native spellings.

Suggested mutation aliases follow the [update-function naming rule](../LANGUAGE.md#mutation-names).
Choose these rows explicitly; the aliases are not compiler built-ins.

```clojure
{(inc! x)                        (++ x)
 (dec! x)                        (-- x)
 (div! x n)                      (/= x n)
 (rem! x n)                      (%= x n)
 (bit-and! x n)                  (&= x n)
 (bit-or! x n)                   (|= x n)
 (bit-xor! x n)                  (^= x n)
 (bit-shift-left! x n)           (<<= x n)
 (bit-shift-right! x n)          (>>= x n)
 (unsigned-bit-shift-right! x n) (>>>= x n)}
```

`inc!` and `dec!` use prefix operators and return the updated value.
Keep `__++` and `__--` explicit when the previous value is needed.

```clojure
{(not a)       (! a)
 (= a b)       (=== a b)
 (not= a b)    (!== a b)
 (and a b ...) (&& a b ...)
 (or a b ...)  (|| a b ...)}
```

The `**` row emits [native exponentiation](https://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Operators/Exponentiation).
Chains associate to the right: `(** 2 3 2)` is `512`. Nest the left
call to compute `64`: `(** (** 2 3) 2)`. Negative bases remain
grouped, so `(** -2 2)` is `4`.

```clojure
{nil      null
 true     true
 false    false
 FIRST    0
 integer? Number.isInteger
 array?   Array.isArray}
```

Use `null` directly in JavaScript fragments. The `nil?` and `some?` rows
use loose equality to cover `undefined` too. Use the collection rows
with arrays.

`inc`, `dec`, `pos?`, `zero?`, `count`, `=` and `not=` are substitution
conventions, not built-in JavaScript handlers. Fragments use the native
forms shown in the replacements directly. Replacement bodies also use
these final spellings.

```clojure
{(= a b)    (=== a b)
 (not= a b) (!== a b)
 (inc x)    (+ x 1)
 (dec x)    (- x 1)
 (min ...)  (Math.min ...)
 (max ...)  (Math.max ...)
 (zero? x)  (== x 0)
 (pos? x)   (> x 0)
 (neg? x)   (< x 0)
 (nil? x)   (== x null)
 (some? x)  (!= x null)
 (count xs) (get xs .length)
 (first xs) (get xs 0)}
```

The `===` and `!==` rows use JavaScript's native strict equality operators.
Use call rows for equality; a symbol row for `=` would also replace the
initializer marker in declarations. The `zero?` row uses loose equality, preserving the former builtin
behavior. Choose `(clo/infix "===" x 0)` if the module requires strict equality.

These `str/` rows use JavaScript string methods.

```clojure
{(str/starts-with? s prefix) (call s .startsWith prefix)
 (str/ends-with? s suffix)   (call s .endsWith suffix)
 (str/includes? s part)      (call s .includes part)
 (str/trim s)                (call s .trim)
 (str/upper-case s)          (call s .toUpperCase)
 (str/lower-case s)          (call s .toLowerCase)}
```

## Modules and callbacks

Use vectors for arrays and braces for objects. Leave an element empty
to create a hole or skip a binding. A single trailing comma adds no hole.
A bare property name is shorthand. A keyword or a computed key in brackets takes the next
form as its value or binding. Patterns nest. Put `...rest` last in a
binding or parameter list. A nested `defn` creates a local function.

```clojure input
;; input
(decl [points | let = [1, , 3],
       [x, , z] | let = points])
```
```javascript output
// output
let points = [1, , 3];
let [x, , z] = points;
```

Use a name for a namespace import or a vector for named imports. An
anonymous `fn` emits an arrow function with an implicit final return.

```clojure input
;; input
(import renderer "./renderer.js")
(set! window.flexMinecraft
  (renderer.compositor (fn [] (document.getElementById "game_frame"))))
```
```javascript output
// output
import * as renderer from "./renderer.js";
window.flexMinecraft = renderer.compositor(() => {
  return document.getElementById("game_frame");
});
```

## Objects and destructuring

JavaScript reads braces as ordered fields. Arrays and objects emit the
same text on either side of `=`. JavaScript interprets `...` as rest in
a pattern and spread in a value. It checks where rest is allowed.

Every supported destructuring pattern can also construct a value.
Clo deliberately omits defaults such as `{x = 0}` because JavaScript
only accepts that shorthand in a pattern. Bind the field first, then
choose a fallback with `(if (= width undefined) 100 width)`. This preserves
`null`, `false` and `0`.

A bare name selects a field with that name.
Write `{[key] value}` when the key comes from an expression. The name
`keys` has no special meaning, so `{:keys [x y]}` unpacks the array
stored in the property `keys` when used as a binding.

```clojure input
;; input
(defn unpack [{x y}, data, key]
  (decl [{:x left} | const = data,
         {a b :c d} | let = data,
         [head ...tail] | var = data.items,
         {id ...others} | const = data,
         {[key] value} | const = data])
  {x y left a b :c d :items [head ...tail] id ...others [key] value})
```
```javascript output
// output
function unpack({ x, y }, data, key) {
  const { x: left } = data;
  let { a, b, c: d } = data;
  var [head, ...tail] = data.items;
  const { id, ...others } = data;
  const { [key]: value } = data;
  return { x, y, left, a, b, c: d, items: [head, ...tail], id, ...others, [key]: value };
}
```

## Spread and optional access

`...items` is reader shorthand for `(... items)`. Use the full form to
spread a computed expression in a call, array or object. Both spellings
also emit rest bindings in patterns and parameter lists.

```clojure input
;; input
(consume ...items (... (more)))
(decl [copy | const = {...base (... (fields)) :items [0 ...items (... (more))]}])
```
```javascript output
// output
consume(...items, ...more());
const copy = { ...base, ...fields(), items: [0, ...items, ...more()] };
```

`get`, `get-in`, `call` and `call-in` share access steps. Write `.name`
for a property, `?.name` for an optional property, and an expression for
an index. A separate `?` makes the next step optional. At the end of a
call path, it makes the invocation optional. Thus `(call handler ? x)`
emits `handler?.(x)`.

```clojure input expression
;; input expression
(call-in obj [?.service .run ?] value)
```
```javascript output
// output
obj?.service.run?.(value)
```

---

```clojure input expression
;; input expression
(get-in (fetch) [?.rows ? (index) .name])
```
```javascript output
// output
fetch()?.rows?.[index()].name
```

Dotted names also accept `?.`, as in `obj?.service.run`. Access and call
forms compose without adding parentheses that would end a native optional
chain. A nullish receiver skips the rest of that chain, including computed
keys and call arguments. Method calls retain their receiver as `this`.
`set!` and `set-in!` use the same access forms for ordinary writes, but
reject optional chains as targets because JavaScript cannot assign to them.

## Regular expressions

Write `#"..."` for a JavaScript regex. Backslashes pass through to the
pattern, so `\d` matches a digit. Clo escapes bare slashes for the
JavaScript delimiter. Use `\"` for a quote inside the pattern.

Put native flags in one leading modifier group, as in `#"(?gi)item"`.
Clo passes alphabetic flags through unchanged, preserving their order.
JavaScript validates the flags and pattern, including duplicate flags and
invalid combinations. Use `new RegExp` for dynamic patterns or flags.

```clojure input
;; input
(decl [heading | const = #"(?m)^# "])
(decl [path | const = #"(?im)^item/\d+$"])
(decl [matches | const = #"(?gi)item"])
(decl [letters | const = #"(?v)[\p{ASCII}&&\p{Letter}]"])
(decl [empty | const = #""])
```
```javascript output
// output
const heading = /^# /m;
const path = /^item\/\d+$/im;
const matches = /item/gi;
const letters = /[\p{ASCII}&&\p{Letter}]/v;
const empty = /(?:)/;
```

## Browser interop

Use `=` and `not=` for strict equality and inequality. JavaScript also
accepts `==` and `!=` for loose comparisons. For example, a missing
property compares loosely equal to `null` because its value is `undefined`.

```clojure input expression
;; input expression
(&& (== previous null) (!= current null))
```
```javascript output
// output
((previous == null) && (current != null))
```

Inside functions, `| const` and `| let` declare block-scoped names. `| var` declares
a function-scoped name. A vector in any of these declarations destructures
an array, as in `(decl [[x y] | let = point])`.

An assignment can supply a value, as in `(clo/infix "||" cache.item (set! cache.item (load)))`.

```clojure input
;; input
(defn pixels | export async [url]
  (decl [response | const = (await (fetch url))])
  (when (! response.ok) (throw (new Error "capture failed")))
  (new Uint8Array (await (response.arrayBuffer))))
```
```javascript output
// output
export async function pixels(url) {
  const response = (await fetch(url));
  if ((!response.ok)) {
    throw new Error("capture failed");
  }
  return new Uint8Array((await response.arrayBuffer()));
}
```

Give each declaration its own keyword. A parameter default uses `=`.

```clojure input
;; input
(defn sum [xs, n = 0]
  (doseq [x xs]
    (decl [y | const = (+ x 1)])
    (set! n (+ n y)))
  n)
```

```javascript output
// output
function sum(xs, n = 0) {
  for (const x of xs) {
    const y = (x + 1);
    n = (n + y);
  }
  return n;
}
```

## Loops and statements

`doseq` uses `for...of`. Use `Object.entries` to iterate object keys and
values. `dotimes` starts at zero and tests its bound on each iteration.

```clojure input
;; input
(doseq [[name value] (Object.entries settings) :when value]
  (console.log name value))
```
```javascript output
// output
for (const [name, value] of Object.entries(settings)) {
  if (value) {
    console.log(name, value);
  }
}
```
