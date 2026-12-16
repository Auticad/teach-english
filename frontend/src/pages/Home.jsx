import { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { api } from '../api.js';
import { useAuth } from '../AuthContext.jsx';
import { imageToJpegBase64 } from '../imageUtil.js';
import { MAX_CHARS, clampCount, imageProblem, textStatus } from '../reading.js';

export default function Home() {
  const nav = useNavigate();
  const { user } = useAuth();
  const [targets, setTargets] = useState({ targets: [], approvedQuestions: 0 });
  const [usage, setUsage] = useState(null);
  const [mode, setMode] = useState('INTERVIEW');
  const [target, setTarget] = useState('');
  const [count, setCount] = useState(8);
  const [topic, setTopic] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [text, setText] = useState('');
  const [readCount, setReadCount] = useState(5);
  const [reading, setReading] = useState(false);   // lettura di un'immagine in corso
  const [imageNote, setImageNote] = useState(null);
  const fileInput = useRef(null);

  useEffect(() => {
    api.targets().then(setTargets).catch((e) => setError(e.message));
    api.usage().then(setUsage).catch(() => {});
  }, []);

  async function start(e) {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      const body = mode === 'READING'
        ? { mode, topic: topic.trim() || null, text: text.trim(), count: clampCount(readCount) }
        : { mode, topic: topic.trim() || null, target: target || null, count: Number(count) };
      const res = await api.startSession(body);
      nav(`/lesson/${res.session.id}`);
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  const noQuestions = mode === 'INTERVIEW' && targets.approvedQuestions === 0;
  const status = textStatus(text);

  // foto o screenshot: si riduce nel browser, si manda al server per leggerne il testo, poi l'utente lo rivede
  async function readImage(file) {
    const problem = imageProblem(file);
    if (problem) { setError(problem); return; }
    setError('');
    setImageNote(null);
    setReading(true);
    try {
      const img = await imageToJpegBase64(file);
      const res = await api.extractText(img.mime, img.data);
      if (res.text) {
        setText((prev) => (prev.trim() ? prev.trim() + '\n\n' + res.text : res.text).slice(0, MAX_CHARS + 500));
      }
      setImageNote({ text: res.noteIt, simulated: res.simulated, empty: !res.text });
    } catch (err) {
      setError(err.message || 'Non sono riuscito a leggere l\'immagine.');
    } finally {
      setReading(false);
    }
  }

  function onPaste(e) {
    const file = [...(e.clipboardData?.files || [])].find((f) => f.type.startsWith('image/'));
    if (file) {
      e.preventDefault();      // uno screenshot incollato diventa testo letto, non un'immagine nella casella
      readImage(file);
    }
  }

  function onDrop(e) {
    const file = e.dataTransfer?.files?.[0];
    if (file) {
      e.preventDefault();
      readImage(file);
    }
  }

  return (
    <div className="row g-3">
      <div className="col-lg-8">
        <form className="card" onSubmit={start}>
          <div className="card-header"><h3 className="card-title">Nuova lezione</h3></div>
          <div className="card-body">
            {error && <div className="alert alert-danger">{error}</div>}
            <div className="mb-3">
              <label className="form-label">Modalità</label>
              <div className="form-selectgroup">
                <label className="form-selectgroup-item">
                  <input type="radio" className="form-selectgroup-input" checked={mode === 'INTERVIEW'} onChange={() => setMode('INTERVIEW')} />
                  <span className="form-selectgroup-label">Interrogazione (domande del corso)</span>
                </label>
                <label className="form-selectgroup-item">
                  <input type="radio" className="form-selectgroup-input" checked={mode === 'FREE'} onChange={() => setMode('FREE')} />
                  <span className="form-selectgroup-label">Conversazione libera</span>
                </label>
                <label className="form-selectgroup-item">
                  <input type="radio" className="form-selectgroup-input" checked={mode === 'READING'} onChange={() => setMode('READING')} />
                  <span className="form-selectgroup-label">Comprensione di un testo</span>
                </label>
              </div>
            </div>
            {mode === 'INTERVIEW' ? (
              <div className="row">
                <div className="col-md-8 mb-3">
                  <label className="form-label">Struttura da ripassare</label>
                  <select className="form-select" value={target} onChange={(e) => setTarget(e.target.value)}>
                    <option value="">Tutte le domande approvate ({targets.approvedQuestions})</option>
                    {targets.targets.map((t) => <option key={t.target} value={t.target}>{t.target} ({t.n})</option>)}
                  </select>
                </div>
                <div className="col-md-4 mb-3">
                  <label className="form-label">Numero di domande</label>
                  <input type="number" min="1" max="30" className="form-control" value={count} onChange={(e) => setCount(e.target.value)} />
                </div>
              </div>
            ) : mode === 'READING' ? (
              <>
                <div className="mb-3">
                  <label className="form-label">Testo in inglese</label>
                  <textarea
                    className={'form-control' + (text && !status.ok ? ' is-invalid' : '')}
                    rows={9}
                    value={text}
                    lang="en"
                    onChange={(e) => setText(e.target.value)}
                    onPaste={onPaste}
                    onDragOver={(e) => e.preventDefault()}
                    onDrop={onDrop}
                    placeholder="Incolla qui un brano, un articolo o un paragrafo. Puoi anche incollare uno screenshot (Ctrl+V) o trascinarci una foto."
                    aria-describedby="reading-help"
                  />
                  <div id="reading-help" className="d-flex flex-wrap gap-2 align-items-center mt-2">
                    <button type="button" className="btn btn-sm" disabled={reading} onClick={() => fileInput.current?.click()}>
                      {reading ? 'Leggo l\'immagine…' : 'Scegli una foto o uno screenshot'}
                    </button>
                    <input ref={fileInput} type="file" accept="image/jpeg,image/png,image/webp" hidden
                      onChange={(e) => { const f = e.target.files?.[0]; e.target.value = ''; if (f) readImage(f); }} />
                    <span className={'small ms-auto ' + (text && !status.ok ? 'text-danger' : 'text-secondary')}>
                      {status.len} / {MAX_CHARS} caratteri
                    </span>
                  </div>
                  {status.message && <div className="text-danger small mt-1">{status.message}</div>}
                  {imageNote && (
                    <div className={'alert mt-2 mb-0 ' + (imageNote.empty ? 'alert-warning' : 'alert-info')}>
                      {imageNote.empty ? 'Non ho trovato testo nell\'immagine. ' : 'Testo letto dall\'immagine: controllalo e correggi gli errori prima di iniziare. '}
                      {imageNote.text}
                    </div>
                  )}
                  <div className="text-secondary small mt-2">
                    Il testo (e l'eventuale immagine, ridotta) vengono inviati al fornitore del modello scelto solo per preparare le domande o leggere la pagina.
                    L'app non conserva le immagini: salva soltanto il testo della lezione.
                  </div>
                </div>
                <div className="row">
                  <div className="col-md-8 mb-3">
                    <label className="form-label">Titolo (facoltativo)</label>
                    <input className="form-control" value={topic} maxLength={120} onChange={(e) => setTopic(e.target.value)} placeholder="es. articolo sul clima, capitolo 3" />
                  </div>
                  <div className="col-md-4 mb-3">
                    <label className="form-label">Numero di domande</label>
                    <input type="number" min="1" max="10" className="form-control" value={readCount} onChange={(e) => setReadCount(e.target.value)} />
                  </div>
                </div>
              </>
            ) : (
              <div className="mb-3">
                <label className="form-label">Argomento (facoltativo)</label>
                <input className="form-control" value={topic} maxLength={120} onChange={(e) => setTopic(e.target.value)} placeholder="es. la mia giornata, un viaggio, il lavoro" />
              </div>
            )}
            {noQuestions && (
              <div className="alert alert-warning">
                Non ci sono ancora domande approvate.
                {user.role === 'ADMIN' ? ' Importa il materiale del corso e approvalo nella pagina Contenuti.' : ' Chiedi all\'amministratore di importare il materiale.'}
              </div>
            )}
            <button className="btn btn-primary" disabled={busy || noQuestions || reading || (mode === 'READING' && !status.ok)}>
              {busy ? (mode === 'READING' ? 'Preparo le domande…' : 'Avvio…') : 'Inizia la lezione'}
            </button>
          </div>
        </form>
      </div>
      <div className="col-lg-4">
        <div className="card">
          <div className="card-header"><h3 className="card-title">Uso di oggi</h3></div>
          <div className="card-body">
            {usage ? (
              <>
                <div>Chiamate al modello: <strong>{usage.calls}</strong>{usage.maxCalls > 0 ? ` / ${usage.maxCalls}` : ' (nessun tetto)'}</div>
                <div>Costo stimato: <strong>{usage.costUsd.toFixed(2)} USD</strong>{usage.maxCostUsd > 0 ? ` / ${usage.maxCostUsd.toFixed(2)}` : ''}</div>
                {usage.simulatedOnly && <div className="text-warning mt-2">Modalità dimostrativa: nessuna chiave del modello configurata, le risposte sono simulate.</div>}
                <div className="text-secondary small mt-2">Il tetto è solo una protezione contro consumi anomali, non un limite di studio.</div>
              </>
            ) : <span className="text-secondary">…</span>}
          </div>
        </div>
      </div>
    </div>
  );
}
