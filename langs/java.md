# Java

Use `:java` for a Java source file. In `Meter.java.clo` start with
`(ns Meter.java {:outputs [:java]})` and run `bb compile Meter.java.clo build`.
Use `(package demo)` to set the Java package independently of the Clo
namespace. Keep the filename’s capitalization in sync with the public type.
For a fragment without `ns`, run `bb compile java fragment.java.clo`.

## Table of Contents

- [Native operators](#native-operators)
- [Substitutions](#substitutions)
- [Annotations and types](#annotations-and-types)
- [Expressions and callbacks](#expressions-and-callbacks)
- [Control flow](#control-flow)
- [Classes and interfaces](#classes-and-interfaces)
- [Packages and imports](#packages-and-imports)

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
 "~"    {:prefix true}
 ">>>"  {:infix 2}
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
 ">>>=" {:infix 2 :statement true}}
```

Compound assignments emit the native operation directly. The target and
value each appear once; `set!` remains ordinary assignment.

```clojure input statement
;; input statement
(+= (get counts (NextIndex)) amount)
```

```java output
// output
counts[NextIndex()] += amount;
```

Prefix calls use the bare operator; postfix calls put `__` before it.
Statements omit expression parentheses.

```clojure input expression
;; input expression
(++ count)
```

```java output
// output
(++count)
```

```clojure input expression
;; input expression
(__++ count)
```

```java output
// output
(count++)
```

```clojure input statement
;; input statement
(__-- count)
```

```java output
// output
count--;
```

## Substitutions

Choose [`:subs`](../DESIGN.md#substitution-rows) entries for `:java` as needed.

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
 bool  boolean
 FIRST 0}
```

Test references against `null`. The collection rows below assume
arrays. `first` requires a nonempty array.

```clojure
{(inc x)    (+ x 1)
 (dec x)    (- x 1)
 (min a b)  (Math.min a b)
 (max a b)  (Math.max a b)
 (zero? x)  (== x 0)
 (pos? x)   (> x 0)
 (neg? x)   (< x 0)
 (nil? x)   (== x null)
 (some? x)  (!= x null)
 (count xs) (get xs .length)
 (first xs) (get xs 0)}
```

These `str/` rows use `String` methods. Case conversion uses the default locale.

```clojure
{(str/starts-with? s prefix) (call s .startsWith prefix)
 (str/ends-with? s suffix)   (call s .endsWith suffix)
 (str/includes? s part)      (call s .contains part)
 (str/trim s)                (call s .trim)
 (str/upper-case s)          (call s .toUpperCase)
 (str/lower-case s)          (call s .toLowerCase)}
```

## Annotations and types

Use `@Override` for a marker and `@(SuppressWarnings "deprecation")`
for arguments. Put annotations after the pipe, as in
`[count: int | private @Deprecated volatile]`.
Use `<Map String [byte]>`
for a generic type, `[int]` for an array and `<Class ?>` for a wildcard.

## Expressions and callbacks

Use a dotted name for a direct call. Use `call` with a leading dot for a
computed receiver. A method reference can use `this::accept` or
`(java/ref (getSink) accept)`. A lambda with a single expression returns
that expression. Use `do` for a statement body or omit the body for a no-op.

```clojure input expression
;; input expression
(call (new Thread (fn [] (drain queue)) "worker") .start)
```

```java output
// output
new Thread(() -> drain(queue), "worker").start()
```

A leading dot in `get` selects one or more fields of the receiver.

```clojure input expression
;; input expression
(get (udp.get "wifi") .link.open)
```

```java output
// output
udp.get("wifi").link.open
```

Write `null` for a null reference, `(char "/")` for a character and
`(cast value : long)` for a cast. Numeric tokens retain underscores,
radix and suffixes such as `10_000`, `0x80L` and `0.35f`.

Use `(new <HashMap>)` to infer type arguments. Keep `(new HashMap)` for
a raw constructor and `(new <HashMap String Integer>)` for explicit
arguments. Only `new` and `new-proxy` accept a generic without arguments.

```clojure input expression
;; input expression
(new <HashMap> 16)
```

```java output
// output
new HashMap<>(16)
```

Use `(new Foo x y)` for an ordinary constructor call. Use
`(new-proxy Foo [x y] ...)` when the expression also defines an anonymous
class. Like Clojure’s `proxy`, the form groups constructor arguments in a
vector so the fields and methods can follow directly, as in `defclass`.
Even an empty `[]` marks the boundary. The first member can be a field or
an unannotated method, so `@Override` alone cannot signal where the body
begins. This replaces the old `:body` marker.

```clojure input expression
;; input expression
(new-proxy Runnable []
  (run: void | @Override public [] (flush)))
```

```java output
// output
new Runnable() {
  @Override public void run() {
    flush();
  }
}
```

The element type comes first in both `(java/array byte size)` and
`(java/array-of int [x y])`.

When `str` begins with a value, an empty string starts text concatenation
before Java can add the first two numbers.

```clojure input expression
;; input expression
(str x y)
```

```java output
// output
("" + x + y)
```

Compare references directly with `null`.

```clojure input expression
;; input expression
(&& (== previous null) (!= current null))
```
```java output
// output
((previous == null) && (current != null))
```

## Control flow

Use `(decl [x = value])` for an inferred local or `(decl [x: int | final = value])`
for a typed final local. `dotimes` and `doseq` support nested
bindings, `:decl`, `:when` and `:while`. For another loop shape, `java/for` takes
an initializer, test and step. In those three slots, `null` or `nil`
marks an omitted clause.

```clojure input statement
;; input statement
(doseq [item: String, items :when (!= item null)]
  (sink.accept item))
```

```java output
// output
for (String item : items) {
  if ((item != null)) {
    sink.accept(item);
  }
}
```

A `case` arm is a scoped block. Separate shared labels with commas, as in
`(case n 1, 2 (break))`. A vector of labels also works. Write `break`
explicitly to prevent fallthrough. A final unpaired form is the default.
Use a resource vector after `try` to close resources automatically.

```clojure input statement
;; input statement
(try [in: InputStream (open file)]
  (return (in.read))
  (catch IOException e (throw (new RuntimeException e))))
```

```java output
// output
try (InputStream in = open(file)) {
  return in.read();
} catch (IOException e) {
  throw new RuntimeException(e);
}
```

Declare locals directly in the loop body. Here `| final`
applies only to `x`. Both locals use Java type inference.

```clojure input statement
;; input statement
(doseq [v values
        :decl [x | final = v,
               y = x]]
  (visit y))
```

```java output
// output
for (var v : values) {
  final var x = v;
  var y = x;
  visit(y);
}
```

## Classes and interfaces

Method and constructor modifiers pass through in source order.
The Java compiler checks which combinations are legal.

Use vectors for fields and `=` for a single initializer. A constructor
has the class name and no return type. A method has a result type, including
`void`, and uses explicit `return`. Use `(decl read: int | native [])`
or `(decl run: void | abstract [])` for a signature ending in a semicolon.
A class method without `decl` always has a body. Interface methods imply
`decl` unless marked `| default`, `| static` or `| private`.
Add `:throws [IOException]` after the parameter vector for checked exceptions.
Nested types use the same forms as top-level types.

```clojure input
;; input
(defclass Meter | public final :implements [Runnable]
  [scale: double | private final,
   value: double | private = 0.0]
  (Meter | public [scale: double]
    (set! this.scale scale))
  (run: void | @Override public []
    (*= value scale)))
```

```java output
// output
public final class Meter implements Runnable {
  private final double scale;
  private double value = 0.0;
  public Meter(double scale) {
    this.scale = scale;
  }
  @Override public void run() {
    value *= scale;
  }
}
```

## Packages and imports

The package, if present, goes first. Use `:static` before a static import.

```clojure input
;; input
(package demo)
(import java.io.IOException)
(definterface Source
  (decl read: int [] :throws [IOException]))
```

```java output
// output
package demo;
import java.io.IOException;
interface Source {
  int read() throws IOException;
}
```
