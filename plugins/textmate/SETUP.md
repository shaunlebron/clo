# Clo TextMate highlighting

This bundle colors Clo syntax and supported form names. It deliberately omits
native type and literal vocabularies: `Bool`, `boolean`, `true`, `False`, `nil`
and similar names stay ordinary text. It also omits capitalization-based type
guesses. Numeric and string literals still get their own colors.

Supported forms come from the Declaration, Control and Builtin groups in
[`../words.txt`](../words.txt). Form names get special colors at the start of
a list, rather than wherever the same word appears. These groups combine
Clo dialects; highlighting does not mean a form is available in every target.
`init` and `deinit` also receive declaration coloring. Built-in Clo operations
such as `set!`, `get` and `call` use keyword scopes so themes distinguish them
from ordinary calls.

After a declaration or capture-list pipe, modifier words receive declaration
keyword coloring by position. The section stops at the initializer, next
declaration group, type separator, parameter list or body. Grouped modifiers
such as `(private set)` and declaration annotations keep their own boundaries;
comments and annotation arguments retain their normal syntax colors. Native
modifier names outside a pipe section stay ordinary text.

Type-separator colons receive a declaration keyword scope in fields, parameters,
function results, casts and class base lists. Leading keywords such as `:name`
retain their keyword scope. Attached member colons and `::` are not type markers.

## IntelliJ IDEA

No build or npm installation is needed to use the checked-in bundle.

1. Open **Settings → Plugins** and make sure **TextMate Bundles** is enabled.
2. Open **Settings → Editor → TextMate Bundles**.
3. Click **+** and select this directory: `/Users/shaun/code/clo/plugins/textmate`.
   Select the directory containing `package.json`, rather than the grammar file.
4. Make sure the bundle is enabled, then apply the settings and open a `.clo` file.

If an existing file association takes precedence, check **Settings → Editor →
File Types** for `*.clo` under Plain Text, Clojure or TeX and remove that competing
association. `.clo` is also a LaTeX extension, so avoid changing that association
if you use it for LaTeX files. You can use more specific filename patterns there
to separate the two uses.

IntelliJ chooses colors from its active theme. This provides highlighting;
it does not add completion, compiler diagnostics or Parinfer indentation.
The VS Code language configuration is separate from the TextMate grammar;
do not assume IntelliJ imports its bracket or comment settings.

To reload after grammar changes, uncheck **clo** and click **Apply**, then check
it again and click **Apply → OK**. Apply each change separately so IntelliJ
reloads the enabled bundles. Re-adding the directory is only needed when
refreshing the bundle's displayed name.

JetBrains documents this directory format and import workflow in
[TextMate support](https://www.jetbrains.com/help/idea/textmate.html).
The initial bundle and keyword styling were visually checked in IntelliJ.
Automated checks use the TextMate/Oniguruma tokenizer; exact colors depend on
the editor's theme.

## Files and formats

| File | Purpose |
| --- | --- |
| `package.json` | VS Code extension manifest; IntelliJ can also import this bundle format. |
| `syntaxes/clo.tmLanguage.json` | TextMate grammar, using standard theme scopes and Oniguruma regular expressions. |
| `language-configuration.json` | VS Code bracket, quote and comment configuration. |
| `generate.clj` | Generates the grammar from shared form names and structural rules. |
| `test.mjs` | Exercises the generated grammar with the actual TextMate tokenizer. |

All `.clo` suffixes use one grammar: `module.clo`, `View.swift.clo`,
`Meter.java.clo`, shaders and shared multi-output modules. A filename suffix or
`#clo :langs` header does not select native vocabulary. Reader conditional
branches use the same structural highlighting, without combination-specific
grammar files.

The bundle recognizes lists, vectors, maps, generics, comments, strings,
numbers, keywords, type separators, operators, annotations, directives and
reader prefixes. Member paths such as `.field`, `?.field`, `->field`, `::method`
and Lua's attached `:method` receive member scopes. It handles unfinished forms
and strings while editing.
This is a lexical approximation of the reader, rather than a compiler or a
validator. Native spellings and language-specific meanings remain the
compiler's responsibility. A form head on a separate line after its opening
parenthesis does not receive the form-name color in this first version.

The grammar applies to Clo source. It does not claim `.swift`, `.java`, `.clj`
or other native file extensions, or automatically highlight Markdown fences.
HTML/CSS Clo forms receive structural colors; target-specific tag and selector
rules are outside this first version.

[VS Code's syntax highlighting guide](https://code.visualstudio.com/api/language-extensions/syntax-highlight-guide)
describes the JSON grammar and scope format. Original TextMate bundles can
package equivalent rules as XML property lists (`.tmLanguage`); a separate XML
export is unnecessary for this IntelliJ setup.

## Updating and testing

Run from the repository root after changing shared form names:

```sh
bb plugins/textmate/generate.clj
```

To install test dependencies and verify the generated grammar:

```sh
cd plugins/textmate
npm ci --ignore-scripts
npm test
```

The tests check that native type and literal names remain unclassified, and
cover nested forms, reader conditionals, directives, annotations, operators,
escaped and unfinished strings, obsolete aliases, constructors and modifier
boundaries.

Vim and TextMate run the same [`../highlight-fixtures.json`](../highlight-fixtures.json)
cases against their actual syntax engines. Each case names a source range and
an editor-independent category. Both runners check every character in that
range, including prefixes and punctuation. Run both engines from the root with:

```sh
plugins/test.sh
```

Vim keeps its own file detection, indentation and theme fallbacks. Its native
syntax rules load the same supported form names as this grammar, omit native
type/literal guesses and distinguish built-ins from ordinary calls. Quick Look
continues to use its existing native vocabulary and independent scanner.

## Tree-sitter follow-up

Tree-sitter needs a separate parser, rather than a conversion of these regexes:

- `grammar.js` describes Clo's concrete syntax.
- `tree-sitter.json` supplies language metadata and file detection.
- `queries/highlights.scm` maps syntax nodes to highlight captures.
- Generated parser sources and the editor's build step provide a loadable parser.
- Parser corpus and highlighting tests cover incomplete forms and reader syntax.

Start with the same structural scope and excluded native vocabularies. Reuse
the shared form names when generating highlight queries. Parse reader
conditionals, generics and annotation forms without implementing each native
language's semantics. A parser can then recognize form heads across comments
and line breaks more reliably than this first TextMate grammar.

That would serve editors with Tree-sitter integration, such as Neovim. This
IntelliJ setup uses the TextMate bundle independently. See the official
[Tree-sitter highlighting format](https://tree-sitter.github.io/tree-sitter/3-syntax-highlighting.html).
