import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import {
  IconPlayerPause, IconPlayerPlay, IconRepeat, IconBulb, IconVolumeOff, IconMicrophone, IconMicrophoneOff, IconSnail, IconFlag,
} from '@tabler/icons-react';
import { api } from '../api.js';
import { createLessonController } from '../voice/controller.js';
import { createSpeechIn } from '../voice/speechIn.js';
import { createSpeechOut } from '../voice/speechOut.js';
import Corrections from '../components/Corrections.jsx';
import { modeLabel } from '../reading.js';

const PHASE_LABEL = {
  IDLE: 'Pronto',
  TUTOR_SPEAKING: 'Il tutor parla',
  WAITING: 'Tocca a te',
  LISTENING: 'Ti sto ascoltando',
  CONFIRM: 'Controlla il testo',
  PROCESSING: 'Invio in corso',
  PAUSED: 'In pausa',
  ENDED: 'Lezione chiusa',
};

export default function Lesson() {
  const { id } = useParams();
  const nav = useNavigate();
  const [detail, setDetail] = useState(null);
  const [turns, setTurns] = useState([]);
  const [queue, setQueue] = useState({ pos: 0, total: 0 });
  const [profile, setProfile] = useState(null);
  const [error, setError] = useState('');
  const [view, setView] = useState(null);
  const [typed, setTyped] = useState('');
  const [ask, setAsk] = useState('');
  const [translation, setTranslation] = useState(null);
  const [confirmEnd, setConfirmEnd] = useState(false);
  const [ending, setEnding] = useState(false);
  const [showText, setShowText] = useState(true);
  const ctrl = useRef(null);
  const turnsRef = useRef([]);
  turnsRef.current = turns;

  const sid = Number(id);

  useEffect(() => {
    let alive = true;
    Promise.all([api.session(sid), api.profile()])
      .then(([d, p]) => {
        if (!alive) return;
        setDetail(d);
        setTurns(d.turns);
        setQueue({ pos: d.session.queuePos, total: d.session.queueTotal });
        setProfile(p);
      })
      .catch((e) => alive && setError(e.message));
    return () => { alive = false; };
  }, [sid]);

  const lastTutorText = useMemo(() => [...turns].reverse().find((t) => t.role === 'TUTOR')?.text || '', [turns]);

  // il controller si crea una volta che i dati sono pronti e vive finché la pagina è aperta
  useEffect(() => {
    if (!detail || !profile || detail.session.status !== 'ACTIVE' || ctrl.current) return undefined;
    const c = createLessonController({
      speechIn: createSpeechIn(window),
      speechOut: createSpeechOut(window),
      api: {
        answer: (payload) => api.answer(sid, payload),
        hint: (level) => api.hint(sid, level),
        end: () => api.endSession(sid),
      },
      config: {
        hintTimeoutMs: profile.hintTimeoutSec * 1000,
        hintMode: profile.hintMode,
        autoSendMs: profile.autoSendMs,
        ttsRate: profile.ttsRate,
        listenWhileSpeaking: profile.listenWhileSpeaking,
      },
      onAnswered: (res) => {
        setTurns((prev) => [...prev, res.userTurn, res.tutorTurn]);
        setQueue({ pos: res.queuePos, total: res.queueTotal });
      },
      onEnded: (d, err) => {
        if (err) { setError(err.message); setEnding(false); return; }
        nav(`/lessons/${sid}`);
      },
    });
    ctrl.current = c;
    const unsub = c.subscribe(setView);
    return () => { unsub(); c.dispose(); ctrl.current = null; };
  }, [detail, profile, sid, nav]);

  // analisi asincrona delle risposte: si interroga a intervalli finché non è pronta
  useEffect(() => {
    const pending = turns.filter((t) => t.role === 'USER' && t.analysisStatus === 'PENDING');
    if (pending.length === 0) return undefined;
    const timer = setInterval(async () => {
      for (const t of turnsRef.current.filter((x) => x.role === 'USER' && x.analysisStatus === 'PENDING')) {
        try {
          const fresh = await api.turn(sid, t.id);
          if (fresh.analysisStatus !== 'PENDING') setTurns((prev) => prev.map((x) => (x.id === fresh.id ? fresh : x)));
        } catch {
          // un errore di rete passeggero non deve fermare il polling
        }
      }
    }, 1500);
    return () => clearInterval(timer);
  }, [turns, sid]);

  const doTranslate = useCallback(async (e) => {
    e.preventDefault();
    if (!ask.trim()) return;
    try {
      setTranslation(await api.translate(ask.trim()));
    } catch (err) {
      setError(err.message);
    }
  }, [ask]);

  if (error && !detail) return <div className="alert alert-danger">{error}</div>;
  if (!detail || !profile) return <div className="text-secondary">Caricamento…</div>;
  if (detail.session.status !== 'ACTIVE') {
    return <div className="alert alert-info">Questa lezione è chiusa. <Link to={`/lessons/${sid}`}>Apri il riepilogo</Link>.</div>;
  }

  const c = ctrl.current;
  const phase = view?.phase || 'IDLE';
  const nextHintAt = view ? (view.hintLevel + 1) * profile.hintTimeoutSec * 1000 : 1;
  const pct = phase === 'WAITING' && profile.hintMode === 'AUTO' && view.hintLevel < 3 ? Math.min(100, (view.waitMs / nextHintAt) * 100) : 0;
  const canAnswer = ['WAITING', 'LISTENING', 'CONFIRM'].includes(phase);

  function sendTyped(e) {
    e.preventDefault();
    if (!typed.trim() || !canAnswer) return;
    c.typeAnswer(typed.trim());
    setTyped('');
  }

  return (
    <div className="row g-3">
      <div className="col-lg-8">
        {error && <div className="alert alert-danger" onClick={() => setError('')}>{error}</div>}
        <div className="card">
          <div className="card-header">
            <h3 className="card-title">
              {modeLabel(detail.session.mode)}
              {detail.session.mode === 'INTERVIEW' && detail.session.target ? ' · ' + detail.session.target : ''}
              {detail.session.mode !== 'INTERVIEW' && detail.session.topic ? ' · ' + detail.session.topic : ''}
            </h3>
            {queue.total > 0 && <div className="card-options"><span className="badge bg-blue-lt">domanda {Math.min(queue.pos + 1, queue.total)} / {queue.total}</span></div>}
          </div>
          <div className="card-body" style={{ minHeight: '18rem' }}>
            {turns.map((t) => (
              <div key={t.id}>
                <div className={'bubble ' + (t.role === 'TUTOR' ? 'tutor' : 'me')}>
                  <div className="text-secondary small mb-1">{t.role === 'TUTOR' ? 'Tutor' : 'Tu'}{t.hintLevel > 0 ? ` · suggerimento ${t.hintLevel}` : ''}{t.sttConfidence != null ? ` · riconoscimento ${Math.round(t.sttConfidence * 100)}%` : ''}</div>
                  {t.text}
                  {t.role === 'USER' && <Corrections turn={t} />}
                </div>
              </div>
            ))}
            {phase === 'CONFIRM' && (
              <div className="bubble me" style={{ background: '#fff8e1' }}>
                <div className="text-secondary small mb-1">
                  Testo riconosciuto{view.lowConfidence ? ' · bassa affidabilità: controllalo prima di inviare' : ''}
                </div>
                <textarea className="form-control" rows={3} value={view.transcript} onChange={(e) => c.edit(e.target.value)} />
                <div className="mt-2 d-flex gap-2">
                  <button className="btn btn-primary btn-sm" onClick={() => c.send()}>Invia</button>
                  <button className="btn btn-sm" onClick={() => c.discard()}>Scarta</button>
                  {profile.autoSendMs > 0 && !view.lowConfidence && <span className="text-secondary small align-self-center">Invio automatico dopo una breve pausa. Se modifichi il testo si ferma.</span>}
                </div>
              </div>
            )}
            {view?.interim && phase === 'LISTENING' && <div className="bubble me text-secondary">{view.interim}…</div>}
            {view?.error && <div className="alert alert-warning mt-2">{view.error}</div>}
          </div>
          {phase === 'WAITING' && profile.hintMode === 'AUTO' && (
            <div className="px-3 pb-2"><div className="countdown" aria-label="Tempo al prossimo suggerimento"><div style={{ width: pct + '%' }} /></div></div>
          )}
          <div className="card-footer">
            {phase === 'IDLE' ? (
              <button className="btn btn-primary" onClick={() => c.start(lastTutorText)}><IconPlayerPlay size={18} className="me-1" />Inizia a parlare</button>
            ) : (
              <>
                <div className="mb-2">
                  <span className="status-dot" style={{ background: phase === 'LISTENING' ? '#d63939' : phase === 'WAITING' ? '#2fb344' : '#9aa0a6' }} />
                  <strong>{PHASE_LABEL[phase]}</strong>
                  {view.speechSupported && !view.micDenied && ['WAITING', 'LISTENING', 'CONFIRM'].includes(phase) && <IconMicrophone size={16} className="ms-2 text-secondary" />}
                  {(!view.speechSupported || view.micDenied) && <span className="text-warning ms-2"><IconMicrophoneOff size={16} /> {view.micDenied ? 'Microfono non disponibile: scrivi la risposta.' : 'Riconoscimento vocale non supportato: usa Chrome o Edge, oppure scrivi.'}</span>}
                </div>
                <div className="d-flex flex-wrap gap-2 mb-3">
                  <button className="btn btn-danger" disabled={phase !== 'TUTOR_SPEAKING'} onClick={() => c.stopVoice()}><IconVolumeOff size={18} className="me-1" />Stop voce</button>
                  <button className="btn" disabled={!['WAITING', 'LISTENING'].includes(phase)} onClick={() => c.repeat()}><IconRepeat size={18} className="me-1" />Ripeti</button>
                  <button className="btn btn-warning" disabled={!['WAITING', 'LISTENING'].includes(phase)} onClick={() => c.hint()}><IconBulb size={18} className="me-1" />{view.hintLevel === 0 ? 'Ripeti + suggerimento' : 'Altro suggerimento'}</button>
                  <button className="btn" onClick={() => c.slower()}><IconSnail size={18} className="me-1" />Più lento ({view.ttsRate.toFixed(2)})</button>
                  {phase === 'PAUSED'
                    ? <button className="btn" onClick={() => c.resume()}><IconPlayerPlay size={18} className="me-1" />Riprendi</button>
                    : <button className="btn" disabled={phase === 'ENDED'} onClick={() => c.pause()}><IconPlayerPause size={18} className="me-1" />Pausa</button>}
                  <button className="btn btn-outline-danger ms-auto" onClick={() => setConfirmEnd(true)}><IconFlag size={18} className="me-1" />Termina lezione</button>
                </div>
                <form className="d-flex gap-2" onSubmit={sendTyped}>
                  <input className="form-control" value={typed} onChange={(e) => setTyped(e.target.value)} placeholder="Oppure scrivi la risposta in inglese" disabled={!canAnswer} lang="en" />
                  <button className="btn btn-primary" disabled={!canAnswer || !typed.trim()}>Invia</button>
                </form>
              </>
            )}
          </div>
        </div>
      </div>
      <div className="col-lg-4">
        {detail.sourceText && (
          <div className="card mb-3">
            <div className="card-header">
              <h3 className="card-title">Il testo</h3>
              <div className="card-options">
                <button className="btn btn-sm" onClick={() => setShowText((v) => !v)} aria-expanded={showText}>{showText ? 'Nascondi' : 'Mostra'}</button>
              </div>
            </div>
            {showText && (
              <div className="card-body source-text" lang="en">
                {detail.sourceText.split(/\n{2,}/).map((p, i) => <p key={i} className="mb-2">{p}</p>)}
              </div>
            )}
          </div>
        )}
        <div className="card mb-3">
          <div className="card-header"><h3 className="card-title">Come si dice?</h3></div>
          <div className="card-body">
            <form onSubmit={doTranslate} className="d-flex gap-2">
              <input className="form-control" value={ask} onChange={(e) => setAsk(e.target.value)} placeholder="Scrivi in italiano" lang="it" maxLength={300} />
              <button className="btn">Traduci</button>
            </form>
            {translation && (
              <div className="mt-3">
                <div className="fs-3">{translation.english}</div>
                {translation.tipIt && <div className="text-secondary mt-1">{translation.tipIt}</div>}
              </div>
            )}
          </div>
        </div>
        <div className="card">
          <div className="card-header"><h3 className="card-title">Comandi vocali (in inglese)</h3></div>
          <div className="card-body small">
            <ul className="mb-2 ps-3">
              <li><strong>stop</strong>: interrompe solo la voce del tutor</li>
              <li><strong>repeat</strong>, <strong>slower</strong>, <strong>hint</strong>, <strong>pause</strong>, <strong>resume</strong></li>
              <li><strong>send</strong> / <strong>cancel</strong>: conferma o scarta il testo riconosciuto</li>
              <li><strong>end lesson</strong>: chiude la lezione</li>
            </ul>
            Un comando vale solo se è l'intera frase pronunciata.
            <hr />
            <p className="mb-1"><strong>Privacy.</strong> Il riconoscimento vocale è quello del browser: in Chrome l'audio viene inviato al servizio di Google per la trascrizione. Il server dell'app riceve solo il testo.</p>
            <p className="mb-0"><strong>Pronuncia.</strong> L'app non misura la pronuncia: se il riconoscimento capisce la frase, è un segnale di intelligibilità, non una valutazione.</p>
          </div>
        </div>
      </div>

      {confirmEnd && (
        <div className="modal modal-blur show d-block" role="dialog" aria-modal="true">
          <div className="modal-dialog modal-sm modal-dialog-centered">
            <div className="modal-content">
              <div className="modal-body">
                <h3>Terminare la lezione?</h3>
                <div className="text-secondary">Verrà preparato il riepilogo con correzioni, parole nuove e verbi da ripassare.</div>
              </div>
              <div className="modal-footer">
                <button className="btn me-auto" onClick={() => setConfirmEnd(false)}>Continua</button>
                <button className="btn btn-danger" disabled={ending} onClick={() => { setEnding(true); setConfirmEnd(false); c.end(); }}>Termina</button>
              </div>
            </div>
          </div>
        </div>
      )}
      {ending && <div className="text-secondary">Preparo il riepilogo…</div>}
    </div>
  );
}
