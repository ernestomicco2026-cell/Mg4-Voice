import json,hashlib,os,subprocess,sys
d=json.load(open('/home/claude/clips/items.json'))
A='/home/claude/mg4/app/assets/voce'
AF="silenceremove=start_periods=1:start_threshold=-45dB:start_silence=0.03,areverse,silenceremove=start_periods=1:start_threshold=-45dB:start_silence=0.05,areverse"
for v in ('sara','nicola'):
    os.makedirs(f'{A}/{v}',exist_ok=True); idx=[]; miss=0
    for k,t in d.items():
        h=hashlib.sha1(k.encode()).hexdigest()[:12]
        w=f'/home/claude/clips/wav/{v}/{h}.wav'; o=f'{A}/{v}/{h}.ogg'
        if not os.path.exists(w): miss+=1; continue
        if not os.path.exists(o):
            subprocess.run(['ffmpeg','-v','error','-y','-i',w,'-af',AF,'-ac','1','-ar','22050','-c:a','libvorbis','-q:a','2',o],check=True)
        idx.append(f'{k}\t{h}.ogg')
    open(f'{A}/{v}/index.txt','w').write('\n'.join(idx)+'\n')
    print(v,len(idx),'mancanti',miss)
