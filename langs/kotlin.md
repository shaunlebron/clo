# Kotlin

Use `#clo {:langs [:kt]}` in `Example.kt.clo` and run
`bb compile Example.kt.clo build`. For a fragment, run `bb compile kt example.clo`.
A shared module uses `:langs [:swift :kt]` and a filename without a target
extension, such as `Example.clo`.

## Table of Contents

- [Substitutions](#substitutions)
- [Properties and functions](#properties-and-functions)
- [Classes and interfaces](#classes-and-interfaces)
- [Constructors and callbacks](#constructors-and-callbacks)
- [Branches and iteration](#branches-and-iteration)

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:kt` as needed.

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
 (=== a b)     (clo/infix "===" a b)
 (!== a b)     (clo/infix "!==" a b)
 (and a b ...) (clo/infix "&&" a b ...)
 (or a b ...)  (clo/infix "||" a b ...)}
```

```clojure
{nil   null
 true  true
 false false
 bool  Boolean
 FIRST 0}
```

Use `null` for nullable values. The collection rows below assume
arrays or lists. `first` requires a nonempty collection.

Keep `bit-and`, `bit-or`, `bit-xor`, `bit-shift-left` and `bit-shift-right`
for Kotlin's infix `and`, `or`, `xor`, `shl` and `shr`. They form one
bitwise vocabulary. The suggested logical rows above emit `&&` and `||`;
`clo/infix "and"` and `clo/infix "or"` emit Kotlin bitwise operations.
Use `%` directly for Kotlin's remainder operator.

```clojure
{(inc x)    (clo/infix "+" x 1)
 (dec x)    (clo/infix "-" x 1)
 (min ...)  (minOf ...)
 (max ...)  (maxOf ...)
 (zero? x)  (clo/infix "==" x 0)
 (pos? x)   (clo/infix ">" x 0)
 (neg? x)   (clo/infix "<" x 0)
 (nil? x)   (clo/infix "==" x null)
 (some? x)  (clo/infix "!=" x null)
 (count xs) (get xs .size)
 (first xs) (get xs 0)}
```

These `str/` rows use Kotlin string functions.

```clojure
{(str/starts-with? s prefix) (call s .startsWith prefix)
 (str/ends-with? s suffix)   (call s .endsWith suffix)
 (str/includes? s part)      (call s .contains part)
 (str/trim s)                (call s .trim)
 (str/upper-case s)          (call s .uppercase)
 (str/lower-case s)          (call s .lowercase)}
```

## Properties and functions

Write native types such as `Int`, `Long`, `String?` and `<List String>`.
Properties and locals default to `val`. Use `| var` for reassignment.
Use `return` in block bodies. Omit the result type for `Unit`.

Use `u` or `U` for unsigned integers and `uL` or `UL` for unsigned
longs. Clo preserves the base, digit separators and suffix.

```clojure input
;; input
(decl [count: UInt = 0u,
       mask: UInt = 0xFF_00U,
       flags: ULong = 0b1010uL,
       size: ULong = 1_024UL])
```

```kotlin output
// output
val count: UInt = 0u
val mask: UInt = 0xFF_00U
val flags: ULong = 0b1010uL
val size: ULong = 1_024UL
```

Function modifiers pass through in source order. Use `decl` for an `expect`
signature in common code and `defn` for its `actual` implementation in a
platform source set. An empty `defn` emits `{}`. Use `decl` for `external`
functions and abstract class methods too. Interface methods without
statements can omit `decl`.

```clojure input
;; input
(decl vibrate | expect [duration: Int])
```

```kotlin output
// output
expect fun vibrate(duration: Int)
```

```clojure input
;; input
(defn vibrate | actual [duration: Int]
  (device.vibrate duration))
```

```kotlin output
// output
actual fun vibrate(duration: Int) {
  device.vibrate(duration)
}
```

```clojure input
;; input
(package demo)

(decl [limit: Int | private const = 10])

(defn title: String [name: String?, fallback: String = "Guest"]
  (return (?: (call name ?.trim) fallback)))
```

```kotlin output
// output
package demo

private const val limit: Int = 10

fun title(name: String?, fallback: String = "Guest"): String {
  return (name?.trim() ?: fallback)
}
```

A direct path can use `?.`. Compare strings with `=` for content or `===`
for reference identity. A dollar sign in a Clo string stays literal.

Use `str` to insert an expression into text.

```clojure input expression
;; input expression
(str "Total: " (clo/infix "+" x y))
```

```kotlin output
// output
"Total: ${(x + y)}"
```

Compare nullable values directly with `null` so Kotlin can smart cast
a stable binding in the branch.

```clojure input expression
;; input expression
(clo/infix "&&" (clo/infix "==" previous null) (clo/infix "!=" current null))
```
```kotlin output
// output
((previous == null) && (current != null))
```

## Classes and interfaces

List implemented interfaces after a colon. Mark implementations with
`override`. Call a constructor by its name. Use `defobject` for a
singleton with methods called through the object name.

```clojure input
;; input
(definterface Sink
  (write [line: String]))

(defclass Buffer : Sink
  [lines: <MutableList String> = (mutableListOf)]
  (write | override [line: String]
    (lines.add line)))

(defobject Factory
  (make: Sink [] (return (Buffer))))
```

```kotlin output
// output
interface Sink {
  fun write(line: String)
}

class Buffer : Sink {
  val lines: MutableList<String> = mutableListOf()
  override fun write(line: String) {
    lines.add(line)
  }
}

object Factory {
  fun make(): Sink {
    return Buffer()
  }
}
```

## Constructors and callbacks

Use `:constructor` for primary parameters. A parameter with `val` or
`var` becomes a property. Use `:extends` for a superclass call, then
list interfaces after the colon. Place initialization statements in
`(init ...)`. An ordinary field vector still declares body properties.

Use `[ready: Boolean | @Volatile private var = false]` to keep a field
name first. Kotlin also accepts `private @Volatile var`. Clo preserves
the order. Keep declaration annotations after the pipe.

Write `(fn: Unit [String])` for
a function type, `this::report` for a bound reference and `(fn [s] ...)`
for a lambda. Its last expression supplies the value. For an anonymous
object, pass an interface name or a superclass call to `object`.

```clojure input
;; input
(defclass Job :constructor [report: (fn: Unit [String]) | private val]
  :extends (Thread)
  [message: String | @Volatile private lateinit var]

  (init (set! message "ready"))

  (run | @Synchronized override []
    (try
      (report message)
      (catch Exception e (report (e.toString)))
      (finally (set! message "done")))))

(defn task: Runnable []
  (return (object Runnable
            (run | override []
              (call (Job (fn [s] (println s))) .run)))))
```

```kotlin output
// output
class Job(private val report: (String) -> Unit) : Thread() {
  @Volatile private lateinit var message: String

  init {
    message = "ready"
  }

  @Synchronized override fun run() {
    try {
      report(message)
    } catch (e: Exception) {
      report(e.toString())
    } finally {
      message = "done"
    }
  }
}

fun task(): Runnable {
  return object : Runnable {
    override fun run() {
      Job({ s -> println(s) }).run()
    }
  }
}
```

## Branches and iteration

`case` emits Kotlin `when`. Each branch ends automatically. A `break`
inside a branch exits the enclosing loop. In a shared Swift and Kotlin
loop, omit Java's trailing `break`.

```clojure input statement
;; input statement
(doseq [n values
        :decl [r = (clo/infix "%" n 4)]]
  (case r
    0, 2 (even n)
    (odd n)))
```

```kotlin output
// output
for (n in values) {
  val r = (n % 4)
  when (r) {
    0, 2 -> {
      even(n)
    }
    else -> {
      odd(n)
    }
  }
}
```
