# Kotlin

Use `#clothe {:langs [:kt]}` in `Example.kt.clo` and run
`bb compile Example.kt.clo build`. For a fragment, run `bb compile kt example.clo`.
A shared module uses `:langs [:swift :kt]` and a filename without a target
extension, such as `Example.clo`.

## Table of Contents

- [Properties and functions](#properties-and-functions)
- [Classes and interfaces](#classes-and-interfaces)
- [Branches and iteration](#branches-and-iteration)

## Properties and functions

Write native types such as `Int`, `Long`, `String?` and `<List String>`.
Properties and locals default to `val`. Use `| var` for reassignment.
Use `return` in block bodies. Omit the result type for `Unit`.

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
for reference identity. A dollar sign in a Clothe string stays literal.

Use `str` to insert an expression into text.

```clojure input expression
;; input expression
(str "Total: " (+ x y))
```

```kotlin output
// output
"Total: ${(x + y)}"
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

## Branches and iteration

`case` emits Kotlin `when`. Each branch ends automatically. A `break`
inside a branch exits the enclosing loop. In a shared Swift and Kotlin
loop, omit Java's trailing `break`.

```clojure input statement
;; input statement
(doseq [n values
        :decl [r = (rem n 4)]]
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
