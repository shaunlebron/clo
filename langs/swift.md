# Swift

Swift uses [shared expressions](_common.md) with Sqwift syntax for calls, signatures and structs. Use `#clo {:langs [:swift]}` for a module or run `bb compile swift example.swift.clo` for a fragment.

## Table of Contents

- [Native operators](#native-operators)
- [Substitutions](#substitutions)
- [Types, values and bindings](#types-values-and-bindings)
- [Argument labels and access paths](#argument-labels-and-access-paths)
- [Function signatures](#function-signatures)
- [Closures and overloads](#closures-and-overloads)
- [Structs, classes and enums](#structs-classes-and-enums)
- [Patterns and iteration](#patterns-and-iteration)
- [Conditional queries](#conditional-queries)
- [Conditional compilation](#conditional-compilation)
- [Fragment emission](#fragment-emission)
  - [Control flow](#control-flow)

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
 "==="  {:infix 2}
 "!=="  {:infix 2}
 "&"    {:infix 2}
 "|"    {:infix 2}
 "<<"   {:infix 2}
 ">>"   {:infix 2}
 "^"    {:infix 2}
 "??"   {:infix 2}
 "+="   {:infix 2 :statement :only}
 "-="   {:infix 2 :statement :only}
 "*="   {:infix 2 :statement :only}
 "/="   {:infix 2 :statement :only}
 "%="   {:infix 2 :statement :only}
 "&="   {:infix 2 :statement :only}
 "|="   {:infix 2 :statement :only}
 "^="   {:infix 2 :statement :only}
 "<<="  {:infix 2 :statement :only}
 ">>="  {:infix 2 :statement :only}
 "&+="  {:infix 2 :statement :only}
 "&-="  {:infix 2 :statement :only}
 "&*="  {:infix 2 :statement :only}
 "&<<=" {:infix 2 :statement :only}
 "&>>=" {:infix 2 :statement :only}
 "&+"   {:infix 2}
 "&-"   {:infix 2}
 "&*"   {:infix 2}
 "&<<"  {:infix 2}
 "&>>"  {:infix 2}
 "~"    {:prefix true}
 "__!"  {:token "!" :postfix true}}
```

Compound assignments emit the native operation directly. The target and
value each appear once; `set!` remains ordinary assignment.

```clojure input statement
;; input statement
(+= (get counts (nextIndex)) amount)
```

```swift output
// output
counts[nextIndex()] += amount
```

Compound assignments are statements and cannot supply a value.

```clojure input expression
;; input expression
(__! value)
```

```swift output
// output
(value!)
```

```clojure input expression
;; input expression
(&+ left right)
```

```swift output
// output
(left &+ right)
```

`(__! value)` force-unwraps an optional and traps if it is nil.
Bang-suffixed symbols retain their existing reader behavior.

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:swift` as needed.

Native operators above are callable without substitution rows. Optional
aliases use explicit rows; replacement bodies use final native spellings.

Suggested mutation aliases follow the [update-function naming rule](../LANGUAGE.md#mutation-names).
Choose these rows explicitly; the aliases are not compiler built-ins.

```clojure
{(div! x n)             (/= x n)
 (rem! x n)             (%= x n)
 (bit-and! x n)         (&= x n)
 (bit-or! x n)          (|= x n)
 (bit-xor! x n)         (^= x n)
 (bit-shift-left! x n)  (<<= x n)
 (bit-shift-right! x n) (>>= x n)}
```

These assignments are statement-only. No `inc!` or `dec!` row is suggested
because this target has no native prefix increment or decrement operator.

```clojure
{(not a)       (! a)
 (= a b)       (== a b)
 (not= a b)    (!= a b)
 (and a b ...) (&& a b ...)
 (or a b ...)  (|| a b ...)}
```

```clojure
{nil    nil
 true   true
 false  false
 bool   Bool
 int    Int
 float  Float
 double Double
 void   Void
 FIRST  0}
```

Use native Swift type names directly, or declare the aliases above in
the module header. Clo does not supply implicit type aliases.
Use `nil` for optionals. The collection rows below assume arrays.
`first` returns an optional, including `nil` for an empty array.

```clojure
{(inc x)    (+ x 1)
 (dec x)    (- x 1)
 (min ...)  (min ...)
 (max ...)  (max ...)
 (zero? x)  (== x 0)
 (pos? x)   (> x 0)
 (neg? x)   (< x 0)
 (nil? x)   (== x nil)
 (some? x)  (!= x nil)
 (count xs) (get xs .count)
 (first xs) (get xs .first)}
```

These `str/` rows use Swift `String` methods.

```clojure
{(str/starts-with? s prefix) (call s .hasPrefix prefix)
 (str/ends-with? s suffix)   (call s .hasSuffix suffix)
 (str/includes? s part)      (call s .contains part)
 (str/upper-case s)          (call s .uppercased)
 (str/lower-case s)          (call s .lowercased)}
```

## Types, values and bindings

Use `str` to assemble text. Swift emits interpolation for each expression.
An ordinary string contains literal text. Write `\\(` for a literal
backslash followed by a parenthesis.
The `===` and `!==` rows use object identity; `is` retains its type-test handler.

```clojure input
;; input
(decl [message | let = (str "Open " host "? Total: " (+ subtotal tax))])
(when (&& (=== current conn) (!== current old) (is value [String]))
  (show message))
```

```swift output
// output
let message = "Open \(host)? Total: \((subtotal + tax))"
if ((current === conn) && (current !== old) && (value is [String])) {
  show(message)
}
```

Use `(decl [x | let = value])` for a constant and `(decl [x | var = value])` for a variable.

A vector holds array elements and a map holds dictionary entries. Write
`(x, y)` for a tuple and `(:x x, :y y)` for a labeled tuple. The first
comma follows the first element, including its label. A later comma in
`(f x, y)` leaves the call intact. The explicit `tuple` form and quoted
literal tuples also work. A string in type position passes through as Swift type syntax.

```clojure input
;; input
(import Foundation)
(deftypealias Words (:breathIn String, :breathOut String))
(decl [words: {String Words} | let = {},
       points: [(Int, Int)] | let = [(1, 2) (3, 4)],
       language: String? | var = nil,
       ids: <Set Int> | let = (<Set Int>)])
```

```swift output
// output
import Foundation
typealias Words = (breathIn: String, breathOut: String)
let words: [String: Words] = [:]
let points: [(Int, Int)] = [(1, 2), (3, 4)]
var language: String? = nil
let ids: Set<Int> = Set<Int>()
```

Each `decl` group requires `| let` or `| var`. The compiler does not choose
mutability for a storage declaration.

```clojure input
;; input
(defn next: Int [n: Int]
  (decl [step | let = 1,
         value | var = n])
  (set! value (+ value step))
  value)
```

```swift output
// output
func next(n: Int) -> Int {
  let step = 1
  var value = n
  value = (value + step)
  return value
}
```

Compare an optional with `nil` to test whether it holds a value.
An optional containing `false` still has a value.

```clojure input expression
;; input expression
(&& (== previous nil) (!= current nil))
```
```swift output
// output
((previous == nil) && (current != nil))
```

## Argument labels and access paths

Keywords label the following argument. The same rule covers constructors, ordinary functions and dotted method calls.
Prefer `obj?.foo` and `(obj?.foo x)` for a named receiver. Use
`(get (fetch) ?.foo)` or `(call (fetch) ?.foo x)` for a computed receiver. A trailing dot marks an enum constructor.
`get`, `call` and `set!` take one selector. The `-in` variants take a path
with optional `?` and forced `!` steps. Only `call-in` permits those markers
after the final selector.

```clojure input expression
;; input expression
(cross.scaledWidth :by 2)
```

```swift output
// output
cross.scaledWidth(by: 2)
```

---

```clojure input expression
;; input expression
(call (fetch) ?.refresh 1)
```

```swift output
// output
fetch()?.refresh(1)
```

---

```clojure input expression
;; input expression
(call-in app [?.controllers "main" ?.refresh] 1)
```

```swift output
// output
app?.controllers["main"]?.refresh(1)
```

## Function signatures

Keep external labels before the local parameter name. Put `inout`,
`borrowing` or `consuming` around a parameter type. Use `fn` for a
function type. Its attributes prefix the whole function type. Place
`:async` and `:throws` at the end of the parameter vector.

```clojure input
;; input
(defn register [_ handler: @escaping @Sendable (fn: Void [(inout Int) :async :throws])])
```

```swift output
// output
func register(_ handler: @escaping @Sendable (inout Int) async throws -> Void) {}
```

Sqwift signatures use the parameter name as the default label. Prefix a name with
`_` to omit its label or a keyword to change it. Put the result type after the
name of a function, method or protocol requirement. Omit it for no result.

Put `=` and a default expression after one parameter’s type in a function,
method or initializer. Declare that parameter separately from grouped names.
Closures and protocol requirements cannot declare defaults.

```clojure input
;; input
(defn square: Int [_ x: Int = 2] (* x x))
```

```swift output
// output
func square(_ x: Int = 2) -> Int {
  return (x * x)
}
```

By default a parameter without an explicit label uses its name at the call site.

```clojure input
;; input
(defn twice: Int [x: Int] (+ x x))
```

```swift output
// output
func twice(x: Int) -> Int {
  return (x + x)
}
```

Write function modifiers in source order after the pipe. Swift puts
`async`, `throws` and `rethrows` after the parameters, before the result.

```clojure input
;; input
(defn load: Int | public nonisolated async throws [] 42)
```

```swift output
// output
public nonisolated func load() async throws -> Int {
  return 42
}
```

To omit argument labels by default, start a module with
`#clo {:langs [:swift] :opts {:swift {:auto-arg-labels? false}}}`.
This applies to functions, methods, initializers and protocol requirements.
Explicit labels take precedence. Write `:x x: Int` to keep the label `x`.
Closures and calls are unchanged.

## Closures and overloads

Write one `defn` per overload. Anonymous closures and function types put
the result type on `fn`, before any captures and parameters. Closure
parameters have no external labels. Swift supplies the positional names
`$0`, `$1` and so on for shorthand closures. A single expression
can return implicitly. Use `return` or an explicit result type for a closure
with several statements.

```clojure input
;; input
(defn answer: Int [] 42)
(defn answer: String [_ text: String] text)
(decl [doubled | let = (numbers.map #(* % 2)),
       addOne | let = (fn: Int [x: Int] (+ x 1))])
```

```swift output
// output
func answer() -> Int {
  return 42
}
func answer(_ text: String) -> String {
  return text
}
let doubled = numbers.map({ ($0 * 2) })
let addOne = { (x: Int) -> Int in return (x + 1) }
```

Use `fnc` to put captures before the parameters. Separate captures with
commas and omit their types. Write `name | weak` or `name | unowned` for a
non-owning capture. An initializer such as `target | weak = self.delegate`
runs when the closure is created. An empty capture vector emits no list.
Swift can still capture other names implicitly. Replace `fn :captures [[:weak self]]`
with `fnc [self | weak]`.

```clojure input expression
;; input expression
(fnc [self | weak, prefix] [value]
  (self?.update prefix value))
```

```swift output
// output
{ [weak self, prefix] value in self?.update(prefix, value) }
```

## Structs, classes and enums

Put Swift declaration attributes first after the pipe,
as in `[count: Int | @MainActor private var = 0]`. Keep type attributes
such as `@escaping` directly before the function type.

```clojure input
;; input
(defclass Canvas | @MainActor : NSView []
  (draw | @objc override [_ dirtyRect: NSRect]
    (super.draw dirtyRect)))
```

```swift output
// output
@MainActor class Canvas: NSView {
  @objc override func draw(_ dirtyRect: NSRect) {
    super.draw(dirtyRect)
  }
}
```

The same member declarations work in classes, structs and enums. The
experimental forms `defprotocol`, `extension` and `defactor` reuse this syntax.
Use `swift*` for observers, setters, subscripts and
other declarations without a dedicated form. [Cross](../test/prayer.swift.clo)
and [TouchesView](../test/touches.swift.clo) show native integration.

```clojure input
;; input
(defenum Reply [:case empty, :case (message. :code Int :text String)])
```

```swift output
// output
enum Reply {
  case empty
  case message(code: Int, text: String)
}
```

The field vector declares stored properties. Choose `| let` or `| var`
explicitly, as in `[x y: Int | var]`, and
`| static` on methods and computed properties. Swift supplies the memberwise
initializer. The optional `:` header lists conformances. Put `=` before a
stored property's initializer or an enum case's raw value. A name after
`=` is a value, so it cannot be mistaken for the next field.

```clojure input
;; input
(defstruct Sizes [height: Int | static let = 10, width: Int | var = 5])
(defenum Mode: String [:case auto = "Auto", :case manual = "Manual"])
```

```swift output
// output
struct Sizes {
  static let height: Int = 10
  var width: Int = 5
}
enum Mode: String {
  case auto = "Auto"
  case manual = "Manual"
}
```

---

```clojure input
;; input
(defstruct Cross: Equatable [beamHalf beamY: CGFloat | let]
  (swift/prop width: CGFloat (* 2 beamHalf))
  (scaledWidth: CGFloat [:by factor: CGFloat] (* width factor))
  (at: Cross | static [height: CGFloat]
    (Cross :beamHalf (/ height 4) :beamY (/ height 2))))
```

```swift output
// output
struct Cross: Equatable {
  let beamHalf: CGFloat
  let beamY: CGFloat
  var width: CGFloat {
    return (2 * beamHalf)
  }
  func scaledWidth(by factor: CGFloat) -> CGFloat {
    return (width * factor)
  }
  static func at(height: CGFloat) -> Cross {
    return Cross(beamHalf: (height / 4), beamY: (height / 2))
  }
}
```

Use `swift/prop` for a property with a body. A shorthand getter returns its
last expression. Explicit `get` and `set` bodies can contain several statements.
To index a collection in a getter, write `(get (get items 0))`. The outer
`get` introduces the accessor. Protocol requirements use `:get` or `:get :set`.

Put `=` before an observed property's initial value. Use `willSet` and
`didSet` to observe writes. Setters and observers may name their argument
in a one-element vector. Stored fields can use `| weak var` for a weak
reference and `| (private set) var` for a private setter.

Write a modifier with an argument as `| (name argument)`. Setter visibility
accepts `private`, `fileprivate`, `internal`, `package` and `public`.
Use `| (unowned unsafe)` or `| (nonisolated unsafe)` for the corresponding
Swift modifiers. When a getter returns a single name after modifiers,
use an explicit getter, as in `(swift/prop size: Int | public (get n))`.

```clojure input
;; input
(defclass Meter [count: Int | (private set) var = 0]
  (swift/prop value: Int = 0
    (didSet (set! count (+ count 1))))
  (swift/prop doubled: Int
    (get (* value 2))
    (set [amount]
      (set! value (/ amount 2)))))
```

```swift output
// output
class Meter {
  private(set) var count: Int = 0
  var value: Int = 0 {
    didSet {
      count = (count + 1)
    }
  }
  var doubled: Int {
    get {
      return (value * 2)
    }
    set(amount) {
      value = (amount / 2)
    }
  }
}
```

## Patterns and iteration

Pattern vectors put `| let` or `| var` after the pattern to choose how
captured names bind. A trailing dot marks an enum constructor.
In a `match` pattern, `~name` compares an existing value. A type after `:`
tests the value at the start of a pattern or casts the preceding pattern.

```clojure input statement
;; input statement
(doseq [:case [(message. code text) | let] replies :when (== code 200)]
  (print text))
```

```swift output
// output
for case .message(let code, let text) in replies where (code == 200) {
  print(text)
}
```

In `case` and `match`, separate alternatives with commas. Patterns in the
same arm must bind the same names with matching types.

```clojure input statement
;; input statement
(match point [(~expected y) | let], [(~fallback y) | let] (print y) (print "Other"))
```

```swift output
// output
switch point {
case (expected, let y), (fallback, let y): print(y)
default: print("Other")
}
```

## Conditional queries

Guards use flat conditions up to `:else`. Other conditionals take one expression
or a query vector. Each section preserves the visibility of earlier bindings.
Use `:decl` for optional bindings and `:case` for pattern matching. Both use
declaration vectors with native modifiers after `|` and a source after `=`.
Separate optional bindings with commas. Only an optional binding may omit
`=` to unwrap an existing name, as in `[window | let]`. In ordinary storage,
omitting an initializer keeps the declaration uninitialized.

```clojure input statement
;; input statement
(guard :decl [window | let,
              screen | let = window.screen]
  :when screen.isVisible
  :else (return))
```

```swift output
// output
guard let window, let screen = window.screen, screen.isVisible else {
  return
}
```

---

```clojure input statement
;; input statement
(when [:case [text: String | let = item] :when (! text.isEmpty)]
  (print text))
```

```swift output
// output
if case let text as String = item, (!text.isEmpty) {
  print(text)
}
```

## Conditional compilation

Use `##(if ...)` for two alternatives and `##(when ...)` for one or more
forms. Group a branch with `do`. Indent two spaces from the opening `(`.
These directives work at file scope, among members and in function bodies.
Swift selects the branch at compile time. `#(...)` still reads a closure.

Combine flags with `and`, `or` and `not`. Swift also accepts `os`, `arch`,
`canImport`, `targetEnvironment`, `hasFeature` and `hasAttribute` tests.

```clojure input
;; input
##(when (canImport UIKit)
    (import UIKit))
(defn verbose: Bool []
  ##(if (|| DEBUG (targetEnvironment simulator))
      true
      false))
```

```swift output
// output
#if canImport(UIKit)
import UIKit
#endif
func verbose() -> Bool {
  #if (DEBUG || targetEnvironment(simulator))
  return true
  #else
  return false
  #endif
}
```

## Fragment emission

Top-level Swift code may mix declarations and statements. Compile a file with
`bb compile langs/swift.clj file.swift.clo` from the Clo directory.
Write `(draw | @objc override [_ rect: NSRect] ...)` for an attributed method. Use `@(name args...)`
for attributes with arguments.
For example, `(defn start: Bool | @(available iOS 17.0 *) @discardableResult [] true)`
emits both attributes before the function. The target Swift compiler checks availability, types and overloads.

A simple expression `if` emits a ternary. Conditional queries work in
statements and in the final `if` or `cond` of a result-bearing function.
Use explicit `return` in `case` and `match` arms that exit a function.
Nested query expressions and arbitrary switch expressions have no settled
lowering. Use raw Swift for generic constraints and advanced switch clauses.
The Swift dialect does not provide a module loader or a Swift package build.

### Control flow

```clojure input statement
;; input statement
(repeat (step) :while ready)
```

```swift output
// output
repeat {
  step()
} while ready
```

---

```clojure input statement
;; input statement
(if ready (draw) (clear))
```

```swift output
// output
if ready {
  draw()
} else {
  clear()
}
```
