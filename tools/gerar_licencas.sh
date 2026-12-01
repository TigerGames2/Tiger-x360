#!/usr/bin/env bash
# gerar_licencas.sh — Monta app/src/main/assets/licenses.txt
#
# Junta: o cabeçalho em português (tools/licenses_header.txt), a licença do
# Xenia/Xeo (LICENSE), a tabela de terceiros (NOTICE.md) e o texto da licença
# de cada biblioteca em xenia-upstream/third_party/.
#
# Rode depois do setup.sh (que baixa o xenia-upstream e as bibliotecas).
set -euo pipefail
REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT="${REPO}/app/src/main/assets/licenses.txt"
TP="${REPO}/xenia-upstream/third_party"
mkdir -p "$(dirname "${OUT}")"

section() {
  printf '\n\n============================================================\n'
  printf ' %s\n' "$1"
  printf '============================================================\n\n'
}

{
  cat "${REPO}/tools/licenses_header.txt"
  section "Xenia Canary e Xeo — BSD 3-Clause"
  cat "${REPO}/LICENSE"
  section "Lista de bibliotecas de terceiros (NOTICE.md do Xeo)"
  cat "${REPO}/NOTICE.md"

  if [[ -d "${TP}" ]]; then
    for dir in "${TP}"/*/; do
      name="$(basename "${dir}")"
      # Procura arquivos de licença até 2 pastas de profundidade.
      mapfile -t files < <(find "${dir}" -maxdepth 2 -type f \
        \( -iname 'LICENSE*' -o -iname 'LICENCE*' -o -iname 'COPYING*' \
           -o -iname 'COPYRIGHT*' -o -iname 'UNLICENSE*' \) \
        ! -iname '*.py' ! -iname '*.cmake' ! -iname '*.h' ! -iname '*.c' \
        ! -iname '*.cc' ! -iname '*.cpp' ! -iname '*.json' 2>/dev/null | sort)
      [[ ${#files[@]} -eq 0 ]] && continue
      for f in "${files[@]}"; do
        section "${name} — ${f#"${TP}/"}"
        cat "${f}"
      done
    done
  else
    printf '\n(xenia-upstream/third_party não encontrado: rode setup.sh antes)\n'
  fi
} > "${OUT}"

echo "licenses.txt gerado: ${OUT} ($(wc -l < "${OUT}") linhas)"
