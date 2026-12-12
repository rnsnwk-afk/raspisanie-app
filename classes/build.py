"""Собирает 56.txt и 711.txt в classes.json и печатает, что стоит проверить."""
import re,json,collections,os
os.chdir(os.path.dirname(os.path.abspath(__file__)))
N={'М':'Математика','Р':'Русский','Л':'Литература','К':'Казахский','А':'Английский','И':'Информатика','Е':'Естествознание','ИК':'История','ВИ':'Вс. история','Т':'Труд','Ф':'Физра','МУ':'Музыка','АЛ':'Алгебра','ГМ':'Геометрия','ГГ':'География','ФЗ':'Физика','Х':'Химия','Б':'Биология','П':'Основы права','НВП':'НВП'}
D=['mon','tue','wed','thu','fri']; RU=['понедельник','вторник','среда','четверг','пятница']
LAT=dict(zip('АБВГДЕЛ','abvgdel'))
cls=collections.OrderedDict(); blanks=[]; busy=collections.defaultdict(list)
for f,shift in (('56.txt',2),('711.txt',1)):
    for line in open(f,encoding='utf-8'):
        line=line.strip()
        if not line or line[0]=='#': continue
        if line[0]=='[': d=D.index(line[1:-1]); continue
        name,rest=line.split(':'); c=cls.setdefault(name,{'id':re.sub(r'\D','',name)+LAT[name[-1]],'name':name,'shift':shift,'days':[None]*5+[[]]})
        assert c['days'][d] is None,(name,d)
        out=[]
        for i,x in enumerate(rest.split()):
            m=re.fullmatch(r'([А-Я]+)([\d/]*)([?!]?)',x); assert m and m[1] in N,x
            assert all(re.fullmatch(r'[123]\d\d',r) for r in m[2].split('/') if m[2]),x
            if m[3]=='?': blanks.append({'class':name,'day':RU[d],'lesson':i+1,'subject':N[m[1]]})
            out.append(N[m[1]]+'|'+m[2])
            for r in set(m[2].split('/'))-{''}: busy[(shift,d,i+1,r)].append(f'{name} {N[m[1]]}')
        assert 4<len(out)<8,(name,d,out); c['days'][d]=out
assert all(None not in c['days'] for c in cls.values())
order=sorted(cls.values(),key=lambda c:(int(re.sub(r'\D','',c['name'])),c['name'][-1]))
same=[{'day':RU[d],'lesson':l,'room':r,'who':w} for (s,d,l,r),w in sorted(busy.items()) if len(w)>1]
bells={1:[["8:00-8:40","8:45-9:25","9:40-10:20","10:35-11:15","11:25-12:05","12:15-12:55","13:00-13:40"],["8:00-8:25","8:30-9:05","9:20-9:55","10:10-10:45","10:55-11:30","11:40-12:15","12:20-12:55","13:00-13:30"]],
2:[["13:45-14:25","14:30-15:10","15:25-16:05","16:20-17:00","17:15-17:55","18:00-18:40"],["-","14:15-14:50","14:55-15:30","15:45-16:20","16:35-17:10","17:25-18:00","18:05-18:40"]]}
json.dump({'classes':order,'bells':bells,'blanks':blanks,'same':same,'notes':[l.strip() for l in open('notes.txt',encoding='utf-8') if l.strip()]},open('classes.json','w'),ensure_ascii=False,separators=(',',':'))
print(len(order),'классов:',' '.join(c['name'] for c in order)); print('уроков',sum(len(d) for c in order for d in c['days']),'без кабинета (не прочитан):',len(blanks)); print('один кабинет у двух классов:',len(same))
for x in same: print('  ',x['day'],x['lesson'],'урок, каб.',x['room'],'|',' + '.join(x['who']))
live=json.load(open('/root/ras/school.json')) if os.path.exists('/root/ras/school.json') else None
print('9Д как в приложении:', live and live['days']==cls['9Д']['days'])
