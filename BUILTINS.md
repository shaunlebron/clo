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

The next candidates are bitwise aliases and `rem`/`quot`. Keep declaration,
binding, branch, loop, assignment, access, cast, annotation and lifetime
constructs built in: they parse or validate target grammar and provide
primitives for the rows.
