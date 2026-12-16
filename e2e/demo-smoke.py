"""
Prova della versione dimostrativa (GitHub Pages) nel browser: nessun server, nessun backend.

  1) cd frontend && npm run build:demo
  2) servire dist-demo in una sottocartella, come fa github.io:
       mkdir -p /tmp/site && rm -rf /tmp/site/teach-english && cp -r frontend/dist-demo /tmp/site/teach-english
       python3 -m http.server 5180 --directory /tmp/site
  3) python e2e/demo-smoke.py   (CHROME_PATH se Chrome non è in /usr/bin/google-chrome)

Controlla anche che durante la prova NON parta nessuna richiesta verso /api: la demo è tutta locale.
"""
import os, re, sys
from playwright.sync_api import sync_playwright

src = open(os.path.join(os.path.dirname(__file__), "smoke.py"), encoding="utf-8").read()
FAKE = re.search(r'FAKE = """(.*?)"""', src, re.S).group(1)

os.makedirs("e2e-out", exist_ok=True)
errors, results, api_calls = [], [], []
def ok(name, cond, extra=""):
    results.append((name, bool(cond), extra)); print(("PASS " if cond else "FAIL ") + name + (" :: " + str(extra) if extra and not cond else ""))

B = "http://127.0.0.1:5180/teach-english/"
TESTO = ("The old lighthouse on the northern coast was built in 1868. For more than a hundred years a keeper "
         "lived there with his family and lit the lamp every evening. In 1987 the lamp was automated, and the "
         "keeper's house became a small museum about the sea.")

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=os.environ.get("CHROME_PATH", "/usr/bin/google-chrome"), headless=True, args=["--no-sandbox"])
    ctx = b.new_context(viewport={"width": 1280, "height": 900}, locale="it-IT")
    ctx.add_init_script(FAKE)
    page = ctx.new_page()
    page.on("request", lambda r: api_calls.append(r.url) if "/api/" in r.url else None)
    page.on("pageerror", lambda e: errors.append("pageerror: " + str(e)))
    page.on("console", lambda m: errors.append("console." + m.type + ": " + m.text) if m.type == "error" else None)

    page.goto(B)
    page.wait_for_selector("text=Nuova lezione", timeout=15000)
    ok("demo: si apre direttamente sulla home, senza login", True)
    ok("demo: banner di versione dimostrativa", page.locator("text=Versione dimostrativa").count() == 1)
    ok("demo: domande d'esempio già approvate", page.locator("text=Tutte le domande approvate (12)").count() == 1 or "12" in page.inner_text("select"))
    ok("demo: la home non avvisa che mancano domande", page.locator("text=Non ci sono ancora domande approvate").count() == 0)

    # interrogazione con un errore tipico
    page.fill("input[type=number]", "2")
    page.click("button:has-text('Inizia la lezione')")
    page.wait_for_url("**#/lesson/*", timeout=10000)
    page.click("text=Inizia a parlare")
    page.wait_for_selector("text=Tocca a te", timeout=5000)
    page.fill("input[placeholder^='Oppure scrivi']", "I am agree with you and I think it is a very good idea")
    page.click("button:has-text('Invia') >> nth=-1")
    page.wait_for_selector("text=I agree", timeout=10000)
    ok("demo: arriva la correzione «I am agree» → «I agree»", True)
    page.screenshot(path="e2e-out/demo-lezione.png", full_page=True)
    page.click("button:has-text('Termina lezione')")
    page.click(".modal button.btn-danger")
    page.wait_for_url("**#/lessons/*", timeout=10000)
    page.wait_for_selector(".md-view", timeout=10000)
    ok("demo: riepilogo in markdown con tabella", page.locator(".md-view table").count() >= 1)
    ok("demo: pulsante scarica .md", page.locator("button:has-text('Scarica .md')").count() == 1)

    # ricarica della pagina su un indirizzo interno: con # non deve dare 404
    page.reload()
    page.wait_for_selector(".md-view", timeout=10000)
    ok("demo: la ricarica su un indirizzo interno funziona (nessun 404)", True)

    # lettura con testo incollato
    page.goto(B)
    page.wait_for_selector("text=Nuova lezione")
    page.click("label:has-text('Comprensione di un testo')")
    page.fill("textarea", TESTO)
    page.fill("input[type=number]", "3")
    page.click("button:has-text('Inizia la lezione')")
    page.wait_for_url("**#/lesson/*", timeout=10000)
    page.wait_for_selector("text=Il testo")
    ok("demo lettura: il testo è accanto alla lezione", "lighthouse" in page.inner_text(".source-text"))
    page.click("text=Inizia a parlare")
    page.wait_for_selector("text=Tocca a te", timeout=5000)
    page.fill("input[placeholder^='Oppure scrivi']", "It was built in 1868 and a keeper lived there with his family")
    page.click("button:has-text('Invia') >> nth=-1")
    page.wait_for_selector("text=Risposta corretta", timeout=10000)
    ok("demo lettura: giudizio sul contenuto", True)

    # immagine: testo di esempio nella casella
    page.click("button:has-text('Termina lezione')")
    page.click(".modal button.btn-danger")
    page.wait_for_url("**#/lessons/*", timeout=10000)
    page.goto(B)
    page.wait_for_selector("text=Nuova lezione")
    page.click("label:has-text('Comprensione di un testo')")
    import io
    from PIL import Image, ImageDraw
    img = Image.new("RGB", (900, 400), "white"); ImageDraw.Draw(img).text((20, 20), "The old lighthouse", fill="black")
    buf = io.BytesIO(); img.save(buf, "PNG")
    page.set_input_files("input[type=file]", files=[{"name": "p.png", "mimeType": "image/png", "buffer": buf.getvalue()}])
    page.wait_for_function("document.querySelector('textarea').value.includes('demo text')", timeout=10000)
    ok("demo lettura: l'immagine (ridotta nel browser) produce un testo di esempio", True)

    # ricerca
    page.goto(B + "#/lessons")
    page.wait_for_selector(".list-group-item-action")
    page.fill("#f-q", "lighthouse")
    page.wait_for_function("document.querySelectorAll('.list-group-item-action').length === 1", timeout=8000)   # dopo il ritardo di 300 ms
    ok("demo: la ricerca trova la lezione dal testo letto", page.locator(".list-group-item-action:has-text('Comprensione di un testo')").count() == 1)
    page.screenshot(path="e2e-out/demo-ricerca.png", full_page=True)

    # dopo il ricarico le lezioni restano (localStorage)
    page.reload()
    page.wait_for_selector(".list-group-item-action")
    ok("demo: le lezioni restano dopo il ricarico", page.locator(".list-group-item-action").count() >= 2)

    # uscita e rientro
    page.click("button:has-text('Esci')")
    page.wait_for_selector("text=qualsiasi utente e password")
    page.fill("#u", "chiunque"); page.fill("#p", "x"); page.click("button.btn-primary")
    page.wait_for_selector("text=Cerca nelle lezioni")      # si torna dove si era (la pagina Lezioni)
    ok("demo: login con credenziali qualsiasi, si torna alla pagina di prima", True)
    b.close()

ok("demo: nessuna richiesta verso /api", not api_calls, api_calls[:3])
print("\nERRORI BROWSER:", errors if errors else "nessuno")
failed = [r for r in results if not r[1]]
print(f"\n{len(results)-len(failed)}/{len(results)} controlli superati")
sys.exit(1 if failed or errors else 0)
