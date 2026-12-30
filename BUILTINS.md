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
`->`. Both `(-> (items) count)` and `(-> (items) (count))` therefore use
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
| `bit-xor` | Keep the named form. The caret is already the reader's metadata prefix. |
| Kotlin bitwise forms | Keep the related `bit-and`, `bit-or`, `bit-xor`, `bit-shift-left`, `bit-shift-right` vocabulary. Native `and`/`or` conflict with Clo's logical forms. |
| Mutation forms such as `bit-and!`, `rem!`, `div!` | Retain assignment handlers; they describe mutation of a target rather than pure value aliases. |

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
