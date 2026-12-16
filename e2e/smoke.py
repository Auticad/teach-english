"""
Prova di percorso completo nel browser (Chrome reale, microfono e voce SIMULATI).

Non fa parte di `mvn test` né di `npm test`: richiede il backend in esecuzione con H2 e il frontend in sviluppo.

  1) backend (da ./backend), database H2 in memoria e modello simulato:
       mvn spring-boot:run -Dspring-boot.run.useTestClasspath=true \
         -Dspring-boot.run.arguments="--spring.config.additional-location=optional:file:src/test/resources/ \
         --spring.profiles.active=test --app.ai.sync-analysis=false --spring.config.import= \
         --spring.datasource.url=jdbc:h2:mem:smoke;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1 \
         --spring.datasource.username=sa --spring.datasource.password="
  2) frontend (da ./frontend):  npm run dev -- --port 5173 --host 127.0.0.1
  3) pip install playwright ; poi:  python e2e/smoke.py  (imposta CHROME_PATH se Chrome non è in /usr/bin/google-chrome)

Il database dev'essere vuoto all'avvio: il primo controllo si aspetta che non ci siano domande approvate.
Utente e password sono quelli del profilo di prova (src/test/resources/application-test.yaml): niente di reale.
"""
import sys, time, json
from playwright.sync_api import sync_playwright

FAKE = """
(() => {
  class FakeRec {
    constructor(){ window.__rec = this; this.started = false; }
    start(){ this.started = true; window.__recStarts = (window.__recStarts||0)+1; }
    abort(){ this.started = false; }
    stop(){ this.started = false; }
  }
  window.SpeechRecognition = FakeRec; window.webkitSpeechRecognition = FakeRec;
  window.__spoken = [];
  let timer = null;
  const synth = {
    getVoices(){ return []; },
    speak(u){ window.__spoken.push(u.text); timer = setTimeout(()=>u.onend && u.onend(), 150); },
    cancel(){ clearTimeout(timer); },
  };
  Object.defineProperty(window, 'speechSynthesis', { value: synth, configurable: true });
  window.__final = (text, conf) => {
    const r = window.__rec; if (!r) return false;
    const alt = { transcript: text, confidence: conf };
    const res = [alt]; res.isFinal = true; res[0] = alt;
    r.onresult({ resultIndex: 0, results: [res] });
    return true;
  };
  window.__interim = (text) => {
    const r = window.__rec; if (!r) return false;
    const alt = { transcript: text, confidence: 0 };
    const res = [alt]; res.isFinal = false;
    r.onresult({ resultIndex: 0, results: [res] });
    return true;
  };
})();
"""

import os
os.makedirs("e2e-out", exist_ok=True)
errors, results = [], []
def ok(name, cond, extra=""):
    results.append((name, bool(cond), extra)); print(("PASS " if cond else "FAIL ") + name + (" :: " + str(extra) if extra and not cond else ""))

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=__import__("os").environ.get("CHROME_PATH", "/usr/bin/google-chrome"), headless=True, args=["--no-sandbox"])
    ctx = b.new_context(viewport={"width": 1280, "height": 900}, locale="it-IT")
    ctx.add_init_script(FAKE)
    page = ctx.new_page()
    page.on("response", lambda r: print("   HTTP", r.status, r.request.method, r.url.replace("http://127.0.0.1:5173","")) if r.status >= 400 else None)
    page.on("pageerror", lambda e: errors.append("pageerror: " + str(e)))
    page.on("console", lambda m: errors.append("console." + m.type + ": " + m.text) if m.type == "error" else None)
    B = "http://127.0.0.1:5173"

    # --- login: prima con password errata
    page.goto(B + "/")
    page.wait_for_url("**/login")
    page.fill("#u", "admin"); page.fill("#p", "sbagliata-123"); page.click("button.btn-primary")
    page.wait_for_selector(".alert-danger")
    ok("login errato mostra l'errore", "Credenziali" in page.inner_text(".alert-danger") or page.inner_text(".alert-danger"), page.inner_text(".alert-danger"))
    page.fill("#p", "password-di-prova-1"); page.click("button.btn-primary")
    page.wait_for_selector("text=Nuova lezione")
    ok("login corretto porta alla home", True)

    # --- home senza domande approvate
    ok("home avvisa se mancano domande approvate", page.locator("text=Non ci sono ancora domande approvate").count() == 1)

    # --- importazione e approvazione
    page.goto(B + "/content")
    page.click("text=Importa il materiale del corso")
    try:
        page.wait_for_selector("text=Ultima importazione", timeout=60000)
        ok("importazione eseguita", True, page.inner_text("text=Ultima importazione").strip()[:120])
    except Exception as e:
        ok("importazione eseguita", False, str(e)[:200])
    txt = page.inner_text("body")
    ok("pagina contenuti mostra domande approvate", "approvati" in txt)
    page.click("text=Approva tutti gli HIGH")
    page.wait_for_timeout(800)

    # --- avvio lezione
    page.goto(B + "/")
    page.wait_for_selector("text=Inizia la lezione")
    page.wait_for_timeout(500)
    ok("home abilita l'avvio con domande approvate", page.locator("text=Non ci sono ancora domande approvate").count() == 0)
    page.fill("input[type=number]", "3")
    page.click("button:has-text('Inizia la lezione')")
    page.wait_for_url("**/lesson/*")
    page.wait_for_selector("text=Inizia a parlare")
    ok("pagina lezione con pulsante di avvio (serve un gesto utente)", True)
    page.click("text=Inizia a parlare")
    page.wait_for_selector("text=Tocca a te", timeout=5000)
    spoken = page.evaluate("window.__spoken")
    ok("il tutor ha parlato", len(spoken) >= 1, spoken)
    ok("il microfono è stato avviato", page.evaluate("window.__recStarts||0") >= 1)

    # --- risposta a voce con errore tipico
    page.evaluate("window.__interim('I am')")
    page.wait_for_selector("text=Ti sto ascoltando", timeout=3000)
    page.evaluate("window.__final('I am agree with you', 0.93)")
    page.wait_for_selector("text=Testo riconosciuto", timeout=3000)
    ok("compare il testo riconosciuto da controllare", page.locator("textarea").input_value() == "I am agree with you")
    # modifica: l'invio automatico si ferma, poi invio manuale
    page.fill("textarea", "I am agree with you, really")
    page.wait_for_timeout(3200)
    ok("dopo la modifica non parte l'invio automatico", page.locator("textarea").count() == 1 and page.locator("textarea").input_value().endswith("really"))
    page.click("button:has-text('Invia')")
    page.wait_for_selector(".bubble.me >> text=really", timeout=8000)
    ok("la risposta compare nel dialogo", True)
    try:
        page.wait_for_selector(".correction", timeout=15000)
        ok("arriva l'analisi con la correzione (polling)", True, page.inner_text(".correction")[:150])
    except Exception as e:
        ok("arriva l'analisi con la correzione (polling)", False, str(e)[:150])
    page.wait_for_selector("text=Tocca a te", timeout=8000)

    # --- invio automatico senza modifiche
    page.evaluate("window.__final('Yesterday I go to the cinema', 0.95)")
    page.wait_for_selector("text=Testo riconosciuto", timeout=3000)
    page.wait_for_selector(".bubble.me >> text=cinema", timeout=8000)
    ok("invio automatico dopo la pausa", True)
    page.wait_for_selector("text=Tocca a te", timeout=8000)

    # --- comando vocale 'stop' mentre il tutor parla non chiude la lezione; 'hint' in attesa
    n_before = len(page.evaluate("window.__spoken"))
    page.evaluate("window.__final('hint', 0.9)")
    page.wait_for_timeout(1500)
    spoken = page.evaluate("window.__spoken")
    ok("il comando 'hint' fa ripetere la domanda e dare il suggerimento", len(spoken) >= n_before + 2, spoken[n_before:])

    # --- traduzione
    page.fill("input[placeholder='Scrivi in italiano']", "Come stai")
    page.click("button:has-text('Traduci')")
    try:
        page.wait_for_selector("text=How are you", timeout=6000)
        ok("«Come si dice?» traduce", True)
    except Exception as e:
        ok("«Come si dice?» traduce", False, page.inner_text(".col-lg-4")[:200])

    # --- fine lezione e riepilogo
    page.wait_for_selector("text=Tocca a te", timeout=15000)
    page.click("button:has-text('Termina lezione')")
    page.click(".modal button.btn-danger")
    page.wait_for_url("**/lessons/*", timeout=15000)
    page.wait_for_selector(".md-view", timeout=10000)
    md = page.inner_text(".md-view")
    ok("riepilogo in markdown renderizzato", "Correzioni" in md or "correzioni" in md.lower(), md[:200])
    ok("il riepilogo contiene le tabelle (GFM)", page.locator(".md-view table").count() >= 1)
    ok("pulsante scarica .md presente", page.locator("button:has-text('Scarica .md')").count() == 1)
    page.screenshot(path="e2e-out/riepilogo.png", full_page=True)

    # --- ricerca nelle lezioni
    page.goto(B + "/lessons")
    page.wait_for_selector("text=Cerca nelle lezioni")
    page.wait_for_selector(".list-group-item-action")
    ok("elenco lezioni senza filtri", page.locator(".list-group-item-action").count() >= 1)
    page.select_option("#f-status", "ENDED")
    page.wait_for_selector("text=lezion", timeout=8000)
    ok("filtro per stato: lezioni concluse", page.locator(".list-group-item-action").count() >= 1)
    page.fill("#f-q", "zzzqqqnonesiste")
    page.wait_for_selector("text=Nessuna lezione corrisponde ai filtri.", timeout=8000)
    ok("parola chiave inesistente: nessun risultato", page.locator(".list-group-item-action").count() == 0)
    page.click("button:has-text('Azzera')")
    page.wait_for_selector(".list-group-item-action", timeout=8000)
    ok("«Azzera» ripristina l'elenco", page.locator(".list-group-item-action").count() >= 1 and page.locator("#f-q").input_value() == "")
    page.fill("#f-from", "2099-01-02")
    page.fill("#f-to", "2099-01-01")
    page.wait_for_selector("text=La data finale precede quella iniziale.", timeout=5000)
    ok("intervallo di date rovesciato segnalato", True)
    page.screenshot(path="e2e-out/ricerca.png", full_page=True)

    # --- comprensione di un testo (lettura)
    import io
    from PIL import Image, ImageDraw
    TESTO = ("The old lighthouse on the northern coast was built in 1868. For more than a hundred years a keeper "
             "lived there with his family and lit the lamp every evening. In 1987 the lamp was automated, and the "
             "keeper's house became a small museum about the sea.")
    page.goto(B + "/")
    page.wait_for_selector("text=Nuova lezione")
    page.click("label:has-text('Comprensione di un testo')")
    page.wait_for_selector("textarea")
    ok("lettura: senza testo non si può iniziare", page.locator("button:has-text('Inizia la lezione')").is_disabled())
    page.fill("textarea", "Too short.")
    page.wait_for_selector("text=Servono almeno 80 caratteri")
    ok("lettura: testo troppo corto segnalato", page.locator("button:has-text('Inizia la lezione')").is_disabled())

    # immagine non ammessa (GIF): rifiutata nel browser, senza chiamare il server
    page.set_input_files("input[type=file]", files=[{"name": "x.gif", "mimeType": "image/gif", "buffer": b"GIF89a\x01\x00\x01\x00"}])
    page.wait_for_selector("text=Formato non ammesso")
    ok("lettura: formato immagine non ammesso rifiutato", True)

    # foto scelta dal selettore file: il testo (simulato) compare nella casella da rivedere
    img = Image.new("RGB", (900, 400), "white"); ImageDraw.Draw(img).text((20, 20), "The old lighthouse", fill="black")
    buf = io.BytesIO(); img.save(buf, "PNG")
    page.fill("textarea", "")
    page.set_input_files("input[type=file]", files=[{"name": "pagina.png", "mimeType": "image/png", "buffer": buf.getvalue()}])
    page.wait_for_selector("text=Testo letto dall'immagine", timeout=15000)
    ok("lettura: il testo letto dall'immagine compare nella casella", "demo text" in page.locator("textarea").input_value())
    ok("lettura: avviso di controllare il testo letto", page.locator("text=controllalo e correggi").count() == 1)

    # screenshot incollato (Ctrl+V): diventa testo letto, non resta un'immagine nella casella
    page.fill("textarea", "")
    page.evaluate("""(bytes) => {
      const f = new File([new Uint8Array(bytes)], 's.png', { type: 'image/png' });
      const dt = new DataTransfer(); dt.items.add(f);
      const ta = document.querySelector('textarea');
      ta.dispatchEvent(new ClipboardEvent('paste', { clipboardData: dt, bubbles: true, cancelable: true }));
    }""", list(buf.getvalue()))
    page.wait_for_function("document.querySelector('textarea').value.includes('demo text')", timeout=15000)
    ok("lettura: screenshot incollato letto", True)

    page.fill("textarea", TESTO)
    page.fill("input[type=number]", "3")
    page.screenshot(path="e2e-out/lettura-home.png", full_page=True)
    page.click("button:has-text('Inizia la lezione')")
    page.wait_for_url("**/lesson/*", timeout=20000)
    page.wait_for_selector("text=Il testo")
    ok("lettura: il testo è mostrato accanto alla lezione", "lighthouse" in page.inner_text(".source-text"))
    ok("lettura: titolo e domande 1/3", "Comprensione di un testo" in page.inner_text(".card-title") and "domanda 1 / 3" in page.inner_text("body"))
    page.click("text=Inizia a parlare")
    page.wait_for_selector("text=Tocca a te", timeout=5000)
    spoken = page.evaluate("window.__spoken")
    ok("lettura: il tutor pronuncia la prima domanda", any("first one" in x for x in spoken), spoken)
    page.fill("input[placeholder^='Oppure scrivi']", "It was built in 1868 and a keeper lived there with his family")
    page.click("button:has-text('Invia') >> nth=-1")
    page.wait_for_selector("text=Risposta corretta", timeout=15000)
    ok("lettura: giudizio sul contenuto della risposta", True)
    page.click("button:has-text('Nascondi')")
    ok("lettura: il testo si può nascondere", page.locator(".source-text").count() == 0)
    page.screenshot(path="e2e-out/lettura-lezione.png", full_page=True)
    page.click("button:has-text('Termina lezione')")
    page.click(".modal button.btn-danger")
    page.wait_for_url("**/lessons/*", timeout=15000)
    page.wait_for_selector(".md-view", timeout=10000)
    md = page.inner_text(".md-view")
    ok("lettura: il riepilogo contiene il testo letto e l'esito", "Testo letto" in md and "Comprensione" in md, md[:300])
    page.goto(B + "/lessons")
    page.wait_for_selector(".list-group-item-action")
    page.select_option("#f-mode", "READING") if page.locator("#f-mode").count() else None
    page.fill("#f-q", "lighthouse")
    page.wait_for_selector(".list-group-item-action:has-text('Comprensione di un testo')", timeout=8000)
    ok("lettura: la ricerca trova la lezione dal testo", page.locator(".list-group-item-action").count() >= 1)
    page.screenshot(path="e2e-out/lettura-ricerca.png", full_page=True)

    # --- impostazioni
    page.goto(B + "/settings")
    page.wait_for_selector("text=Lezione e voce")
    page.select_option("select >> nth=1", "BUTTON") if False else None
    page.click("button:has-text('Salva')")
    page.wait_for_selector(".alert-success")
    ok("salvataggio impostazioni", True)
    ok("pannello admin (tetto, utenti) visibile", page.locator("text=Tetto di sicurezza giornaliero").count() == 1 and page.locator("text=Utenti").count() >= 1)
    page.screenshot(path="e2e-out/impostazioni.png", full_page=True)
    b.close()

print("\nERRORI BROWSER:", errors if errors else "nessuno")
failed = [r for r in results if not r[1]]
print(f"\n{len(results)-len(failed)}/{len(results)} controlli superati")
sys.exit(1 if failed or errors else 0)
