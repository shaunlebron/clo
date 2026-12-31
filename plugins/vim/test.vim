set runtimepath^=./plugins/vim
filetype plugin indent on
syntax on
edit test/Meter.java.clo
call assert_equal('clo', &filetype)
call assert_equal(2, &shiftwidth)
let s:lnum = 0
function! Check(source, pattern, group)
  let s:lnum += 1
  call setline(s:lnum, a:source)
  let col = stridx(a:source, a:pattern) + 1
  call assert_equal('clo' . a:group, synIDattr(synID(s:lnum, col, 1), 'name'), a:source . ' at ' . a:pattern)
endfunction
call Check('(swift/prop x: Int (get 1))', 'swift/prop', 'Declaration')
call Check('(defclass Meter | private', 'defclass', 'Declaration')
call Check('  (definterface Reporter', 'definterface', 'Declaration')
call Check('(new-proxy Runnable []', 'new-proxy', 'Declaration')
let mode = has('gui_running') || (exists('+termguicolors') && &termguicolors) ? 'gui' : 'cterm'
let normal = synIDattr(synIDtrans(hlID('Normal')), 'fg', mode)
for group in ['Declaration', 'Modifier', 'Control', 'Annotation', 'Type', 'Constant']
  let fg = synIDattr(synIDtrans(hlID('clo' . group)), 'fg', mode)
  call assert_notequal('', fg, group)
  call assert_notequal(normal, fg, group)
endfor
call Check('(onBackPressed: void | public [])', 'void', 'Type')
call Check('(set! loaded true)', 'true', 'Constant')
call Check('@(SuppressWarnings "deprecation")', 'SuppressWarnings', 'Annotation')
call Check('[count: Int | (private set) var]', '|', 'Marker')
call Check('(defclass Meter | private', 'private', 'Modifier')
call Check('[count: Int | private var = 0]', 'var', 'Modifier')
call Check('[x: Int] -> Void', '>', 'Marker')
call Check('(decl [x: Int = 42])', 'decl', 'Declaration')
call Check('[x: Int = 42]', ':', 'Marker')
call Check('[a b c: Type]', ':', 'Marker')
call Check('[x : Int]', ':', 'Marker')
call Check('[x: Int = 42]', '=', 'Marker')
call Check('[x: Int = 42]', '42', 'Number')
call Check('(= x 42)', '=', 'Operator')
call Check('(< a b)', '<', 'Operator')
call Check('(clo/-> (source) (call .take 2))', 'clo/->', 'Control')
call Check('(call (fetch state) ->update dt)', '->update', 'Member')
call Check('(call-in app [?.rows i ?.refresh] x)', 'call-in', 'Builtin')
call Check('(call-in app [?.rows i ?.refresh] x)', '?.refresh', 'Member')
call Check('(call-in app.rows [i .cell.refresh] x)', '.refresh', 'Member')
call Check('(obj?.foo x)', '?.foo', 'Member')
call Check('(get-in app [.items ! i])', '!', 'Marker')
call Check('(message. code text)', '.', 'Member')
call Check('(camera:Apply pitch)', ':Apply', 'Member')
call Check('(call camera :Apply pitch)', ':Apply', 'Keyword')
call Check('(send this::accept)', '::accept', 'Member')
call Check('(java/ref (sink) accept)', 'java/ref', 'Builtin')
call Check('(foo->bar)', '->', 'Member')
call Check('<List <Map K V>>', '>>', 'Marker')
call Check('(new <HashMap>)', 'HashMap', 'Type')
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
