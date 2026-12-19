import re,glob
root='/home/claude/mg4/app/java/com/mg4/voice/'
files=glob.glob(root+'nlu/*.java')+glob.glob(root+'svc/*.java')+glob.glob(root+'car/*.java')
lit=re.compile(r'"((?:[^"\\]|\\.)*)"')
out=set()
for f in files:
    for line in open(f,encoding='utf-8'):
        s=line.strip()
        if s.startswith('//') or s.startswith('*') or 'Diag.' in s or 'Log.' in s or 'Pattern' in s or 'matches(' in s or 'replaceAll' in s or 'detail' in s: continue
        for m in lit.finditer(line):
            t=m.group(1).replace('\\"','"').replace("\\'","'")
            if not re.search(r'[a-zàèéìòù]{2}',t): continue
            if re.search(r'[=\{\}\[\]\|/\\_<>#@$^*·:]',t): continue
            before=line[:m.start()].rstrip(); after=line[m.end():].lstrip()
            concat = before.endswith('+') or after.startswith('+')
            tmpl = '%s' in t or '%d' in t
            st=t.strip()
            if not (st[-1:] in '.!?' or concat or tmpl): continue
            if not re.match(r'^[A-ZÈÀa-z]',st): continue
            if re.match(r'^[a-z]',st) and not (concat or tmpl): continue
            for part in re.split(r'%[sd]',t):
                part=part.strip()
                if re.search(r'[A-Za-zàèìòù]{2}',part): out.add(part)
for t in sorted(out): print(t)
