#!/bin/bash
# Выдаёт код Premium для одного телефона:  ./premium.sh ABCDE-FGHIJ
# Номер человек видит в приложении: Настройки → Premium. Повторный код для того же телефона выдавать можно.
set -euo pipefail
cd "$(dirname "$0")"
ID=$(printf %s "${1:-}" | tr 'a-z' 'A-Z' | tr -cd 'A-Z2-7')
[ ${#ID} = 10 ] || { echo "Нужен номер из приложения, 10 знаков: ./premium.sh ABCDE-FGHIJ"; exit 1; }
CODE=PRO-$(printf 'raspisanie-premium-1:%s' "$ID" | openssl dgst -sha256 -sign premium.key | base32 -w0 | tr -d =)
echo "$CODE"
[ "${2:-}" = --test ] || echo "$(date +%F) ${ID:0:5}-${ID:5}" >> premium-issued.txt
