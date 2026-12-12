#!/bin/bash
# Сборка APK без Gradle. Результат: build/Raspisanie.apk
set -euo pipefail
cd "$(dirname "$0")"
T=${ANDROID_TOOLS:-/root/android-tools}; P=$T/platform/android-34
rm -rf build; mkdir -p build/{gen,classes,dex,test,stubs}
javac -encoding UTF-8 -cp $T/json.jar -d build/test src/kz/ras/app/{Timetable,School,Theme,Premium}.java test/*.java
java -cp build/test:$T/json.jar kz.ras.app.TimetableTest school.json "$(./premium.sh TESTA-TESTB --test)"
F=build/fb; python3 firebase.py $F
aapt2 compile --dir res -o build/res.zip
mkdir -p build/flat; for d in $F/res/*/; do aapt2 compile --dir $d -o build/flat/$(basename $d).zip; done
aapt2 link -A assets -I $P/android.jar --manifest $F/AndroidManifest.xml --auto-add-overlay --extra-packages "$(cat $F/packages)" \
  --proguard build/keep.txt --java build/gen -o build/base.apk $(printf -- '-R %s ' build/flat/*.zip) -R build/res.zip
CP=$(ls $F/jars/*.jar | tr '\n' ':')
javac -nowarn -source 8 -target 8 -bootclasspath $P/android.jar -d build/stubs stubs/java/lang/invoke/LambdaMetafactory.java
javac -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath build/stubs:$P/android.jar -cp "$CP" -d build/classes $(find src build/gen -name '*.java')
(cd build/classes && jar cf ../app.jar .)
printf '%s\n' '-printmapping mapping.txt' '-renamesourcefileattribute x' '-keepattributes SourceFile,LineNumberTable' '-dontwarn **' '-ignorewarnings' '-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod' >> build/keep.txt
java -Xmx1200m -cp $T/r8.jar com.android.tools.r8.R8 --release --min-api 29 --lib $P/android.jar --pg-conf build/keep.txt --pg-conf $F/rules.txt --output build/dex build/app.jar $F/jars/*.jar
(cd build/dex && aapt add ../base.apk classes*.dex >/dev/null)
zipalign -f 4 build/base.apk build/aligned.apk
# Ключ хранить: без него обновление не встанет поверх старой версии
[ -f ras.keystore ] || keytool -genkeypair -keystore ras.keystore -storepass raspisanie -alias ras -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Raspisanie" 
apksigner sign --ks ras.keystore --ks-pass pass:raspisanie --out build/Raspisanie.apk build/aligned.apk
apksigner verify -v build/Raspisanie.apk | head -4
ls -la build/Raspisanie.apk
# Код скрыт (имена заменены). Карта имён нужна, чтобы разбирать ошибки; никому не отдавать
VN=$(aapt dump badging build/Raspisanie.apk | sed -n "s/.*versionName='\([^']*\)'.*/\1/p" | head -1)
mkdir -p releases; cp build/mapping.txt "releases/mapping-$VN.txt"
# Каждая готовая сборка сразу попадает в «Загрузки» телефона
DL=/storage/emulated/0/Download
if [ -d $DL ]; then
  V=$(aapt dump badging build/Raspisanie.apk | sed -n "s/.*versionName='\([^']*\)'.*/\1/p" | head -1)
  cp build/Raspisanie.apk "$DL/Raspisanie-$V.apk"
  cmp build/Raspisanie.apk "$DL/Raspisanie-$V.apk" && echo "В «Загрузках»: Raspisanie-$V.apk"
  timeout 20 /data/data/com.termux/files/usr/bin/termux-media-scan "$DL/Raspisanie-$V.apk" >/dev/null 2>&1 || true
fi
