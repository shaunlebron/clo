import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { createRequire } from 'node:module';
import textmate from 'vscode-textmate';
import oniguruma from 'vscode-oniguruma';

const require = createRequire(import.meta.url);
await oniguruma.loadWASM(await readFile(require.resolve('vscode-oniguruma/release/onig.wasm')));
const grammarPath = new URL('./syntaxes/clo.tmLanguage.json', import.meta.url);
const registry = new textmate.Registry({
  onigLib: Promise.resolve({
    createOnigScanner: patterns => new oniguruma.OnigScanner(patterns),
    createOnigString: source => new oniguruma.OnigString(source),
  }),
  loadGrammar: async scope => scope === 'source.clo'
    ? textmate.parseRawGrammar(await readFile(grammarPath, 'utf8'), grammarPath.pathname)
    : null,
});
const grammar = await registry.loadGrammar('source.clo');

function tokenize(source) {
  let state = textmate.INITIAL;
  return source.split('\n').map(line => {
    const result = grammar.tokenizeLine(line, state);
    state = result.ruleStack;
    return { line, tokens: result.tokens };
  });
}

let checks = 0;
function check(source, text, scope, lineNumber = 0) {
  const { line, tokens } = tokenize(source)[lineNumber];
  const start = line.indexOf(text);
  assert.ok(start >= 0, `Missing fixture token ${text}`);
  for (let offset = start; offset < start + text.length; offset++) {
    const token = tokens.find(token => token.startIndex <= offset && offset < token.endIndex);
    if (scope === null) {
      assert.deepEqual(token.scopes, ['source.clo'], `${text} should have no native classification`);
    } else {
      assert.ok(token.scopes.some(actual => scope.includes(actual)), `${text}: expected ${scope}, got ${token.scopes}`);
    }
  }
  checks++;
}

const scopes = {
  Declaration: ['keyword.declaration.clo'],
  Control: ['keyword.control.clo'],
  Builtin: ['keyword.other.clo'],
  Call: ['entity.name.function.clo'],
  Modifier: ['keyword.declaration.modifier.clo'],
  TypeSeparator: ['keyword.declaration.type.clo'],
  Keyword: ['constant.other.keyword.clo'],
  Operator: ['keyword.operator.clo'],
  Member: ['variable.other.member.clo'],
  Reader: ['keyword.control.module.clo', 'keyword.control.reader.clo', 'keyword.operator.reader.clo'],
  Directive: ['keyword.control.directive.clo'],
  Annotation: ['storage.type.annotation.clo'],
  String: ['string.quoted.double.clo'],
  Escape: ['constant.character.escape.clo'],
  Comment: ['comment.line.semicolon.clo'],
  Number: ['constant.numeric.clo'],
  Marker: ['punctuation.separator.clo', 'punctuation.definition.generic.clo'],
  Delimiter: ['punctuation.section.clo'],
  Plain: null,
};
const fixtures = JSON.parse(await readFile(new URL('../highlight-fixtures.json', import.meta.url), 'utf8'));
for (const fixture of fixtures) {
  assert.ok(Object.hasOwn(scopes, fixture.category), `Unknown category ${fixture.category}`);
  check(fixture.source, fixture.text, scopes[fixture.category], fixture.line ?? 0);
}
console.log(`Passed ${checks} shared TextMate highlighting checks`);
registry.dispose();
