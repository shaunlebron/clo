set runtimepath^=./plugins/vim
filetype plugin indent on
syntax on
edit test/Meter.java.clo
call assert_equal('clo', &filetype)
call assert_equal(2, &shiftwidth)
function! Check(source, pattern, group)
  enew!
  setlocal filetype=clo
  call setline(1, a:source)
  let col = stridx(a:source, a:pattern) + 1
  call assert_equal('clo' . a:group, synIDattr(synID(1, col, 1), 'name'), a:source . ' at ' . a:pattern)
endfunction
call Check('(swift/prop x: Int (get 1))', 'swift/prop', 'Declaration')
call Check('(defclass Meter | private', 'defclass', 'Declaration')
call Check('  (definterface Reporter', 'definterface', 'Declaration')
call Check('(new-proxy Runnable []', 'new-proxy', 'Declaration')
let mode = has('gui_running') || (exists('+termguicolors') && &termguicolors) ? 'gui' : 'cterm'
let normal = synIDattr(synIDtrans(hlID('Normal')), 'fg', mode)
for group in ['Declaration', 'Modifier', 'Control', 'Annotation', 'Builtin', 'TypeSeparator']
  let fg = synIDattr(synIDtrans(hlID('clo' . group)), 'fg', mode)
  call assert_notequal('', fg, group)
  call assert_notequal(normal, fg, group)
endfor
call assert_notequal(synIDtrans(hlID('cloBuiltin')), synIDtrans(hlID('cloCall')), 'Builtins must differ from ordinary calls')
call assert_equal(synIDtrans(hlID('cloDeclaration')), synIDtrans(hlID('cloModifier')), 'Modifiers use declaration styling')
call assert_equal(synIDtrans(hlID('cloDeclaration')), synIDtrans(hlID('cloTypeSeparator')), 'Type separators use declaration styling')
call Check('(onBackPressed: void | public [])', 'void', 'Symbol')
call Check('(set! loaded true)', 'true', 'Symbol')
call Check('@(SuppressWarnings "deprecation")', 'SuppressWarnings', 'Annotation')
call Check('[count: Int | (private set) var]', '|', 'Marker')
call Check('(defclass Meter | private', 'private', 'Modifier')
call Check('[count: Int | private var = 0]', 'var', 'Modifier')
call Check('[x: Int] -> Void', '>', 'Operator')
call Check('(decl [x: Int = 42])', 'decl', 'Declaration')
call Check('[x: Int = 42]', ':', 'TypeSeparator')
call Check('[a b c: Type]', ':', 'TypeSeparator')
call Check('[x : Int]', ':', 'TypeSeparator')
call Check('[x: Int = 42]', '=', 'Operator')
call Check('[x: Int = 42]', '42', 'Number')
call Check('(= x 42)', '=', 'Operator')
call Check('(< a b)', '<', 'Operator')
call Check('(clo/-> (source) (call .take 2))', 'clo/->', 'Control')
call Check('(call (fetch state) ->update dt)', '->update', 'Member')
call Check('(call-in app [?.rows i ?.refresh] x)', 'call-in', 'Builtin')
call Check('(call-in app [?.rows i ?.refresh] x)', '?.refresh', 'Member')
call Check('(call-in app.rows [i .cell.refresh] x)', '.refresh', 'Member')
call Check('(obj?.foo x)', '?.foo', 'Member')
call Check('(get-in app [.items ! i])', '!', 'Operator')
call Check('(message. code text)', '.', 'Member')
call Check('(camera:Apply pitch)', ':Apply', 'Member')
call Check('(call camera :Apply pitch)', ':Apply', 'Keyword')
call Check('(send this::accept)', '::accept', 'Member')
call Check('(java/ref (sink) accept)', 'java/ref', 'Builtin')
call Check('(foo->bar)', '->', 'Member')
call Check('<List <Map K V>>', '>>', 'Marker')
call Check('(new <HashMap>)', 'HashMap', 'Symbol')
call Check('<List <Map K V>> (if x)', 'if', 'Control')
call Check('##(when DEBUG', 'when', 'Directive')
call Check('#?(:java x)', '#?', 'Reader')
call Check('#*(items)', '*', 'Reader')
call Check('#**(options)', '*(options)', 'Reader')
call Check('#&(get xs i)', '&', 'Reader')
call Check('@Override', 'Override', 'Annotation')
call Check('"; hello" ;; hello', '; hello', 'String')
call Check('"; hello" ;; hello', ';;', 'Comment')
call Check('(set! x nil)', 'set!', 'Builtin')
" Native operators and explicit emission forms replace implicit portable aliases.
for token in ['clo/infix', 'clo/prefix', 'clo/postfix', 'lua/len', 'py/bind', 'cs/array-of']
  call Check('(' . token . ' x)', token, 'Builtin')
endfor
for token in ['rem', 'not=', 'bit-and', 'bit-or', 'bit-not', 'bit-xor', 'bit-shift-left', 'bit-shift-right', 'unsigned-bit-shift-right', 'cpp/delete', 'sizeof', 'alignof', 'defined', 'prop', 'deftype', 'switch']
  call Check('(' . token . ' x)', token, 'Call')
endfor
for token in ['%', '^', '^=', '^^', '~', '!=', '===', '//', '**', '__++', '__--', '__!']
  call Check('(' . token . ' x)', token, 'Operator')
endfor
for token in ['objc/interface', 'objc/implementation', 'objc/deftype', 'cpp/namespace', 'cs/namespace', 'using-namespace']
  call Check('(' . token . ' X)', token, 'Declaration')
endfor
for token in ['discard', 'raise', 'py/with', 'objc/autoreleasepool', 'objc/synchronized']
  call Check('(' . token . ' x)', token, 'Control')
endfor
call Check('#clo {:langs [:swift :java]}', '#clo', 'Reader')
call Check('#?(:swift (clo/infix "==" x y) :java (java/ref x run))', 'clo/infix', 'Builtin')
call Check('#?(:swift (clo/infix "==" x y) :java (java/ref x run))', 'java/ref', 'Builtin')
call Check('#"a;b"', '#"', 'String')
call Check('#"a;b"', ';', 'String')
call Check('{:auto-arg-labels? false}', ':auto-arg-labels?', 'Keyword')
call Check('{:auto-arg-labels? false}', '?', 'Keyword')
call Check('[:private :var]', ':private', 'Keyword')
call Check('[x: int | const = 1]', 'const', 'Modifier')
call Check('[x | val = null]', 'val', 'Modifier')
enew!
setlocal filetype=clo
call setline(1, ['  (clo/-> (source)', '(call .first "(") ;; )', ' (call .second))', '  (foo->bar', '    x)'])
normal! gg=G
call assert_equal([2, 10, 10, 2, 4], map(range(1, 5), 'indent(v:val)'))
call setline(1, '(decl [x = (clo/-> value')
execute "normal! ggo(call .trim)\<Esc>"
call assert_equal(19, indent(2))
enew!
file sample.clo
call setline(1, '\ProvidesFile{sample.clo}')
doautocmd BufRead sample.clo
call assert_notequal('clo', &filetype)
if !empty(v:errors)
  for error in v:errors
    echom error
  endfor
  cquit
endif
qa!
