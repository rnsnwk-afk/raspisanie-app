#!/bin/bash
# Ставит или обновляет админку на сервере. Бота (hood-worker) не трогает.
set -euo pipefail
cd "$(dirname "$0")"
SSH=(-i "$HOME/.ssh/hood_vps" -o IdentitiesOnly=yes -o BatchMode=yes -o ConnectTimeout=20)
rm -rf ../build/maps; mkdir -p ../build/maps; cp $(ls -t ../releases/mapping-*.txt | head -5) ../build/maps/
tar -cf - admin.py crashes.py admin.html admin.js preview.html preview.js -C ../classes classes.json -C ../build maps -C ../admin ras-admin.service Caddyfile -C .. premium.key firebase-key.json | ssh "${SSH[@]}" "root@${RAS_SERVER:?set RAS_SERVER=your.server.ip}" 'set -e
bot() { systemctl show hood-worker -p MainPID -p NRestarts -p ActiveState | tr "\n" " "; }
B=$(bot); umask 077; W=$(mktemp -d); trap "rm -rf $W" EXIT; tar -C $W --no-same-owner -xf -
id ras-admin >/dev/null 2>&1 || useradd --system --no-create-home --shell /usr/sbin/nologin ras-admin
install -d -m 755 /opt/ras-admin; install -m 644 $W/admin.py $W/crashes.py $W/admin.html $W/admin.js $W/preview.html $W/preview.js $W/classes.json /opt/ras-admin/
install -d -m 750 -o root -g ras-admin /opt/ras-admin/maps; install -m 640 -o root -g ras-admin $W/maps/* /opt/ras-admin/maps/
install -d -m 750 -o root -g ras-admin /etc/ras-admin; install -m 640 -o root -g ras-admin $W/premium.key /etc/ras-admin/
install -m 640 -o root -g ras-admin $W/firebase-key.json /etc/ras-admin/firebase.json
install -d -m 700 -o ras-admin -g ras-admin /var/lib/ras-admin; install -d -m 755 -o ras-admin -g ras-admin /srv/ras-data
[ -f /srv/ras-data/update.json ] || install -m 644 -o ras-admin -g ras-admin /srv/raspisanie/update.json /srv/ras-data/
install -m 644 $W/ras-admin.service /etc/systemd/system/
caddy validate --config $W/Caddyfile --adapter caddyfile >/dev/null 2>&1
[ -f /etc/caddy/Caddyfile.before-admin ] || cp -p /etc/caddy/Caddyfile /etc/caddy/Caddyfile.before-admin
install -m 644 $W/Caddyfile /etc/caddy/Caddyfile
systemctl daemon-reload; systemctl enable -q ras-admin; systemctl restart ras-admin; systemctl reload caddy; sleep 2
echo "админка: $(systemctl is-active ras-admin), caddy: $(systemctl is-active caddy)"
echo "бот до:    $B"; echo "бот после: $(bot)"'
