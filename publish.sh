#!/bin/bash
# Главное расписание лежит на сервере, его меняет админка. Этот скрипт:
#   ./publish.sh             выложить новую версию приложения, расписание не трогать
#   ./publish.sh --pull      скачать расписание с сервера в school.json
#   ./publish.sh --schedule  выложить и school.json (сначала --pull, потом правка)
#   добавь --check           только проверить, ничего не выкладывать
set -euo pipefail
cd "$(dirname "$0")"
URL=https://${RAS_DOMAIN:-your-domain}; HOST="root@${RAS_SERVER:?set RAS_SERVER=your.server.ip}"
T=${ANDROID_TOOLS:-/root/android-tools}
SSH=(-i "$HOME/.ssh/hood_vps" -o IdentitiesOnly=yes -o BatchMode=yes -o ConnectTimeout=20)
MODE=app; CHECK=
for a in "$@"; do case $a in --pull) MODE=pull ;; --schedule) MODE=schedule ;; --check) CHECK=1 ;; *) echo "Не знаю: $a"; exit 1 ;; esac; done
[ -f build/Raspisanie.apk ] || ./build.sh
OUT=build/out; rm -rf $OUT; mkdir -p $OUT
curl -fsS -m 30 -o build/live.json $URL/update.json || { echo "Не смог скачать расписание с сервера"; exit 1; }
BADGE=$(aapt dump badging build/Raspisanie.apk | head -1)
python3 - "$BADGE" $OUT $MODE <<'P'
import json,re,sys,hashlib,shutil
out,mode=sys.argv[2:4]
live=json.load(open('build/live.json'))
body=lambda d:{k:v for k,v in d.items() if k not in('data','app')}
def store(d): json.dump({**body(d),'data':d['data']},open('school.json','w'),ensure_ascii=False,indent=1)
if mode=='pull':
    store(live); print('school.json обновлён с сервера, расписание №%d'%live['data']); sys.exit()
new=dict(live)
if mode=='schedule':
    mine=json.load(open('school.json'))
    if mine.get('data')!=live['data']: sys.exit('На сервере уже другое расписание. Сохрани свои правки отдельно, сделай --pull и повтори')
    if body(mine)!=body(live): new={**body(mine),'data':live['data']+1,'app':live['app']}
code=int(re.search(r"versionCode='(\d+)'",sys.argv[1])[1]); name=re.search(r"versionName='([^']+)'",sys.argv[1])[1]
if code>live['app']['code']:
    f=f'Raspisanie-{code}.apk'
    for n in (f,'Raspisanie.apk'): shutil.copy('build/Raspisanie.apk',f'{out}/{n}')
    new['app']={'code':code,'name':name,'file':f,'sha256':hashlib.sha256(open('build/Raspisanie.apk','rb').read()).hexdigest()}
for f in ('index.html','privacy.html'): shutil.copy('site/'+f,out)
if new==live: open(out+'/same','w').close()
json.dump(new,open(out+'/update.json','w'),ensure_ascii=False,indent=1)
P
[ $MODE = pull ] && exit 0
java -cp build/test:$T/json.jar kz.ras.app.CheckSchool $OUT/update.json
[ -n "$CHECK" ] && exit 0
if [ -f $OUT/same ]; then echo "Ничего не изменилось"; exit 0; fi
WAS=$(sha256sum < build/live.json | cut -d' ' -f1)
# update.json последним и одной заменой; если админка успела сохранить своё, ничего не трогаем
tar -C $OUT --owner=0 --group=0 --mode=u=rwX,go=rX -cf - . | ssh "${SSH[@]}" $HOST "set -e
W=/srv/raspisanie; D=\$W; [ -d /srv/ras-data ] && D=/srv/ras-data
rm -rf \$W/.new; mkdir \$W/.new; tar -C \$W/.new --no-same-owner -xf -; cd \$W/.new
for f in *.apk index.html privacy.html; do [ -f \$f ] && mv -f \$f ..; done
[ \"\$(sha256sum < \$D/update.json | cut -d' ' -f1)\" = $WAS ] || { echo 'Расписание только что изменили в админке. Запусти ещё раз'; rm -rf \$W/.new; exit 1; }
cp update.json \$D/.pub; [ \$D = \$W ] || chown ras-admin:ras-admin \$D/.pub; chmod 644 \$D/.pub; mv -f \$D/.pub \$D/update.json
cd /; rm -rf \$W/.new"
curl -sS -m 30 $URL/update.json | cmp - $OUT/update.json
read -r SHA FILE < <(python3 -c "import json;a=json.load(open('$OUT/update.json'))['app'];print(a['sha256'],a['file'])")
[ "$(curl -sS -m 60 $URL/$FILE | sha256sum | cut -d' ' -f1)" = "$SHA" ] || { echo "APK на сервере не совпадает!"; exit 1; }
[ $MODE = schedule ] && python3 -c "
import json; d=json.load(open('$OUT/update.json')); d.pop('app'); json.dump(d,open('school.json','w'),ensure_ascii=False,indent=1)"
echo "Выложено и проверено: $URL"
