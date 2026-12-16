import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { IconDownload, IconTrash } from '@tabler/icons-react';
import { api } from '../api.js';
import { activeFilters, invertedRange, lessonQuery } from '../lessonQuery.js';
import Markdown from '../components/Markdown.jsx';
import { modeLabel } from '../reading.js';

const fmt = (iso) => (iso ? new Date(iso).toLocaleString('it-IT', { dateStyle: 'medium', timeStyle: 'short' }) : '');

function Detail({ id }) {
  const nav = useNavigate();
  const [md, setMd] = useState(null);
  const [detail, setDetail] = useState(null);
  const [error, setError] = useState('');
  const [confirmDelete, setConfirmDelete] = useState(false);

  useEffect(() => {
    setMd(null);
    setError('');
    api.session(id).then(setDetail).catch((e) => setError(e.message));
    api.markdown(id).then(setMd).catch((e) => {
      if (e.status !== 409) setError(e.message); // 409: lezione ancora aperta, il riepilogo non c'è ancora
    });
  }, [id]);

  function download() {
    const blob = new Blob([md], { type: 'text/markdown;charset=utf-8' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = `teach-english-${(detail?.session.startedAt || '').slice(0, 10)}-${id}.md`;
    a.click();
    URL.revokeObjectURL(a.href);
  }

  async function remove() {
    await api.deleteSession(id);
    nav('/lessons');
  }

  if (error) return <div className="alert alert-danger">{error}</div>;
  if (!detail) return <div className="text-secondary">Caricamento…</div>;
  const active = detail.session.status === 'ACTIVE';
  return (
    <div className="card">
      <div className="card-header">
        <h3 className="card-title">Lezione del {fmt(detail.session.startedAt)}</h3>
        <div className="card-options d-flex gap-2 d-print-none">
          {active && <Link className="btn btn-primary btn-sm" to={`/lesson/${id}`}>Riprendi</Link>}
          {md && <button className="btn btn-sm" onClick={download}><IconDownload size={16} className="me-1" />Scarica .md</button>}
          <button className="btn btn-sm btn-outline-danger" onClick={() => setConfirmDelete(true)}><IconTrash size={16} className="me-1" />Elimina</button>
        </div>
      </div>
      <div className="card-body">
        {md ? <Markdown>{md}</Markdown> : <div className="text-secondary">{active ? 'Lezione ancora aperta: il riepilogo sarà disponibile alla chiusura.' : 'Riepilogo non disponibile.'}</div>}
      </div>
      {confirmDelete && (
        <div className="modal modal-blur show d-block" role="dialog" aria-modal="true">
          <div className="modal-dialog modal-sm modal-dialog-centered">
            <div className="modal-content">
              <div className="modal-body"><h3>Eliminare la lezione?</h3><div className="text-secondary">Dialogo, correzioni e riepilogo vengono cancellati e non si possono recuperare.</div></div>
              <div className="modal-footer">
                <button className="btn me-auto" onClick={() => setConfirmDelete(false)}>Annulla</button>
                <button className="btn btn-danger" onClick={remove}>Elimina</button>
              </div>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

const EMPTY = { q: '', from: '', to: '', context: '', mode: '', status: '' };

function Filters({ filters, setFilters, contexts, count }) {
  const set = (k) => (e) => setFilters({ ...filters, [k]: e.target.value });
  const n = activeFilters(filters);
  return (
    <div className="card mb-3">
      <div className="card-header">
        <h3 className="card-title">Cerca nelle lezioni</h3>
        {n > 0 && (
          <div className="card-options">
            <button type="button" className="btn btn-sm" onClick={() => setFilters(EMPTY)}>Azzera</button>
          </div>
        )}
      </div>
      <div className="card-body">
        <div className="mb-2">
          <label className="form-label" htmlFor="f-q">Parola chiave</label>
          <input id="f-q" type="search" className="form-control" value={filters.q} onChange={set('q')}
            placeholder="es. travel, past simple, «he don't»" autoComplete="off" />
          <div className="form-hint">Cerca nel dialogo, nelle correzioni e nel riepilogo. Più parole: devono esserci tutte.</div>
        </div>
        <div className="row g-2 mb-2">
          <div className="col-6">
            <label className="form-label" htmlFor="f-from">Dal</label>
            <input id="f-from" type="date" className="form-control" value={filters.from} onChange={set('from')} />
          </div>
          <div className="col-6">
            <label className="form-label" htmlFor="f-to">Al</label>
            <input id="f-to" type="date" className="form-control" value={filters.to} onChange={set('to')} />
          </div>
        </div>
        {invertedRange(filters) && <div className="text-danger small mb-2">La data finale precede quella iniziale.</div>}
        <div className="mb-2">
          <label className="form-label" htmlFor="f-ctx">Contesto</label>
          <select id="f-ctx" className="form-select" value={filters.context} onChange={set('context')}>
            <option value="">Tutti</option>
            {contexts.map((c) => <option key={c} value={c}>{c}</option>)}
          </select>
          <div className="form-hint">Struttura grammaticale o argomento scelti all'avvio della lezione.</div>
        </div>
        <div className="row g-2">
          <div className="col-6">
            <label className="form-label" htmlFor="f-mode">Tipo</label>
            <select id="f-mode" className="form-select" value={filters.mode} onChange={set('mode')}>
              <option value="">Tutti</option>
              <option value="INTERVIEW">Interrogazione</option>
              <option value="FREE">Conversazione</option>
              <option value="READING">Comprensione di un testo</option>
            </select>
          </div>
          <div className="col-6">
            <label className="form-label" htmlFor="f-status">Stato</label>
            <select id="f-status" className="form-select" value={filters.status} onChange={set('status')}>
              <option value="">Tutte</option>
              <option value="ENDED">Concluse</option>
              <option value="ACTIVE">Aperte</option>
            </select>
          </div>
        </div>
      </div>
      {n > 0 && count !== null && (
        <div className="card-footer text-secondary small">
          {count === 0 ? 'Nessuna lezione corrisponde ai filtri.' : count === 1 ? '1 lezione trovata.' : `${count} lezioni trovate.`}
        </div>
      )}
    </div>
  );
}

export default function Lessons() {
  const { id } = useParams();
  const [list, setList] = useState(null);
  const [error, setError] = useState('');
  const [filters, setFilters] = useState(EMPTY);
  const [contexts, setContexts] = useState([]);

  useEffect(() => {
    api.sessionContexts().then(setContexts).catch(() => setContexts([]));
  }, [id]);

  useEffect(() => {
    if (invertedRange(filters)) {
      setList(null); // intervallo non valido: niente risultati vecchi e nessun conteggio
      return undefined;
    }
    let cancelled = false;
    // la parola chiave parte dopo una breve pausa di scrittura; gli altri filtri subito
    const t = setTimeout(() => {
      api.sessions(lessonQuery(filters))
        .then((r) => { if (!cancelled) { setList(r); setError(''); } })
        .catch((e) => { if (!cancelled) setError(e.message); });
    }, filters.q ? 300 : 0);
    return () => { cancelled = true; clearTimeout(t); };
  }, [id, filters]);

  const filtered = activeFilters(filters) > 0;

  return (
    <div className="row g-3">
      <div className="col-lg-4 d-print-none">
        <Filters filters={filters} setFilters={setFilters} contexts={contexts} count={list ? list.length : null} />
        <div className="card">
          <div className="card-header"><h3 className="card-title">Le tue lezioni</h3></div>
          <div className="list-group list-group-flush">
            {error && <div className="alert alert-danger m-2">{error}</div>}
            {list && list.length === 0 && !filtered && <div className="list-group-item text-secondary">Nessuna lezione ancora.</div>}
            {(list || []).map((s) => (
              <Link key={s.id} to={`/lessons/${s.id}`} className={'list-group-item list-group-item-action' + (String(s.id) === id ? ' active' : '')}>
                <div>{fmt(s.startedAt)}</div>
                <div className="small opacity-75">
                  {modeLabel(s.mode)}{s.target ? ' · ' + s.target : ''}{s.topic ? ' · ' + s.topic : ''}
                  {s.status === 'ACTIVE' ? ' · aperta' : ''}
                </div>
              </Link>
            ))}
          </div>
        </div>
      </div>
      <div className="col-lg-8">
        {id ? <Detail id={id} /> : <div className="text-secondary">Scegli una lezione per leggere il riepilogo.</div>}
      </div>
    </div>
  );
}
