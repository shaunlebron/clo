if exists('b:current_syntax')
  finish
endif
syntax case match
" Keep not= separate from native not; portable aliases need explicit :subs.
syntax iskeyword @,48-57,_,45,33,63,47,58,42,61
" Words combine supported dialects; a color does not imply portability.
for s:line in readfile(fnamemodify(resolve(expand('<sfile>:p')), ':h:h:h') . '/words.txt')
  let s:words = split(s:line)
  let s:group = remove(s:words, 0)
  execute 'syntax keyword clo' . s:group join(s:words)
endfor
unlet s:line s:words s:group

syntax match cloDelimiter /[()[\]{}]/
syntax match cloCall /(\@<=[a-zA-Z_]\%([[:alnum:]_*]\|[!?]\.\@!\|->\@!\)*/
syntax match cloOperator /[-+*/%<>=!&|?^~]\+/
syntax match cloOperator /\<__\ze\%([!+]\|--\)/
syntax match cloControl /(\@<=clo\/->\ze\%([[:space:],(]\|$\)/
syntax match cloMember /\%([?!]\?\.\|->\)\h\w*/
syntax match cloMember /\w\@<=\.\ze\%([[:space:],)]\|$\)/
syntax match cloMarker /\%([[:space:],[]\)\@<=[?!]\ze[[:space:],\]]/
syntax match cloType /\<\u\w*\**\>/
syntax match cloConstant /\<[A-Z][A-Z0-9_]*_[A-Z0-9_]*\>/
syntax match cloKeyword /:\h[[:alnum:]_-]*[?]\?/
syntax match cloMember /\w\@<=::\?\h[[:alnum:]_?!-]*/
syntax match cloMarker /:<>/
syntax match cloMarker /:\ze(/
syntax match cloMarker /[[:alnum:]_?!]\@<=:\ze\%([[:space:]]\|$\)/
syntax match cloMarker /\%([[:space:],[]\)\@<=\%(:\|=\||\|->\)\ze[[:space:],\]]/
syntax match cloModifier /\%(|\s\+\%(\h[[:alnum:]_\/-]*\s\+\)*\)\@<=\h[[:alnum:]_\/-]*/
syntax match cloAnnotation /@\h[[:alnum:]_.]*/
syntax match cloAnnotation /@(\h[[:alnum:]_.]*/
syntax match cloReader /#\%([#?]\|?@\)\?(\|#\[\|#\*\*\?\|#&/
syntax match cloReader /#clo\ze\%([[:space:]]\|$\)/
syntax match cloDirective /##(\h\w*/
syntax match cloNumber /\%(\k\)\@<![+-]\?\%(0[xX][a-fA-F0-9_]\+\|0[bB][01_]\+\|\%(\d[0-9_]*\%(\.[0-9_]*\)\?\|\.\d\+\)\%([eE][+-]\?\d\+\)\?\)[uUlLfFdD]*\>/
syntax match cloEscape /\\./ contained
syntax region cloString start=/[@L#]\?"/ skip=/\\\\\|\\"/ end=/"/ contains=cloEscape
syntax match cloComment /;.*/ contains=@Spell

" Keep the pointer arrow inside a generic name. Parentheses restore ordinary
" comparisons and type threading until the matching close.
syntax region cloGeneric matchgroup=cloMarker start=/<\ze\h/ skip=/->/ end=/>/ contains=ALLBUT,cloEscape
syntax region cloList matchgroup=cloDelimiter start=/(/ end=/)/ contained containedin=cloGeneric,cloList contains=ALLBUT,cloEscape
syntax sync fromstart

highlight default link cloComment Comment

" Neovim's default palette gives several groups the Normal foreground.
" Keep theme links wherever the active display already distinguishes them.
function! s:Color(group, link, dark, light, basic, style) abort
  let mode = has('gui_running') || (exists('+termguicolors') && &termguicolors) ? 'gui' : 'cterm'
  let fg = synIDattr(synIDtrans(hlID(a:link)), 'fg', mode)
  let normal = synIDattr(synIDtrans(hlID('Normal')), 'fg', mode)
  if fg !=# '' && fg !=? normal && fg !=? 'fg'
    execute 'highlight default link' a:group a:link
    return
  endif
  let [rgb, index] = &background ==# 'dark' ? a:dark : a:light
  let terminal = &t_Co >= 256 ? index : a:basic
  execute 'highlight default' a:group 'guifg=' . rgb 'ctermfg=' . terminal a:style
endfunction

let s:bold = 'term=bold cterm=bold gui=bold'
call s:Color('cloDeclaration', 'Define', ['#e879f9', 207], ['#93269e', 90], 'Magenta', s:bold)
call s:Color('cloModifier', 'StorageClass', ['#c4a1ff', 183], ['#7030aa', 91], 'Magenta', '')
call s:Color('cloControl', 'Conditional', ['#c4a1ff', 183], ['#7030aa', 91], 'Magenta', s:bold)
call s:Color('cloAnnotation', 'PreProc', ['#ffaf5f', 215], ['#a14600', 130], 'DarkYellow', '')
call s:Color('cloType', 'Type', ['#67e8f9', 87], ['#006b77', 30], 'Cyan', '')
call s:Color('cloConstant', 'Constant', ['#ff87af', 211], ['#af175e', 125], 'LightRed', '')
unlet s:bold

highlight default link cloBuiltin Function
highlight default link cloMarker Special
highlight default link cloDirective PreProc
highlight default link cloReader PreProc
highlight default link cloNumber Number
highlight default link cloString String
highlight default link cloEscape SpecialChar
highlight default link cloKeyword Keyword
highlight default link cloMember Identifier
highlight default link cloOperator Operator
highlight default link cloCall Function
highlight default link cloDelimiter Delimiter
let b:current_syntax = 'clo'
