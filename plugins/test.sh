#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
vim -Nu NONE -i NONE -n -es -V1 -S plugins/vim/test.vim
vim -Nu NONE -i NONE -n -es -V1 -S plugins/vim/fixtures.vim
npm --prefix plugins/textmate test
