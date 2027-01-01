" The same source ranges and categories are checked by the TextMate tokenizer.
let s:plugins = fnamemodify(resolve(expand('<sfile>:p')), ':h:h')
execute 'set runtimepath^=' . fnameescape(s:plugins . '/vim')
filetype plugin indent on
syntax on
let s:cases = json_decode(join(readfile(s:plugins . '/highlight-fixtures.json'), "\n"))
for s:case in s:cases
  enew!
  setlocal filetype=clo
  call setline(1, split(s:case.source, "\n", 1))
  let s:lnum = get(s:case, 'line', 0) + 1
  let s:column = stridx(getline(s:lnum), s:case.text) + 1
  call assert_true(s:column > 0, 'Missing fixture text: ' . s:case.text)
  for s:offset in range(strlen(s:case.text))
    let s:actual = synIDattr(synID(s:lnum, s:column + s:offset, 1), 'name')
    let s:category = s:actual ==# '' || s:actual ==# 'cloSymbol' ? 'Plain' : substitute(s:actual, '^clo', '', '')
    call assert_equal(s:case.category, s:category, s:case.source . ' at ' . s:case.text . '+' . s:offset)
  endfor
endfor
if !empty(v:errors)
  for s:error in v:errors
    echom s:error
  endfor
  cquit
endif
echom 'Passed ' . len(s:cases) . ' shared Vim highlighting checks'
qa!
