# teach-english

Tutor di inglese a due vie: l'app pone le domande a voce, ascolta la risposta, la corregge (spiegazioni in italiano sul testo inglese), offre suggerimenti se ci si blocca e a fine lezione produce un riepilogo in markdown.

Uso previsto: un solo utente sul PC (Chrome o Edge, con le cuffie), con la possibilità di aggiungere altri utenti.

**Diritti riservati.** Nessuna licenza è concessa: il codice è visibile ma non è consentito riusarlo o ridistribuirlo senza permesso dell'autore.

## Stato

| Fase | Contenuto | Stato |
|---|---|---|
| F0 | Infrastruttura: Docker Compose, PostgreSQL, nginx, variabili d'ambiente | scritta, **non provata** (nel luogo di sviluppo non c'era un demone Docker) |
| F1 | Accesso: sessione, CSRF, ruoli, utenti creati dall'amministratore | completa, testata |
| F2 | Importazione del materiale del corso e revisione dei contenuti | completa, testata su dati reali |
| F3 | Tutor: domande, correzioni, suggerimenti, traduzione, riepilogo | completa, testata con modello simulato |
| F4 | Voce: riconoscimento e sintesi del browser, comandi vocali, stop voce | completa, testata con voce simulata |
| F5 | Lezioni passate, riepilogo e download markdown | completa, testata |
| F6 | Ricerca nelle lezioni (data, contesto, parola chiave) e fornitore Anthropic | completa, testata |
| F7 | Comprensione di un testo incollato: domande sul brano, giudizio sul contenuto | completa, testata con modello simulato |
| F8 | Testo da foto o screenshot (anche incollato con Ctrl+V) | completa; lettura reale **non provata** (serve un modello con visione e una chiave) |
| F9 | Demo statica su GitHub Pages (API simulata nel browser) | completa, provata in locale; la pubblicazione su GitHub non è stata provata |

## Avvio con Docker

Richiede Docker Desktop.

```bash
cp .env.example .env        # su Windows: copy .env.example .env
# modifica .env: almeno DB_PASSWORD; la chiave del fornitore scelto (AI_PROVIDER) se vuoi il tutor reale
docker compose up -d --build
```

Poi apri <http://localhost:8088>.

- Se `ADMIN_PASSWORD` è vuota, la password dell'amministratore viene generata e scritta nel log del backend al primo avvio:
  `docker compose logs backend | findstr /i password` (Windows) oppure `grep -i password` (Linux/macOS). Cambiala subito da Impostazioni.
- Senza la chiave del fornitore scelto (`OPENAI_API_KEY`, oppure `ANTHROPIC_API_KEY` con `AI_PROVIDER=anthropic`) l'app funziona in **modalità dimostrativa**: il tutor risponde con regole fisse e riconosce solo alcuni errori tipici. Serve a provare l'interfaccia, non a studiare.
- Le porte sono legate a `127.0.0.1`: l'app non è raggiungibile da altre macchine.

### Primo utilizzo

1. Accedi come amministratore.
2. **Contenuti → Importa il materiale del corso.** Tutto il materiale incorporato è stato riletto e corretto (vedi `backend/src/main/resources/importer/revisione.tsv`) e viene approvato in automatico. Se avevi già importato una versione precedente, usa "Reimporta e sostituisci".
3. Se vuoi, modifica o scarta singoli elementi dalla stessa pagina.
4. **Home → Inizia la lezione**, poi "Inizia a parlare". Il browser chiede il permesso per il microfono.

## Sviluppo senza Docker

Backend (Java 21, Maven) con un PostgreSQL locale:

```bash
cd backend
export DB_PASSWORD=...        # oppure un file .env in backend/
mvn spring-boot:run
mvn test                      # usa H2 in memoria, non serve PostgreSQL
```

Frontend (Node 22):

```bash
cd frontend
npm install
npm run dev                   # http://localhost:5173, inoltra /api al backend su :8080
npm test
npm run build
```

## Come funziona la voce

- Riconoscimento e sintesi sono quelli del browser (Web Speech API, inglese britannico). Solo PC, Chrome o Edge.
- **Privacy:** in Chrome l'audio viene inviato al servizio di riconoscimento di Google; il server dell'app riceve soltanto il testo.
- **Pronuncia:** il riconoscimento restituisce testo, non una valutazione. L'app lo dice in chiaro: se la frase viene capita è un segnale di intelligibilità, niente di più.
- Comandi vocali, validi solo se sono l'intera frase pronunciata: `stop` (ferma solo la voce del tutor), `repeat`, `slower`, `hint`, `pause`, `resume`, `send`, `cancel`, `end lesson`. Per tradurre dall'italiano c'è il campo "Come si dice?".
- Se non rispondi entro il tempo impostato (10 s di base) partono i suggerimenti: prima la domanda ripetuta piano, poi lo schema di frase, poi una risposta modello. In alternativa il solo tasto "Ripeti + suggerimento".
- Con le cuffie il microfono resta attivo anche mentre parla il tutor, così si può dire "stop". Senza cuffie conviene disattivare l'opzione nelle Impostazioni.

## Lezioni passate e ricerca

I riepiloghi delle lezioni concluse sono salvati nel database (volume Docker `teach_db`) e restano dopo la chiusura dell'app e dopo un riavvio. Dalla pagina Lezioni si cercano per intervallo di date, contesto (struttura grammaticale o argomento), parola chiave (dialogo, correzioni, riepilogo), tipo e stato. Una lezione non terminata non ha ancora il riepilogo: comparirà come «aperta» e si può riprendere. `docker compose down -v` cancella il volume e quindi anche le lezioni.

## Comprensione di un testo

Nella home si sceglie «Comprensione di un testo» e si incolla un brano in inglese (da 80 a 8000 caratteri). Il modello prepara da 1 a 10 domande sul testo; il tutor le pone una alla volta, a voce o per iscritto. Ogni risposta riceve, oltre alle solite correzioni, un giudizio sul contenuto rispetto al **solo** testo (corretta, parziale, da rivedere) con una frase in italiano. Il testo resta visibile accanto alla lezione e si può nascondere. Il riepilogo salva il testo letto e il conteggio delle risposte; la ricerca nelle lezioni cerca anche nel testo. I suggerimenti di livello 2 e 3 si basano sul testo.

Il testo incollato è trattato come dato, mai come istruzioni: le virgolette triple vengono neutralizzate e i prompt dicono al modello di ignorare richieste scritte dentro il testo. Non è una garanzia assoluta contro un testo costruito ad arte, ma qui l'unico effetto possibile sarebbe una risposta sbagliata del tutor.

## Foto e screenshot

Nella stessa schermata si può scegliere una foto di una pagina di libro o giornale, o uno screenshot (file JPEG, PNG o WEBP), trascinarla nella casella o incollare uno screenshot con Ctrl+V. Il browser riduce l'immagine (lato maggiore 2000 px, JPEG) e la invia al server, che controlla formato (niente SVG o PDF), firma del file e dimensione (massimo 6 MB) e la passa al modello per leggerne il testo. Il testo letto compare nella casella: va **riletto e corretto** prima di iniziare, perché la lettura di una pagina fotografata può sbagliare.

- L'immagine viene inviata al fornitore scelto (OpenAI o Anthropic) solo per questa lettura; l'app non la salva, conserva soltanto il testo della lezione.
- La riduzione nel browser elimina anche i metadati della fotocamera (posizione, data).
- Serve un modello che accetti immagini. `gpt-6-luna` le accetta secondo la scheda del modello di OpenAI; per Claude Haiku 5.5 non l'ho verificato. Se il modello non le legge, compare un errore chiaro e si può incollare il testo a mano.
- Conta come una chiamata del tetto giornaliero; il costo reale dipende dai token dell'immagine.

## Demo su GitHub Pages

`npm run build:demo` (in `frontend/`) produce una versione statica in `dist-demo/` in cui l'API è sostituita da una simulazione che gira nel browser: nessun server, nessun database, nessun modello. Tutor e correzioni usano le stesse poche regole fisse della modalità dimostrativa del backend; le immagini restituiscono un testo di esempio; le lezioni restano nel `localStorage` del browser. Gli indirizzi usano `#` perché il sito è statico. Il workflow `.github/workflows/pages.yml` la pubblica a ogni push su `main` che tocca `frontend/`: la prima volta va attivato in Settings › Pages › Source: «GitHub Actions». La demo mostra come funziona l'interfaccia, non la qualità delle correzioni di un modello vero.

## Fornitore del modello

`AI_PROVIDER=openai` (predefinito) oppure `AI_PROVIDER=anthropic` nel file `.env`. Serve solo la chiave del fornitore scelto (`OPENAI_API_KEY` o `ANTHROPIC_API_KEY`) e il modello relativo (`AI_OPENAI_MODEL`, `AI_ANTHROPIC_MODEL`). Cambiando modello aggiorna anche i prezzi `AI_PRICE_*`, usati per la stima del costo. Dopo ogni modifica del `.env`: `docker compose up -d --force-recreate`.

## Tetto di consumo

Non è un limite di studio: è una sola protezione contro consumi anomali (predefinita 200 chiamate e 2 USD al giorno, entrambe modificabili dalle Impostazioni; 0 = nessun tetto). Il costo mostrato è una stima con prezzi indicativi configurabili in `.env`: controlla il listino del provider.

## Segreti

La chiave del modello vive solo nel backend (`.env`), mai nel browser e mai nel repository. `.env` è in `.gitignore`; nel repository c'è solo `.env.example`.

## Materiale del corso incluso

La cartella `backend/src/main/resources/corso-gol/` contiene i testi del corso GOL usati per l'importazione. Non sono inclusi: il file con il collegamento di accesso a Zoom, il test finale con il nome dell'utente, la scheda di valutazione, screenshot, video e i file di prompt, a eccezione di `prompt-condizionale-domande.txt`, che contiene l'elenco delle domande sui condizionali ed è una fonte di importazione. Le risposte personali scritte durante il corso non vengono mai importate.

## Struttura

```
backend/    Spring Boot 4, Spring AI, Spring Security, Flyway, PostgreSQL
frontend/   React 19, Vite, Tabler, voce con macchina a stati testabile; src/demo = API simulata
e2e/        prove nel browser (Playwright): smoke.py e demo-smoke.py
guide/      una guida HTML per ogni fase (F0-F9)
.github/    workflow per la demo su GitHub Pages
docker-compose.yml, .env.example
```
