if exists('b:current_syntax')
  finish
endif
syntax case match
syntax iskeyword @,48-57,_,45,33,63,47,58,42,61
let s:root = fnamemodify(resolve(expand('<sfile>:p')), ':h:h:h')

syntax cluster cloSource contains=cloSymbol,cloCall,cloDeclaration,cloControl,cloBuiltin,cloOperator,cloMember,cloMarker,cloTypeSeparator,cloKeyword,cloAnnotation,cloAnnotationArgs,cloReader,cloReaderList,cloReaderVector,cloDirective,cloNumber,cloString,cloComment,cloList,cloOperatorList,cloVector,cloMap,cloGeneric
syntax cluster cloBody contains=@cloSource,cloModifiers

" Consume names without guessing native types, literals or constants.
syntax match cloSymbol /\h\%(\%([?!]\?\.\|->\)\@![^[:space:],;"()[\]{}<>^#:@']\)*/
syntax match cloCall /(\@<=\h[[:alnum:]_!?*/=-]*\ze\%([:[:space:],()[\]{};]\|$\)/
syntax match cloOperator /\%(__\)\?[-+*/%<>=!&|?^~]\+\ze\%([[:space:],()[\]{};]\|$\)/

" Supported form names are special only at a list head, including fn: types.
for s:line in readfile(s:root . '/words.txt')
  let s:words = split(s:line)
  let s:group = remove(s:words, 0)
  if index(['Declaration', 'Control', 'Builtin'], s:group) >= 0
    let s:pattern = join(map(s:words, 'escape(v:val, ''/\.*$^~[]'')'), '\|')
    execute 'syntax match clo' . s:group . ' /\%((\s*\)\@<=\%(' . s:pattern . '\)\ze\%([:[:space:],()[\]{};]\|$\)/'
  endif
endfor
unlet s:line s:words s:group s:pattern s:root

syntax match cloMarker /[:,]/
syntax match cloMember /\%([?!]\?\.\|->\)\h\w*/
syntax match cloMember /\w\@<=\.\ze\%([[:space:],)]\|$\)/
syntax match cloMember /\w\@<=::\?\h[[:alnum:]_?!-]*/
syntax match cloKeyword /\%([[:alnum:]_?!:]\)\@<!:\h[[:alnum:]_\/-]*[?]\?\|:<>/
syntax match cloTypeSeparator /:\@<!:\ze\%([[:space:]<(\[{\"]\|$\)/
syntax match cloAnnotation /@\h[[:alnum:]_.]*/
syntax match cloReader /#\*\*\?\|#&\|'/
syntax match cloReader /#clo\ze\%([[:space:]]\|$\)/
syntax match cloNumber /\%(\k\)\@<![+-]\?\%(0[xX][a-fA-F0-9_]\+\|0[bB][01_]\+\|\%(\d[0-9_]*\%(\.[0-9_]*\)\?\|\.\d\+\)\%([eE][+-]\?\d\+\)\?\)[uUlLfFdD]*\>/
syntax match cloEscape /\\./ contained
syntax region cloString start=/[@L#]\?"/ skip=/\\\\\|\\"/ end=/"/ contains=cloEscape
syntax match cloComment /;.*/ contains=@Spell

" Modifiers end before initializers, new groups, types, parameters and bodies.
" Grouped specifiers and annotations temporarily own their nested delimiters.
syntax region cloModifiers transparent matchgroup=cloMarker start=/\%(^\|[[:space:]]\)\@<=|\ze\%([[:space:]]\|$\)/ end=/\ze[=,:[\]{})]/ end=/\ze(\%(\%(private\|fileprivate\|internal\|package\|public\|unowned\|nonisolated\|__attribute__\|__declspec\|__asm__\)\>\)\@!/ contained contains=cloModifier,cloModifierGroup,cloAnnotation,cloAnnotationArgs,cloComment
syntax region cloModifierGroup transparent matchgroup=cloDelimiter start=/(\ze\%(private\|fileprivate\|internal\|package\|public\|unowned\|nonisolated\|__attribute__\|__declspec\|__asm__\)\>/ end=/)/ contained contains=@cloSource,cloModifier
syntax match cloModifier /\h[[:alnum:]_\/-]*/ contained
syntax region cloAnnotationArgs transparent matchgroup=cloAnnotation start=/@(\h[[:alnum:]_.]*/ matchgroup=cloDelimiter end=/)/ contains=@cloBody

syntax region cloList transparent matchgroup=cloDelimiter start=/(/ end=/)/ contains=@cloBody
syntax region cloOperatorList transparent matchgroup=cloDelimiter start=/(\s*\ze\%(__\)\?[-+*/%<>=!&|?^~]\+\%([[:space:],()[\]{};]\|$\)/ end=/)/ contains=@cloSource
syntax region cloVector transparent matchgroup=cloDelimiter start=/\[/ end=/]/ contains=@cloBody
syntax region cloMap transparent matchgroup=cloDelimiter start=/{/ end=/}/ contains=@cloBody
syntax region cloReaderList transparent matchgroup=cloReader start=/#\%(?@\?\)\?(/ matchgroup=cloDelimiter end=/)/ contains=@cloBody
syntax region cloReaderVector transparent matchgroup=cloReader start=/#\[/ matchgroup=cloDelimiter end=/]/ contains=@cloBody
syntax region cloDirective transparent matchgroup=cloDirective start=/##(\h[[:alnum:]_-]*/ matchgroup=cloDelimiter end=/)/ contains=@cloSource

" Keep pointer arrows inside generic names; nested lists restore comparisons.
syntax region cloGeneric transparent matchgroup=cloMarker start=/<\ze\h/ skip=/->/ end=/>/ contains=@cloBody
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
call s:Color('cloControl', 'Conditional', ['#c4a1ff', 183], ['#7030aa', 91], 'Magenta', s:bold)
call s:Color('cloAnnotation', 'PreProc', ['#ffaf5f', 215], ['#a14600', 130], 'DarkYellow', '')
unlet s:bold

highlight default link cloBuiltin cloControl
highlight default link cloModifier cloDeclaration
highlight default link cloTypeSeparator cloDeclaration
highlight default link cloSymbol Normal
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
