import { useEffect, useState } from 'react';
import { useAuth } from '../AuthContext.jsx';
import { api } from '../api.js';

const LEVELS = ['1 · A2', '2 · B1', '3 · B1+', '4 · B2', '5 · B2+'];

function Msg({ ok, text }) {
  if (!text) return null;
  return <div className={'alert mt-2 mb-0 alert-' + (ok ? 'success' : 'danger')}>{text}</div>;
}

function ProfileCard() {
  const [p, setP] = useState(null);
  const [msg, setMsg] = useState(null);
  useEffect(() => { api.profile().then(setP).catch((e) => setMsg({ ok: false, text: e.message })); }, []);
  if (!p) return <div className="card"><div className="card-body text-secondary">Caricamento…</div></div>;
  const set = (k, v) => setP({ ...p, [k]: v });
  async function save(e) {
    e.preventDefault();
    try { setP(await api.saveProfile(p)); setMsg({ ok: true, text: 'Impostazioni salvate. Valgono dalla prossima lezione.' }); } catch (err) { setMsg({ ok: false, text: err.message }); }
  }
  return (
    <form className="card" onSubmit={save}>
      <div className="card-header"><h3 className="card-title">Lezione e voce</h3></div>
      <div className="card-body">
        <div className="row">
          <div className="col-md-6 mb-3"><label className="form-label">Livello</label>
            <select className="form-select" value={p.level} onChange={(e) => set('level', Number(e.target.value))}>{LEVELS.map((l, i) => <option key={l} value={i + 1}>{l}</option>)}</select></div>
          <div className="col-md-6 mb-3"><label className="form-label">Spiegazioni</label>
            <select className="form-select" value={p.feedbackMode} onChange={(e) => set('feedbackMode', e.target.value)}>
              <option value="MIXED">Italiano sul testo inglese (consigliato)</option><option value="ENGLISH">Solo inglese</option><option value="ITALIAN">Solo italiano</option></select></div>
          <div className="col-md-6 mb-3"><label className="form-label">Suggerimenti</label>
            <select className="form-select" value={p.hintMode} onChange={(e) => set('hintMode', e.target.value)}>
              <option value="AUTO">Automatici dopo un'attesa</option><option value="BUTTON">Solo con il tasto</option></select></div>
          <div className="col-md-6 mb-3"><label className="form-label">Attesa prima del suggerimento: {p.hintTimeoutSec} s</label>
            <input type="range" className="form-range" min="5" max="60" step="1" value={p.hintTimeoutSec} onChange={(e) => set('hintTimeoutSec', Number(e.target.value))} disabled={p.hintMode === 'BUTTON'} /></div>
          <div className="col-md-6 mb-3"><label className="form-label">Velocità della voce: {Number(p.ttsRate).toFixed(2)}</label>
            <input type="range" className="form-range" min="0.5" max="1.5" step="0.05" value={p.ttsRate} onChange={(e) => set('ttsRate', Number(e.target.value))} /></div>
          <div className="col-md-6 mb-3"><label className="form-label">Invio automatico dopo la pausa: {p.autoSendMs === 0 ? 'disattivato' : (p.autoSendMs / 1000).toFixed(1) + ' s'}</label>
            <input type="range" className="form-range" min="0" max="10000" step="250" value={p.autoSendMs} onChange={(e) => set('autoSendMs', Number(e.target.value))} /></div>
        </div>
        <label className="form-check"><input type="checkbox" className="form-check-input" checked={p.listenWhileSpeaking} onChange={(e) => set('listenWhileSpeaking', e.target.checked)} />
          <span className="form-check-label">Ascolta anche mentre parla il tutor (serve per dire «stop»; consigliato solo con le cuffie, altrimenti il microfono sente la voce del tutor)</span></label>
        <button className="btn btn-primary mt-3">Salva</button>
        <Msg {...(msg || {})} />
      </div>
    </form>
  );
}

function PasswordCard() {
  const [cur, setCur] = useState('');
  const [nw, setNw] = useState('');
  const [msg, setMsg] = useState(null);
  async function save(e) {
    e.preventDefault();
    try { await api.changePassword(cur, nw); setCur(''); setNw(''); setMsg({ ok: true, text: 'Password cambiata.' }); } catch (err) { setMsg({ ok: false, text: err.message }); }
  }
  return (
    <form className="card" onSubmit={save}>
      <div className="card-header"><h3 className="card-title">Password</h3></div>
      <div className="card-body">
        <input type="password" className="form-control mb-2" placeholder="Password attuale" value={cur} onChange={(e) => setCur(e.target.value)} autoComplete="current-password" required />
        <input type="password" className="form-control mb-2" placeholder="Nuova password (almeno 10 caratteri)" value={nw} onChange={(e) => setNw(e.target.value)} autoComplete="new-password" minLength={10} required />
        <button className="btn btn-primary">Cambia password</button>
        <Msg {...(msg || {})} />
      </div>
    </form>
  );
}

function LimitsCard() {
  const [u, setU] = useState(null);
  const [msg, setMsg] = useState(null);
  useEffect(() => { api.usage().then(setU).catch((e) => setMsg({ ok: false, text: e.message })); }, []);
  if (!u) return null;
  async function save(e) {
    e.preventDefault();
    try { setU(await api.saveLimits(Number(u.maxCalls), Number(u.maxCostUsd))); setMsg({ ok: true, text: 'Tetto aggiornato.' }); } catch (err) { setMsg({ ok: false, text: err.message }); }
  }
  return (
    <form className="card" onSubmit={save}>
      <div className="card-header"><h3 className="card-title">Tetto di sicurezza giornaliero</h3></div>
      <div className="card-body">
        <p className="text-secondary">Serve solo a evitare consumi anomali. 0 significa nessun tetto. Il giorno cambia a mezzanotte, ora di Roma.</p>
        <div className="row">
          <div className="col-6"><label className="form-label">Chiamate al giorno</label><input type="number" min="0" className="form-control" value={u.maxCalls} onChange={(e) => setU({ ...u, maxCalls: e.target.value })} /></div>
          <div className="col-6"><label className="form-label">Costo massimo (USD)</label><input type="number" min="0" step="0.5" className="form-control" value={u.maxCostUsd} onChange={(e) => setU({ ...u, maxCostUsd: e.target.value })} /></div>
        </div>
        <div className="text-secondary small mt-2">Oggi: {u.calls} chiamate, {u.costUsd.toFixed(2)} USD stimati. Il costo usa prezzi indicativi configurati nel backend.</div>
        <button className="btn btn-primary mt-3">Salva tetto</button>
        <Msg {...(msg || {})} />
      </div>
    </form>
  );
}

function UsersCard() {
  const [users, setUsers] = useState([]);
  const [nu, setNu] = useState({ username: '', displayName: '', password: '', role: 'USER' });
  const [msg, setMsg] = useState(null);
  const load = () => api.users().then(setUsers).catch((e) => setMsg({ ok: false, text: e.message }));
  useEffect(() => { load(); }, []);
  async function create(e) {
    e.preventDefault();
    try { await api.createUser(nu); setNu({ username: '', displayName: '', password: '', role: 'USER' }); setMsg({ ok: true, text: 'Utente creato.' }); load(); } catch (err) { setMsg({ ok: false, text: err.message }); }
  }
  async function toggle(u) {
    try { await api.updateUser(u.id, { enabled: !u.enabled }); load(); } catch (err) { setMsg({ ok: false, text: err.message }); }
  }
  return (
    <div className="card">
      <div className="card-header"><h3 className="card-title">Utenti</h3></div>
      <div className="table-responsive">
        <table className="table card-table table-vcenter">
          <tbody>
            {users.map((u) => (
              <tr key={u.id}><td>{u.username}<div className="small text-secondary">{u.displayName}</div></td><td>{u.role}</td>
                <td className="text-end"><button className="btn btn-sm" onClick={() => toggle(u)}>{u.enabled ? 'Disattiva' : 'Riattiva'}</button></td></tr>
            ))}
          </tbody>
        </table>
      </div>
      <form className="card-body border-top" onSubmit={create}>
        <div className="row g-2">
          <div className="col-md-3"><input className="form-control" placeholder="Utente" value={nu.username} onChange={(e) => setNu({ ...nu, username: e.target.value })} required minLength={3} pattern="[A-Za-z0-9._-]+" /></div>
          <div className="col-md-3"><input className="form-control" placeholder="Nome" value={nu.displayName} onChange={(e) => setNu({ ...nu, displayName: e.target.value })} required /></div>
          <div className="col-md-3"><input type="password" className="form-control" placeholder="Password (min 10)" value={nu.password} onChange={(e) => setNu({ ...nu, password: e.target.value })} required minLength={10} autoComplete="new-password" /></div>
          <div className="col-md-2"><select className="form-select" value={nu.role} onChange={(e) => setNu({ ...nu, role: e.target.value })}><option>USER</option><option>ADMIN</option></select></div>
          <div className="col-md-1"><button className="btn btn-primary w-100">Crea</button></div>
        </div>
        <Msg {...(msg || {})} />
      </form>
    </div>
  );
}

export default function Settings() {
  const { user } = useAuth();
  return (
    <div className="row g-3">
      <div className="col-lg-7"><div className="d-grid gap-3"><ProfileCard /><PasswordCard /></div></div>
      <div className="col-lg-5">{user.role === 'ADMIN' && <div className="d-grid gap-3"><LimitsCard /></div>}</div>
      {user.role === 'ADMIN' && <div className="col-12"><UsersCard /></div>}
    </div>
  );
}
