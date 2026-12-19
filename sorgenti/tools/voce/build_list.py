import re, hashlib, json
def accents(s):
    return re.sub(r"([aeiouAEIOU])'(?=[\s.,;:!?]|$)", lambda m: {'a':'à','e':'è','i':'ì','o':'ò','u':'ù','A':'À','E':'È','I':'Ì','O':'Ò','U':'Ù'}[m.group(1)], s)
def key(s):
    s=accents(s).lower()
    s=re.sub(r'(\d)[.,](\d)', r'\1 virgola \2', s)
    s=re.sub(r"[^a-zàèéìòù0-9' ]", ' ', s)
    return re.sub(r'\s+',' ',s).strip()
items={}
def add(t, text=None):
    t=t.strip()
    if not t: return
    k=key(t)
    if k and k not in items: items[k]=accents(text or t)
JUNK=set("Brano salvato?|Chiamate recenti vuote?|Musica a schermo?|Muto?|Preferite vuote?|Preferiti vuoti?|Radio a schermo?|Radio salvata?|Radio suona?|Schermo max?|Schermo min?|Volume max?|Volume min?|Sorgente prec.|In ascolto...|Ti ascolto...|Bearer|Comando non ancora supportato.".split('|'))
for l in open('runtime.txt'):
    l=l.strip()
    if '%s' in l or re.match(r'(Chiamo [A-Z]|Imposto \d|Ventola al livello \d)',l): continue
    add(l)
for l in open('cand.txt'):
    l=l.strip()
    if l in JUNK: continue
    if re.match(r'^[a-z]',l) and l not in ('chilometri di autonomia.','gradi.','per cento.','in rubrica. Dimmi il numero.','tra le stazioni.','megahertz','gradi'): continue
    if l in ('Non conosco il comando "',): continue
    add(l)
for w in ['Chiamo','Non trovo','Sintonizzo','Metto','Hai circa','La batteria è al','La temperatura impostata è','e','virgola','punto','megahertz','gradi','per cento','Prova: ho capito.','Prova: non ho capito.','Non ho capito. Riprova quando vuoi.','A dopo.','Di nulla!','Bene! A dopo.','Tutto bene, pronta a guidare con te.','Ecco le chiamate perse.','Ripeto questo brano.','Ripeto tutti i brani.','Riproduzione casuale.','Volume al massimo.','Volume al minimo.']:
    add(w)
add("Ciao, sono il tuo assistente MG. Mi senti bene?", "Ciao, sono il tuo assistente emme gi. Mi senti bene?")
add("Il microfono è usato da un'altra app, riprova tra poco.")
add("Sto ancora preparando il riconoscimento vocale, riprova tra qualche secondo.")
add("Non ho sentito nulla.")
for n in range(16,32): add(f"Imposto {n} gradi.")
for n in range(1,12): add(f"Ventola al livello {n}.")
for n in range(15,32): add(f"La temperatura impostata è {n} gradi.")
for n in range(0,101): add(f"La batteria è al {n} per cento.")
for who in ['guidatore','passeggero']:
    add(f"Spengo il sedile {who}."); add(f"Premo il riscaldamento del sedile {who}."); add(f"Il sedile {who} è già spento.")
    for n in (1,2,3): add(f"Sedile {who} al livello {n}."); add(f"Il sedile {who} è già al livello {n}.")
for n in range(0,601): add(str(n))
for n in range(87,109): pass
json.dump(items, open('items.json','w'), ensure_ascii=False, indent=0)
print(len(items))
