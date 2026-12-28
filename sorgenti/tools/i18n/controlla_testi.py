# -*- coding: utf-8 -*-
"""1.0.0-beta.18 (issue #3): controllo automatico dei testi italiani rimasti senza traduzione.

    python3 tools/i18n/controlla_testi.py            (anche dentro build.sh: la build si ferma se manca qualcosa)

Cerca nel codice le scritte in italiano che l'utente puo' vedere o sentire e controlla che ci siano nella tabella
inglese (app/assets/i18n/en.tsv, che ha le stesse frasi di fr.tsv e pl.tsv): intere, come modello con {0}, oppure
come pezzo di una frase composta dal codice. Restano fuori, di proposito:
 - le righe del log tecnico (Diag, Log, TrainingLog, dettagli dei passi), che restano in italiano;
 - le regole e le frasi dei comandi italiani (cartella nlu), che sono l'italiano che l'interprete capisce;
 - le schermate della modalita' tecnica (7 tocchi + codice) e i file solo tecnici (elenco TECNICI sotto);
 - le scritte dell'elenco tools/i18n/non-tradurre.txt (una per riga, con il motivo).
"""
import glob
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SRC = os.path.join(ROOT, "app", "java", "com", "mg4", "voice")

# modalita' tecnica (si apre con 7 tocchi sulla versione + codice) e file che scrivono solo nel log
TECNICI = {
    "ui/SettingsActivity.java", "ui/DiagActivity.java", "ui/GuidedCheck.java",
    "svc/Diag.java", "svc/Privacy.java", "svc/Actions.java", "svc/LogUploader.java", "svc/Perms.java",
    "svc/VoiceFocus.java", "svc/OriginalAssistant.java", "svc/Training.java", "svc/VrCall.java", "svc/Avvio.java",
    "svc/TrainingLog.java", "audio/Ducker.java", "audio/ClipVoice.java", "audio/WakeWord.java", "car/Car.java",
    "car/ServiceLink.java", "svc/Phone.java",
    # 1.0.0-beta.23: scrivono solo righe del log / verifica.* (officina comune, tema, regola delle Novità, marcia)
    "svc/Officina.java", "svc/OfficinaStato.java", "svc/NovitaRegola.java", "svc/RegoleAggiornamento.java",
    "ui/VoiceTheme.java", "car/Veicolo.java",
}
LOG = re.compile(r'Diag\.|\bLog\.[deiwv]\(|TrainingLog\.|Store\.|Avvio\.|\.put\(|throw new|why\.append|\bdetail\s*=|\.detail\b|'
                 r'Pattern\.compile|matches\(|replaceAll|\.replace\(|split\(|contains\(|equals\(|startsWith|endsWith|'
                 r'new Thread\(|lastSummary|engineStatus|\bsb\.append|\bd\.append|essBad\.append|Diag\b')
LIT = re.compile(r'"((?:[^"\\]|\\.)*)"')
IT = re.compile(r"(?<![\w.])(il|la|le|gli|non|che|per|con|dì|di|del|della|dei|un|una|è|sono|accendi|spegni|metti|apri|"
                r"chiudi|ancora|prova|frase|voce|microfono|auto|riprova|scarica|pacchetto|lingua|ascolto|allenamento|"
                r"attendi|tocca|premi|ho|hai|vuoi|alza|abbassa|questa|questo|nessuna|nessun|tutte|tutti|si)(?!\w)", re.I)


def keys():
    out = []
    with open(os.path.join(ROOT, "app", "assets", "i18n", "en.tsv"), encoding="utf-8") as f:
        for line in f:
            if "\t" in line and not line.startswith("#"):
                out.append(line.split("\t", 1)[0].replace("\\n", "\n"))
    return out


def allowed():
    p = os.path.join(ROOT, "tools", "i18n", "non-tradurre.txt")
    s = set()
    if os.path.exists(p):
        for line in open(p, encoding="utf-8"):
            line = line.rstrip("\n")
            if line and not line.startswith("#"):
                s.add(line.split("\t", 1)[0].replace("\\\\", "\x00").replace("\\n", "\n").replace("\x00", "\\"))
    return s


def main():
    ks = keys()
    blob = "\x00".join(ks)
    ok = allowed()
    miss = {}
    for f in sorted(glob.glob(os.path.join(SRC, "**", "*.java"), recursive=True)):
        rel = os.path.relpath(f, SRC).replace(os.sep, "/")
        if rel.startswith("nlu/") or rel in TECNICI:
            continue
        block = False
        for n, line in enumerate(open(f, encoding="utf-8").read().split("\n"), 1):
            s = line.strip()
            if block:
                block = "*/" not in s
                continue
            if s.startswith("/*"):
                block = "*/" not in s
                continue
            if s.startswith("*") or s.startswith("//"):
                continue
            code = re.sub(r'//[^"]*$', "", line)
            if LOG.search(code):
                continue
            for m in LIT.finditer(code):
                t = m.group(1).replace('\\"', '"').replace("\\n", "\n").replace("\\'", "'")
                if len(re.sub(r"[^A-Za-zàèéìòù]", "", t)) < 3 or not IT.search(t):
                    continue
                if t in ok or (t.strip() and t.strip() in blob):
                    continue
                # pezzo di una frase composta dal codice: ogni riga, senza punteggiatura ai bordi, sta in una frase
                pieces = [x.strip(' "()·:;,.-\u201c\u201d') for x in t.split("\n")]
                pieces = [x for x in pieces if len(re.sub(r"[^A-Za-zàèéìòù]", "", x)) >= 3]
                if pieces and all(x in blob for x in pieces):
                    continue
                miss.setdefault(t, rel + ":" + str(n))
    if miss:
        print("testi italiani senza traduzione (aggiungili in tools/i18n/frasi*.py, o in non-tradurre.txt col motivo):")
        for t, w in sorted(miss.items(), key=lambda x: x[1]):
            print("   ", w.ljust(34), repr(t))
        return 1
    print("    testi: nessuna scritta italiana senza traduzione (" + str(len(ks)) + " frasi in tabella)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
