#!/usr/bin/env python3
"""Controllo di compatibilità con Android 9, lanciato da build.sh dopo javac (1.0.0-beta.9).

Nasce dal crash della beta.8 (108): un'espressione regolare con Pattern.UNICODE_CHARACTER_CLASS funzionava
sul computer ma Android la rifiuta ("Unsupported flags: 256"), e l'app si chiudeva a ogni comando.

Controlla:
  1. i sorgenti: niente UNICODE_CHARACTER_CLASS, CANON_EQ, "(?U" (non supportati da Android);
  2. le classi compilate: nessuna chiamata a Pattern.compile con i flag 128 o 256, anche scritti come numero;
  3. i metodi chiamati: niente API Java più nuove di Android 9 (per esempio String.isBlank, List.of).
Se trova qualcosa si ferma con un errore e la compilazione non produce l'APK.

Uso: python3 tools/controlla-android.py <cartella sorgenti java> <cartella classi>
"""
import os
import re
import subprocess
import sys

SRC, CLASSES = sys.argv[1], sys.argv[2]

FORBIDDEN_SRC = [
    (re.compile(r"UNICODE_CHARACTER_CLASS"), "Pattern.UNICODE_CHARACTER_CLASS non esiste su Android (crash beta.8)"),
    (re.compile(r"CANON_EQ"), "Pattern.CANON_EQ non è supportato da Android"),
    (re.compile(r"\(\?[a-zA-Z]*U[a-zA-Z]*[):]"), "il flag (?U) nelle espressioni regolari non esiste su Android"),
]
BAD_FLAGS = 128 | 256

# API di Java 9+ che su Android 9 (API 28) non ci sono
NEW_APIS = [
    "java/lang/String.isBlank", "java/lang/String.strip", "java/lang/String.lines", "java/lang/String.repeat",
    "java/util/List.of", "java/util/Set.of", "java/util/Map.of", "java/util/Map.entry", "java/util/List.copyOf",
    "java/util/Optional.isEmpty", "java/util/Optional.orElseThrow:()", "java/io/InputStream.readAllBytes",
    "java/io/InputStream.transferTo", "java/nio/file/Files.readString", "java/nio/file/Files.writeString",
    "java/util/regex/Matcher.results", "java/lang/Character.toString:(I)",
]

errors = []

for root, _, files in os.walk(SRC):
    for f in files:
        if not f.endswith(".java"):
            continue
        path = os.path.join(root, f)
        for i, line in enumerate(open(path, encoding="utf-8"), 1):
            code = line.split("//", 1)[0]
            for rx, why in FORBIDDEN_SRC:
                if rx.search(code):
                    errors.append(f"{os.path.relpath(path, SRC)}:{i}: {why}")

classes = [os.path.join(r, f) for r, _, fs in os.walk(CLASSES) for f in fs if f.endswith(".class")]
out = ""
for i in range(0, len(classes), 200):
    p = subprocess.run(["javap", "-c", "-p"] + classes[i:i + 200], capture_output=True, text=True)
    out += p.stdout

cls = "?"
prev = ""
push = re.compile(r"\s(iconst_(m1|\d)|bipush\s+(-?\d+)|sipush\s+(-?\d+)|ldc\w*\s+#\d+\s+//\s+int\s+(-?\d+))")
for line in out.splitlines():
    m = re.match(r"^(?:public |final |abstract |private |protected |static )*(?:class|interface|enum) (\S+)", line)
    if m:
        cls = m.group(1)
    if "java/util/regex/Pattern.compile:(Ljava/lang/String;I)" in line:
        pm = push.search(prev)
        if pm:
            v = pm.group(2) or pm.group(3) or pm.group(4) or pm.group(5)
            v = -1 if v == "m1" else int(v)
            if v & BAD_FLAGS:
                errors.append(f"{cls}: Pattern.compile con flag {v}: Android accetta solo 1, 2, 4, 8, 16, 32, 64")
    for api in NEW_APIS:
        key = api if ":" in api else api + ":"
        if "Method " + key in line:
            errors.append(f"{cls}: {api.split(':')[0]} non esiste su Android 9")
    if line.strip():
        prev = line

if errors:
    print("    CONTROLLO ANDROID FALLITO:")
    for e in sorted(set(errors)):
        print("     -", e)
    sys.exit(1)
print(f"    classi controllate: {len(classes)}, nessun problema")
