// MG4 Voce — ponte per log e allenamenti (Cloudflare Worker).
// L'app manda: POST /upload?path=<percorso>  (corpo = file, intestazione X-MG4-Key = chiave dell'app).
// Il Worker controlla percorso, tipo e dimensione e crea il file nel repository GitHub privato con il SUO token
// (segreto GITHUB_TOKEN): il token non è mai nell'APK.
//
// Variabili (wrangler.toml / pannello Cloudflare):
//   APP_KEY      chiave dell'app (la stessa di tools/relay.txt, riga 2) — segreto
//   GITHUB_TOKEN token "fine-grained" con permesso Contents: Read and write SOLO sui repository dei dati — segreto
//   LOG_REPO     repository dei log         (es. ernestomicco2026-cell/mg4-voice-data)
//   TRAIN_REPO   repository degli allenamenti (può essere lo stesso)

const MAX_BYTES = 1_000_000;
const PATH_RE = /^(MG4Voce|Allenamenti)\/[a-f0-9]{8}\/\d{4}-\d{2}-\d{2}\/[A-Za-z0-9._\-\/]{1,160}\.(txt|json|wav)$/;

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    if (req.method === "GET" && url.pathname === "/") return new Response("MG4 Voce ponte ok");
    if (req.method !== "POST" || url.pathname !== "/upload") return new Response("not found", { status: 404 });
    if (req.headers.get("X-MG4-Key") !== env.APP_KEY) return new Response("forbidden", { status: 403 });

    const path = url.searchParams.get("path") || "";
    if (!PATH_RE.test(path) || path.includes("..")) return new Response("bad path", { status: 400 });
    const body = new Uint8Array(await req.arrayBuffer());
    if (body.length === 0 || body.length > MAX_BYTES) return new Response("bad size", { status: 413 });
    if (path.endsWith(".wav") && !(body[0] === 0x52 && body[1] === 0x49 && body[2] === 0x46 && body[3] === 0x46))
      return new Response("not a wav", { status: 400 });

    const repo = path.startsWith("Allenamenti/") ? env.TRAIN_REPO : env.LOG_REPO;
    // base64 a blocchi (file fino a 1 MB)
    let bin = "";
    for (let i = 0; i < body.length; i += 0x8000) bin += String.fromCharCode.apply(null, body.subarray(i, i + 0x8000));
    const gh = await fetch(`https://api.github.com/repos/${repo}/contents/${path}`, {
      method: "PUT",
      headers: {
        "Authorization": `Bearer ${env.GITHUB_TOKEN}`,
        "Accept": "application/vnd.github+json",
        "User-Agent": "mg4-voce-ponte",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ message: `dati ${path}`, content: btoa(bin) }),
    });
    if (gh.status === 200 || gh.status === 201) return new Response("ok", { status: 201 });
    if (gh.status === 422) return new Response("exists", { status: 409 });   // già caricato (reinvio dalla coda)
    if (gh.status === 403 || gh.status === 429) return new Response("busy", { status: 503 }); // limite GitHub: riprova dopo
    return new Response(`github ${gh.status}`, { status: 502 });
  },
};
