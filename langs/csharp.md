# C#

C# modules use `:cs`. Fields live in vectors, methods and nested types stay
in source order, and locals use `decl`. Use
`(decl [n: int | const = 3])` for a typed compile-time constant.
The return type follows the method name.

## Table of Contents

- [Native operators](#native-operators)
- [Substitutions](#substitutions)
- [Attributes and numbers](#attributes-and-numbers)
- [Fields and parameters](#fields-and-parameters)
- [LINQ queries](#linq-queries)
- [Expressions](#expressions)
- [Statements](#statements)
- [Properties and methods](#properties-and-methods)
- [Modules](#modules)

## Native operators

This declaration is the source of truth for native callable operators.
See the [operator declaration format](_common.md#native-operator-declarations).

```edn operators
{"!"    {:prefix true :logical :not}
 "+"    {:prefix true :infix :chain :associativity :left :grouping :left}
 "-"    {:prefix true :infix 2}
 "*"    {:infix 2}
 "/"    {:infix 2}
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
 "^"    {:infix 2}
 "~"    {:prefix true}
 "??"   {:infix 2}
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
 ">>>=" {:infix 2 :statement true}
 ">>"   {:infix 2}
 ">>>"  {:infix 2}
 "??="  {:infix 2 :statement true}
 "__!"  {:token "!" :postfix true}}
```

Compound assignments emit the native operation directly. The target and
value each appear once; `set!` remains ordinary assignment.

```clojure input statement
;; input statement
(+= (get counts (NextIndex)) amount)
```

```csharp output
// output
counts[NextIndex()] += amount;
```

Prefix calls use the bare operator; postfix calls put `__` before it.
Statements omit expression parentheses.

```clojure input expression
;; input expression
(++ count)
```

```csharp output
// output
(++count)
```

```clojure input expression
;; input expression
(__++ count)
```

```csharp output
// output
(count++)
```

```clojure input statement
;; input statement
(__-- count)
```

```csharp output
// output
count--;
```

```clojure input expression
;; input expression
(__! value)
```

```csharp output
// output
(value!)
```

`(__! value)` suppresses nullable-analysis warnings; it performs no runtime check.
Bang-suffixed symbols retain their existing reader behavior.

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:cs` as needed.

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
 (= a b)       (== a b)
 (not= a b)    (!= a b)
 (and a b ...) (&& a b ...)
 (or a b ...)  (|| a b ...)}
```

```clojure
{nil   null
 true  true
 false false
 bool  bool
 FIRST 0}
```

Use `is null` to avoid overloaded equality. The collection rows below
assume arrays. `first` requires a nonempty array.

```clojure
{(inc x)    (+ x 1)
 (dec x)    (- x 1)
 (min a b)  (System.Math.Min a b)
 (max a b)  (System.Math.Max a b)
 (zero? x)  (== x 0)
 (pos? x)   (> x 0)
 (neg? x)   (< x 0)
 (nil? x)   (is x null)
 (some? x)  (! (is x null))
 (count xs) (get xs .Length)
 (first xs) (get xs 0)}
```

Use ordinal comparisons for literal prefixes and suffixes.

```clojure
{(str/starts-with? s prefix) (call s .StartsWith prefix System.StringComparison.Ordinal)
 (str/ends-with? s suffix)   (call s .EndsWith suffix System.StringComparison.Ordinal)
 (str/includes? s part)      (call s .Contains part)
 (str/trim s)                (call s .Trim)
 (str/upper-case s)          (call s .ToUpperInvariant)
 (str/lower-case s)          (call s .ToLowerInvariant)}
```

## Attributes and numbers

Put C# attribute groups first after the pipe, as in
`[count: int | #[Obsolete] private static]`. Stacked groups retain their
order. Attributes describe metadata
for any consumer, including Unity, analyzers and native interop. `#[Out]`
describes marshaling. Only the parameter mode `(out T)` requires `out` at
the call site.

## Fields and parameters

Declaration modifiers follow the type. A parameter takes at most one
passing mode after `:`, one of `ref`, `ref-readonly`, `in` and `out`.
Keep `| this`, `| scoped` and `| params` after the type. Adjacent names
can share a type. Use `=` for a single field initializer or parameter default.
In array types, each comma adds a dimension. Nest vectors for jagged arrays.

```clojure input
;; input
(defclass Sample
  [width height: int | readonly, pixels: [float,,]]
  (decl Read: void | #[(DllImport "Camera")] static extern [data: [byte] | #[In], frame: (out Frame)]))
```
```csharp output
// output
class Sample {
  readonly int width, height;
  float[,,] pixels;
  [DllImport("Camera")]
  static extern void Read([In] byte[] data, out Frame frame);
}
```

## LINQ queries

Use `for` to produce a query and `doseq` to run a loop. Each binding
introduces a `from` clause, optionally with a type after `:`. Each
`:when` filters the bindings in scope. The result expression supplies
`select`. Include `(using System.Linq)` for standard LINQ operators.

```clojure input expression
;; input expression
(for [team teams :when team.Active
      user team.Users :when user.Visible]
  user.Name)
```
```csharp output
// output
(from team in teams where team.Active from user in team.Users where user.Visible select user.Name)
```

After a range binding, `:decl` introduces one LINQ `let` clause per
group. Each group requires a simple name and an initializer. LINQ
infers the type and accepts no declaration modifiers.

```clojure input expression
;; input expression
(for [x values
      :decl [square = (* x x),
             next = (+ square 1)]
      :when (> next limit)]
  square)
```
```csharp output
// output
(from x in values let square = (x * x) let next = (square + 1) where (next > limit) select square)
```

Keep collection conversions explicit. C# expresses them as method calls.
The parentheses around a query let the next call operate on the whole result.

```clojure input expression
;; input expression
(clo/-> (for [n: int, values :when (> n 0)] (* n n))
    (call .ToArray))
```
```csharp output
// output
(from int n in values where (n > 0) select (n * n)).ToArray()
```

## Expressions

Prefer `obj?.Name` and `(obj?.Refresh x)` when the receiver is a name.
Use `get` and `call` with a single selector for a computed receiver.
Use `get-in` or `call-in` for a path. Place `?` before an index for
conditional indexing. Use `??` to supply a fallback.

```clojure input expression
;; input expression
(get (as item.Operand MethodReference) ?.FullName)
```
```csharp output
// output
(item.Operand as MethodReference)?.FullName
```

---

```clojure input expression
;; input expression
(?? (call-in view [?.Rows ? i ?.Read] key) fallback)
```
```csharp output
// output
(view?.Rows?[i]?.Read(key) ?? fallback)
```

Repeated addition folds left, preserving the order of numeric operations and
string concatenation.

```clojure input expression
;; input expression
(+ "frame " id " ready")
```
```csharp output
// output
(("frame " + id) + " ready")
```

---

```clojure input expression
;; input expression
(FlexPrepare id (out frame))
```
```csharp output
// output
FlexPrepare(id, out frame)
```

---

`str` uses the object array overload of `string.Concat`. A null value contributes an empty string.

```clojure input expression
;; input expression
(str "Total: " (+ x y))
```

```csharp output
// output
string.Concat(new object[] { "Total: ", (x + y) })
```

Use the `is null` pattern to test for null without invoking overloaded
equality operators. Wrap it in `not` to check for a value.

```clojure input expression
;; input expression
(&& (is previous null) (! (is current null)))
```
```csharp output
// output
((previous is null) && (!(current is null)))
```

## Statements

Write each C# conditional directive separately with `##(...)`. Use
`if` or `elif` with a condition and `else` or `endif` without one.

```clojure input statement
;; input statement
##(if DEBUG)
```
```csharp output
// output
#if DEBUG
```

Use `dotimes` for zero-based loops with a unit increment. C# evaluates
the bound on each iteration. Use `cs/for` for other starts, tests or steps.

```clojure input statement
;; input statement
(dotimes [i 6]
  (RenderFace i))
```
```csharp output
// output
for (int i = 0; (i < 6); i++) {
  RenderFace(i);
}
```

A `doseq` binding can infer its type or specify one with `:`.

```clojure input statement
;; input statement
(doseq [row rows
        :when row.Visible
        item: Item, row.Items]
  (Visit item))
```
```csharp output
// output
foreach (var row in rows) {
  if (row.Visible) {
    foreach (Item item in row.Items) {
      Visit(item);
    }
  }
}
```

---

```clojure input statement
;; input statement
(yield :return null)
```
```csharp output
// output
yield return null;
```

Use `| const` with an explicit type and
a compile-time constant. An untyped local with an initializer uses `var`.

```clojure input statement
;; input statement
(decl [x: int | const = 1,
       y = x])
```

```csharp output
// output
const int x = 1;
var y = x;
```

## Properties and methods

Use `(prop Size: int | public :get n)` when a getter returns a single name
after modifiers. A property accepts a getter expression alone or explicit `:get` and `:set`
clauses. A method starts with its name. Method modifiers pass through
in source order. Use `decl` for bodyless methods, including `abstract`,
`extern` and partial declarations such as `(decl BeforeFaces: void | partial [])`.
The matching `(BeforeFaces: void | partial [])` has an empty implementation.

```clojure input
;; input
(defclass Camera
  (prop Enabled: bool | public :get player.enabled :set (set! player.enabled value))
  (Draw: void | public [frame: (ref-readonly Frame)] (Render frame)))
```
```csharp output
// output
class Camera {
  public bool Enabled { get { return player.enabled; } set { player.enabled = value; } }
  public void Draw(ref readonly Frame frame) {
    Render(frame);
  }
}
```

## Modules

```clojure input
;; input
(cs/namespace UnityFlex (defstruct Frame [degrees pitch blend: float | internal]))
```
```csharp output
// output
namespace UnityFlex {
  struct Frame {
    internal float degrees, pitch, blend;
  }
}
```
