"""Готовит библиотеки Firebase к сборке без Gradle: общий манифест, ресурсы, классы, правила R8."""
import json,os,re,shutil,sys,zipfile
import xml.etree.ElementTree as E
src,out='/root/android-tools/firebase/',sys.argv[1]
APP='kz.ras.app'; SKIP=('firebase-common-ktx','kotlinx-coroutines-play-services')
NS='http://schemas.android.com/apk/res/android'; E.register_namespace('android',NS)
os.makedirs(out+'/jars'); os.makedirs(out+'/res')
perms,parts,pk,rules={},{},[],[]
for g,a,v,f in json.load(open(src+'deps.json')):
    if a in SKIP: continue
    if f.endswith('.jar'): shutil.copy(src+f,f'{out}/jars/{a}.jar'); continue
    z=zipfile.ZipFile(src+f); names=z.namelist()
    for n in names:
        if n=='classes.jar': open(f'{out}/jars/{a}.jar','wb').write(z.read(n))
        elif n.startswith('libs/') and n.endswith('.jar'): open(f'{out}/jars/{a}-{os.path.basename(n)}','wb').write(z.read(n))
        # переводы системных окон Google не нужны
        elif n.startswith('res/') and not n.endswith('/') and not re.match(r'res/values-(?!v\d)',n):
            p=f'{out}/res/{a}/{n[4:]}'; os.makedirs(os.path.dirname(p),exist_ok=True); open(p,'wb').write(z.read(n))
        elif n=='proguard.txt': rules.append(z.read(n).decode())
    root=E.fromstring(z.read('AndroidManifest.xml').decode().replace('${applicationId}',APP)); pk.append(root.get('package'))
    for e in root.iter():
        for k in [k for k in e.attrib if 'schemas.android.com/tools' in k]: del e.attrib[k]
    for e in root.findall('uses-permission')+root.findall('permission'): perms[(e.tag,e.get(f'{{{NS}}}name'))]=e
    ap=root.find('application')
    for e in (ap if ap is not None else []):
        k=(e.tag,e.get(f'{{{NS}}}name'))
        if not k[1]: continue
        if k in parts: parts[k].extend(list(e))  # одна служба из разных библиотек: складываем её meta-data
        else: parts[k]=e
man=open('AndroidManifest.xml').read()
text=lambda e:re.sub(r' xmlns:\w+="[^"]+"','',E.tostring(e,encoding='unicode').strip())
new=[k for k in perms if f'android:name="{k[1]}"' not in man]
man=man.replace('    <application ',''.join('    '+text(perms[k])+'\n' for k in new)+'    <application ',1)
man=man.replace('    </application>','\n'.join(map(text,parts.values()))+'\n    </application>',1)
open(out+'/AndroidManifest.xml','w').write(man)
open(out+'/rules.txt','w').write('\n'.join(rules)); open(out+'/packages','w').write(':'.join(sorted(set(pk))))
print('компонентов',len(parts),'новые разрешения:',[k[1] for k in new])
