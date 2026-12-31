# Builtin substitution audit

The first batch moved convenience spellings into explicit `:subs` rows.
See the audit criteria in [Language design](LANGUAGE.md) and the
[substitution rules](DESIGN.md#substitution-rows).

| Forms | Decision |
| --- | --- |
| Script `inc`, `dec`, `pos?`, `zero?` | Removed implicit handlers in JS, Python and Lua. Declare call rows when used. |
| Script `count` | Removed implicit handlers. Rows name JS `.length`, Python `len`, or Lua `lua/len`. |
| JavaScript `=`, `not=` | Removed implicit handlers. Rows expose strict `===` and `!==`. Use call patterns so declaration initializer markers remain intact. |
| Swift `int`, `float`, `double`, `bool`, `void` | Removed implicit aliases. Use native names or explicit symbol rows. |
| `str` | Retained. Interpolation and per-argument conversion need target-specific emission. |

JavaScript's old `zero?` handler emitted loose equality. Migrated rows
use `(== x 0)` to preserve that behavior. A module can deliberately
choose `(=== x 0)` instead.

Substitution replacements remain final: they do not invoke other rows.
Fragments also have no substitution table. Both must use native forms.
The new native primitives are JS `===`/`!==` and Lua `lua/len` (the `#`
length operator). Lua length still assumes a suitable dense sequence.

Threading expands before substitution matching in dialects that support
`clo/->`. Both `(clo/-> (items) count)` and `(clo/-> (items) (count))` therefore use
an ordinary `(count xs)` row. Forwarded arguments are evaluated once,
in their original order. Replacement bodies still receive no further
substitution pass.

The source migration adds rows to 26 Flex FOV modules and Parinfer's
shared JS/Lua module. Flex FOV's Minecraft renderer is a symlink to the
shared renderer; it inherits that migration without changing the link.
Gambit's scout-shell already uses native Swift types and needed no changes.

| Project | Verification |
| --- | --- |
| Flex FOV | All 27 configurations, dependencies and templates: 1,373 planned outputs compared with `cmp`, with identical file sets and contents. |
| Gambit scout-shell | All 13 Clo modules: 20 Swift/Kotlin outputs compared with `cmp`, all identical. |
| Parinfer | Both JS/Lua outputs compared with `cmp`, identical. |

Baselines and comparison artifacts are under `/tmp/clo-builtin-audit`.
The consuming projects' runtime tests were skipped because generated
sources match. Compiler checks cover native emission, removed handlers,
reader conditionals, threading and substitution composition with declarations
and effectful arguments. Compiler tests remain independent of these projects.
Use the updated local compiler while the projects still pin an older version;
Flex FOV supports `CLO_HOME="$HOME/code/clo"` for this purpose.

## Native operator batch

The second batch reassessed usages before choosing their spelling. It
uses native forms directly rather than adding rows to preserve every alias.

| Forms | Decision |
| --- | --- |
| `rem` | Use `%`. This exposes the target operator's actual sign and numeric rules. |
| C-family `quot` | Use `/`. The old handler also emitted division governed by operand types; it did not force integer truncation. |
| `bit-and`, `bit-or`, shifts | Use `&`, `|`, `<<`, `>>` where the corresponding handlers already existed. |
| Java `unsigned-bit-shift-right` | Use native `>>>`. |
| `bit-not` | Use `~` in C/C++/Objective-C, headers, Java and C#. |
| `bit-xor` | Initially kept because the caret introduced reader metadata; the annotation migration below frees native `^`. |
| Kotlin bitwise forms | Keep the related `bit-and`, `bit-or`, `bit-xor`, `bit-shift-left`, `bit-shift-right` vocabulary. Native `and`/`or` conflict with Clo's logical forms. |
| Mutation forms such as `bit-and!`, `rem!`, `div!` | Now suggested explicit substitutions for native assignment operators. See [mutation naming](LANGUAGE.md#mutation-names) and the language guides. |

This changes 98 Flex FOV files, Gambit's Swift shell and shared Stories
fixture, and Parinfer's Lua-specific integer test. No new substitution rows
were needed. The native punctuation preserves evaluation and generated text.
Optional naming conventions can still be declared with call rows, including
in shared code that needs different native forms per target.

This batch preserves the previous availability of each operation. It does
not add missing shift or complement handlers to other dialects. Reader
support for `%` and `~` requires a handler in the active dialect. Tests cover
native forms inside declarations, reader conditionals and call rows, and
verify that Kotlin keeps its distinct meanings. Runtime checks confirm that
`(% -5 2)` yields `-1` in C, Swift and JS and `1` in Python and Lua. Floating
C/Swift division still yields `2.5` for `(/ 5.0 2.0)`.

The second batch also compares all 1,373 Flex FOV configuration outputs,
20 Gambit outputs and both Parinfer outputs with `cmp`. File sets and
contents match. Its baselines are under `/tmp/clo-builtin-audit-2`.

The remaining review is `str` plus a final inventory for overlooked aliases.
Keep declaration, binding, branch, loop, assignment, access, cast,
annotation and lifetime constructs built in: they parse or validate target
grammar and provide primitives for the rows.

## Declaration annotations and XOR

The remaining caret metadata syntax is removed. Declarations use existing
native modifiers and annotation forms:

```clojure
(defclass Counter [count: Int | var = 0])
(defn startup: void | (__attribute__ constructor) [] (initialize))
(decl read-value: int | (__declspec dllimport) [])
(defstruct Vertex [position: float4 #[position]])
```

This removes an extra way to express modifiers and frees `^` for native
XOR in C/C++/Objective-C and headers, GLSL/Metal, Swift, Java, C#,
JavaScript and Python. Kotlin retains `bit-xor`, which emits native
`xor`; Lua does not opt into XOR through `^`. Former `bit-xor` calls in
the affected dialects use the native operator directly or an explicit row.
Internal source locations and annotation payloads still use metadata;
only the general reader prefix is removed.

Constructor/import validation now inspects the native attribute forms.
Constructors require an implementation with signature `void []`; they
cannot annotate variables, parameters, prototypes or shader functions.
The repo audit found an existing valid native constructor on a `static
inline` header function. That explicit case remains accepted, while other
header constructors remain rejected. Imports remain restricted to native
function prototypes. Tests exercise both fragment and module validation,
so attributes cannot silently lose those checks when read from a header.

Eight Metal source files use post-type `#[...]` annotations instead of
caret maps. Four additional Flex FOV files replace named XOR calls with
`^`. Gambit and Parinfer require no source changes for this step.
All 1,395 generated project outputs again match their baselines byte for
byte, with comparison artifacts under `/tmp/clo-builtin-audit-3`.
Compiler tests cover rejected caret annotations, native annotation placement,
constructor/import restrictions, XOR inside reader conditionals and
substitution rows, and native XOR execution in C, Swift, JS and Python.

## Explicit logical infix rows

The lower-level primitive `(clo/infix "operator" a b ...)` emits a
parenthesized native expression with at least two operands. Its operator
is a literal punctuation token or native words such as `is not`. Target
spelling and semantics are explicit; this is not a new operator registry
or an automatically loaded Markdown definition format.

The guides suggest logical call rows instead of implicit programming
handlers for `and` and `or`. For example:

```clojure
#clo
{:langs [                  :js                      :lua]
 :subs  {(and a b ...)    [(clo/infix "&&" a b ...) (clo/infix "and" a b ...)]
         (or a b ...)     [(clo/infix "||" a b ...) (clo/infix "or" a b ...)]}}
```

Authors copy the rows they need into each header. Substitution replacements
remain final, and threading expands before matching rows. Fragments use
`clo/infix` directly. Prefix `not`, native arithmetic and the remaining
bitwise handlers are unchanged. CSS query conditions and preprocessor
flag conditions keep their structural grammar; preprocessor conditions
also accept logical infix forms introduced by these rows.

The migration adds or completes logical rows in 165 Flex FOV modules,
10 Gambit modules and Parinfer's shared module. Existing replacement
bodies also use final infix forms where necessary. Header columns were
realigned to keep the legend readable. All 1,395 planned project outputs
match their baselines byte for byte. Baselines are under
`/tmp/clo-builtin-audit-4`.

Compiler checks cover all programming dialects, rejected malformed operator
forms, unsupported document dialects, grouping of assignment operands and
signed power bases, and JS/Lua/Python execution through variadic rows and
threading. Runtime checks verify short-circuiting, left-to-right operand
evaluation, and single evaluation. Compiler-owned Swift/Java examples and
Quick Look sources use direct infix forms and are checked separately for
identical generated output.

## Prefix emission and arithmetic rows

`clo/prefix` emits one parenthesized operand with a literal native operator.
Punctuation attaches directly; word operators such as Python/Lua `not` get
a space. `clo/infix` still takes at least two operands. Both group bare
assignment operands, and C# keeps its existing left-nested addition output.
Target compilers determine operator legality and operand types.

Arithmetic, equality, comparisons and value negation now use suggested
call rows instead of implicit handlers. This includes JavaScript's `==`,
`!=`, `===`, `!==` and Swift/Kotlin identity equality. Target-specific
spellings remain in the replacement columns; JavaScript's existing `=`
rows retain strict equality, while Lua's `not=` rows use `~=`.
Bitwise, null-coalescing and type-aware operators retain their handlers
for a later decision. Assignment and casts keep dedicated grammar.

A name can have exact-arity rows and one variadic row. Exact matches win
before variadic matches regardless of declaration order. Duplicate exact
arities, multiple variadic rows and symbol/call mixtures are rejected.
This permits unary `(- a)` and multi-operand `(- a b ...)`. Replacements
remain final, and threading expands before arity matching.

Only plain-symbol substitutions apply within the type DSL. Call rows
cannot replace pointer constructors, type threads, callback signatures or
generic arguments. Array dimensions remain expression positions. Targets
explicitly identify additional type-bearing arguments such as `cpp/new`
and Swift's `is`; Python's value `is` remains an expression. A call row
for `(= a b)` leaves the initializer's bare `=` marker untouched.

The project migration adds arithmetic rows and completes existing final
replacement bodies. Flex FOV's `scale2` symbol alias previously resolved
to `*` for shader targets; it is now a call row with final replacements.
All 1,395 generated project outputs match their saved baselines byte for
byte. Six compiler-owned Clo fixtures produce eight unchanged outputs.
Comparison artifacts are under `/tmp/clo-builtin-audit-5`.

Compiler checks cover overload precedence/rejection, type and value
boundaries, initializer markers, grouping and malformed primitives.
JS/Lua/Python execution checks verify both subtraction arities with
single evaluation in source order, alongside logical short-circuiting.

## Native exponentiation and comparison chains

The JavaScript and Python guides suggest `(** a b ...)` rows using `**`;
Lua suggests `(^ a b ...)` using `^`. Chains retain native right
associativity. Signed bases are grouped, so `(** -2 2)` produces `4`.
Substitution keys now read caret as a symbol, allowing Lua's explicit
row without adding an implicit operator handler or restoring metadata.

Python's ordered-comparison rows accept two or more operands. They emit
native chains such as `(a < b < c)`, preserving single evaluation of the
middle operand and short-circuiting. Other targets retain binary rows.

Execution tests cover exponent chains, explicit left grouping, negative
bases/exponents, threading, operand order and single evaluation in all
three interpreters. Python tests cover all four ordered comparisons,
comparison chains with side effects and skipped trailing operands.

`bb check` passes. All 1,395 generated project outputs remain byte-identical;
comparison artifacts are under `/tmp/clo-builtin-audit-6`.

## Markdown declarations as the native operator source of truth

The current design separates native operator vocabulary from portable
aliases. Each programming language guide has one `edn operators` map.
String keys declare callable heads, prefix/infix arities, native chain
associativity and grouping requirements. The compiler derives handlers
from that data when loading a dialect by ID, `.clj` path or `.md` path.
Suggested substitution maps remain documentation; they are not installed
automatically. This supersedes the earlier requirement for native
arithmetic rows in every module.

`clo/infix`, `clo/prefix` and `clo/postfix` remain lower-level emitters. Native arithmetic,
comparisons, logical operators, bitwise operators and coalescing operators
now come from guide declarations, as do compound assignments and increments.
Plain assignment, casts and operators that consume type syntax keep their
dedicated grammar handlers. Statement declarations control whether an
operator can supply a value and omit expression parentheses where required.
The generic compiler contains no target operator inventory. Each language
opts in explicitly, including C-family derivatives and shader targets.

Aliases such as `=` -> `==`/`===`, `not` -> `!`, and C-style logical
`and` -> `&&` remain explicit module rows. Python and Lua have native
`and`, `or` and `not`. Kotlin's native `and` and `or` are bitwise; a
module may choose logical alias rows and use explicit `bit-and`/`bit-or`
rows where both meanings are needed. Replacements remain final, so a
bitwise replacement invokes the native handler rather than another alias.
The type DSL still receives only plain-symbol substitutions.

The migration removes 1,307 redundant operator rows across 227 Flex FOV
modules, 12 Gambit modules and Parinfer's shared module. Remaining
replacement bodies use native calls. Python `py/floor-div`/`py/is-not`
and Kotlin bitwise convenience names get explicit rows where used.
All 1,395 generated project outputs match their baseline byte for byte.
Eight compiler-owned Clo fixtures also produce ten unchanged outputs.
Comparison artifacts are under `/tmp/clo-builtin-audit-7`.

Compiler tests verify that editing only the Markdown declaration changes
native callable availability and arity, including both CLI path forms.
They cover malformed declarations, duplicate blocks/tokens, grammar
conflicts, per-language boundaries, type constructors, grouping and
native exponent/comparison-chain execution. Normal generation recompiles
from the loaded declarations; no separate operator cache is introduced.

## Mutation operators and qualified threading

Native compound assignments and prefix/postfix operators replace the older
Java and C# mutation handlers. Prefix calls use `++` and `--`; postfix calls
use `__++`, `__--`, and language-specific `__!` or `__!!`. Expression
threading is now `clo/->`, leaving native `->` available for pointer members.
The [mutation naming rule](LANGUAGE.md#mutation-names) suggests optional
word aliases such as `inc!`, `div!` and `bit-and!`. Prefer native operators
unless shared source needs a common form across languages; symbolic
alternatives such as `+!`, `-!` and `*!` are not suggested.

The consuming-project migration changes 14 Flex FOV modules and two Gambit
scout-shell modules. Parinfer's source already accepts the new compiler;
its JavaScript output is regenerated for native `typeof` and `delete`.
All 27 Flex FOV configurations, 20 Gambit outputs and both Parinfer outputs
are compared with the saved baseline. Of 1,395 outputs, 1,391 match byte
for byte. The two changed C# outputs differ in increment grouping and
compile to byte-identical `Walk.dll` and `FlexCheck.dll` using the same Mono
flags and retail references. The two JavaScript differences have identical
parsed syntax trees; Parinfer's 634 tests pass. Normal project generation
and build checks use the local compiler overrides while compiler pins
remain unchanged. Comparison artifacts are under `/tmp/clo-mutation-migration`.
