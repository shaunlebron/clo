# Lua

Use `:lua` for Lua scripts. Like Fennel, a function can close over locals
and return several values. Prefer Clothe's `defn`, `set!`, `get`
and `doseq`. A file-level binding or `defn` is local to the chunk by
default. Use `| global` for callbacks the host looks up by name.

## Table of Contents

- [Tables and methods](#tables-and-methods)
- [Patterns](#patterns)
- [Functions and callbacks](#functions-and-callbacks)
- [Iteration](#iteration)

## Tables and methods

Vectors create one-based tables. Map keys, including keywords, become
explicit table keys. A dot calls a plain function. A colon passes the
receiver as `self`. Write `(camera:Apply pitch)` for a direct call or
`(call (get-camera) :Apply pitch)` for a computed receiver. Only the
selector in `call` has this meaning. `(get camera :Apply)` indexes the
string key `"Apply"`.

```clojure input
;; input
(decl [angles = [0 90 180],
       camera = {:pitch 0}])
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

`nil?` checks for `nil`. A field set to `false` still passes `some?`.

```clojure input expression
;; input expression
(and (nil? previous) (some? current))
```
```lua output
-- output
((previous == nil) and (current ~= nil))
```

## Patterns

Use `#"..."` for the shared pattern grammar. Clothe translates it to a Lua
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
(decl [[a b] = (pair)])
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

Bindings default to local. Use
`| const` for a constant local in Lua 5.4 or later.

```clojure input
;; input
(decl [x | const = 1,
       y = 2])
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
