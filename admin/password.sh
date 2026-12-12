#!/bin/bash
# Задаёт или меняет пароль админки. Сам пароль никуда не уходит, на сервер попадает только его отпечаток.
set -euo pipefail
read -rsp "Придумай пароль, от 12 знаков, буквы и цифры: " A; echo
[ ${#A} -ge 12 ] || { echo "Слишком короткий, нужно от 12 знаков"; exit 1; }
[[ $A =~ [0-9] && $A =~ [^0-9] ]] || { echo "Нужны и буквы, и цифры"; exit 1; }
[ "$(printf %s "$A" | grep -o . | sort -u | wc -l)" -ge 7 ] || { echo "Слишком простой: мало разных знаков"; exit 1; }
read -rsp "Повтори: " B; echo
[ "$A" = "$B" ] || { echo "Не совпали"; exit 1; }
printf %s "$A" | python3 -c '
import sys,hashlib,secrets
s=secrets.token_bytes(16); print(s.hex(),hashlib.scrypt(sys.stdin.buffer.read(),salt=s,n=2**14,r=8,p=1).hex())' |
ssh -i "$HOME/.ssh/hood_vps" -o IdentitiesOnly=yes -o BatchMode=yes "root@${RAS_SERVER:?set RAS_SERVER=your.server.ip}" 'umask 027; cat > /etc/ras-admin/.new && chgrp ras-admin /etc/ras-admin/.new && chmod 640 /etc/ras-admin/.new && mv /etc/ras-admin/.new /etc/ras-admin/password'
echo "Готово. Вход: https://${RAS_DOMAIN:-your-domain}/admin/"
