# Lua

Use `:lua` for Lua scripts. Like Fennel, a function can close over locals
and return several values. Prefer Clo's `defn`, `set!`, `get`
and `doseq`. A file-level binding or `defn` is local to the chunk by
default. Use `| global` for callbacks the host looks up by name.

## Table of Contents

- [Native operators](#native-operators)
- [Substitutions](#substitutions)
- [Tables and methods](#tables-and-methods)
- [Patterns](#patterns)
- [Functions and callbacks](#functions-and-callbacks)
- [Iteration](#iteration)

## Native operators

This declaration is the source of truth for native callable operators.
See the [operator declaration format](_common.md#native-operator-declarations).

```edn operators
{"not"     {:prefix true :logical :not}
 "+"       {:infix :chain :associativity :left}
 "-"       {:prefix true :infix :chain :associativity :left}
 "*"       {:infix :chain :associativity :left}
 "/"       {:infix :chain :associativity :left}
 "%"       {:infix 2}
 "=="      {:infix 2 :condition true}
 "~="      {:infix 2 :condition true}
 "<"       {:infix 2 :condition true}
 "<="      {:infix 2 :condition true}
 ">"       {:infix 2 :condition true}
 ">="      {:infix 2 :condition true}
 "and"     {:infix :chain :associativity :left :condition true :logical :and}
 "or"      {:infix :chain :associativity :left :condition true :logical :or}
 "^"       {:infix :chain :associativity :right :signed-operands true}
 "lua/len" {:prefix true :token "#"}}
```

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:lua` as needed.

Native operators above are callable without substitution rows. Optional
aliases use explicit rows; replacement bodies use final native spellings.

```clojure
{(= a b)    (== a b)
 (not= a b) (~= a b)}
```

The `^` call emits [native exponentiation](https://www.lua.org/manual/5.4/manual.html#3.4.1).
Chains associate to the right: `(^ 2 3 2)` is `512`. Nest the left
call to compute `64`: `(^ (^ 2 3) 2)`. Negative bases remain
grouped, so `(^ -2 2)` is `4`.

```clojure
{nil   nil
 true  true
 false false
 FIRST 1}
```

For sequences, `lua/len` emits Lua's `#` operator. Use it on dense,
one-based tables. Missing keys read as `nil`.

```clojure
{(inc x)    (+ x 1)
 (dec x)    (- x 1)
 (min ...)  (math.min ...)
 (max ...)  (math.max ...)
 (zero? x)  (== x 0)
 (pos? x)   (> x 0)
 (neg? x)   (< x 0)
 (nil? x)   (== x nil)
 (some? x)  (~= x nil)
 (count xs) (lua/len xs)
 (first xs) (get xs 1)}
```

The last argument to `string.find` makes the search literal. Lua's case
conversion works on bytes and follows the current locale.

```clojure
{(str/starts-with? s prefix) (== (string.find s prefix 1 true) 1)
 (str/includes? s part)      (~= (string.find s part 1 true) nil)
 (str/upper-case s)          (string.upper s)
 (str/lower-case s)          (string.lower s)}
```

## Tables and methods

Vectors create one-based tables. Map keys, including keywords, become
explicit table keys. A dot calls a plain function. A colon passes the
receiver as `self`. Write `(camera:Apply pitch)` for a direct call or
`(call (get-camera) :Apply pitch)` for a computed receiver. Only the
selector in `call` has this meaning. `(get camera :Apply)` indexes the
string key `"Apply"`.

```clojure input
;; input
(decl [angles | local = [0 90 180],
       camera | local = {:pitch 0}])
(set! camera.pitch (get angles 2))
(camera:Apply camera.pitch)
```
```lua output
-- output
local angles = {0, 90, 180}
local camera = {["pitch"] = 0}
camera.pitch = angles[2]
camera:Apply(camera.pitch)
```

---

`str` uses `tostring` on expressions so a single argument also yields text.

```clojure input expression
;; input expression
(str "Total: " (+ x y))
```

```lua output
-- output
("Total: " .. tostring((x + y)))
```

Compare a field with `nil` to distinguish a missing field from one set to `false`.

```clojure input expression
;; input expression
(and (== previous nil) (~= current nil))
```
```lua output
-- output
((previous == nil) and (current ~= nil))
```

## Patterns

Use `#"..."` for the shared pattern grammar. Clo translates it to a Lua
string at compile time. Ordinary strings keep Lua's own pattern syntax.
For example, `"%b()"` matches balanced parentheses. To search for literal
text, pass `true` as the fourth argument to `string.find`.

```clojure input
;; input
(string.match text #"^\w+\s+\d+%$")
(string.find text #"\r?\n")
(string.match text #"[a-z]+-\d+\.")
(string.match text "%b()")
(string.find text "." 1 true)
```
```lua output
-- output
string.match(text, "^[%w_]+%s+%d+%%$")
string.find(text, "\r?\n")
string.match(text, "[a-z]+%-%d+%.")
string.match(text, "%b()")
string.find(text, ".", 1, true)
```

Use this subset for ASCII text. Lua matches bytes and uses the current
locale for character classes.

- `\d`, `\s` and `\w` and their uppercase complements map to Lua classes.
  `\w` includes the underscore. A dot excludes CR and LF.
- Use `\r`, `\n`, `\t` and backslash escapes for regex punctuation.
- Bracket sets support letters, digits, underscores, spaces, ranges and
  leading `^` for negation.
- Use `^` at the start, `$` at the end and `*`, `+` or `?` on a single atom.
  Groups, modifiers, alternation and counted or lazy repetitions are
  unsupported.

## Functions and callbacks

Use `(decl [x | local = value])` for a mutable binding and `(decl [x | local const = value])` for
an immutable binding on Lua 5.4 or later.

Write `(x, y)` as a function result or the value of a multiple assignment.
Lua returns the values separately. An explicit `(return x, y)` does the same.
Use `(return (pair))` to forward all results of a call.

```clojure input
;; input
(defn pair []
  (decl [[x y] | local = (1, 2)])
  (y, x))
(decl [[a b] | local = (pair)])
```
```lua output
-- output
local function pair()
  local x, y = 1, 2
  return y, x
end
local a, b = pair()
```

---

```clojure input
;; input
(defn check-swim | global []
  (decl [start | local = (os.clock)])
  (fn []
    (if (< (- (os.clock) start) 2) 1 6)))
```
```lua output
-- output
function check_swim()
  local start = os.clock()
  return function()
    if ((os.clock() - start) < 2) then
      return 1
    else
      return 6
    end
  end
end
```

Choose `| local` explicitly, or `| global` for module globals. Use
`| local const` for a constant local in Lua 5.4 or later.

```clojure input
;; input
(decl [x | local const = 1,
       y | local = 2])
(print x y)
```

```lua output
-- output
local x <const> = 1
local y = 2
print(x, y)
```

## Iteration

```clojure input statement
;; input statement
(repeat (step) :until done)
```

```lua output
-- output
repeat
  step()
until done
```

`dotimes` counts from zero. `doseq` uses `ipairs` for a single value
binding. A vector captures results from an explicit iterator such as
`(pairs table)` or `(ipairs table)`. Lua has no native `continue`.

```clojure input
;; input
(doseq [[index angle] (ipairs angles) :when (> angle 0)]
  (print index angle))
```
```lua output
-- output
for index, angle in ipairs(angles) do
  if (angle > 0) then
    print(index, angle)
  end
end
```
