import { useCallback, useEffect, useState } from 'react';
import { useAuth } from '../AuthContext.jsx';
import { api } from '../api.js';

const KINDS = ['QUESTION', 'SENTENCE', 'VERB', 'VOCAB'];
const KIND_LABEL = { QUESTION: 'Domande', SENTENCE: 'Frasi', VERB: 'Verbi', VOCAB: 'Vocaboli' };

export default function Content() {
  const { user } = useAuth();
  const admin = user.role === 'ADMIN';
  const [f, setF] = useState({ kind: 'QUESTION', status: 'DRAFT', confidence: '', q: '', page: 0 });
  const [data, setData] = useState({ items: [], total: 0, size: 50 });
  const [stats, setStats] = useState([]);
  const [report, setReport] = useState(null);
  const [edit, setEdit] = useState(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const load = useCallback(() => {
    api.content({ ...f, size: 50 }).then(setData).catch((e) => setError(e.message));
    api.contentStats().then(setStats).catch(() => {});
  }, [f]);

  useEffect(() => { load(); }, [load]);
  useEffect(() => {
    if (admin) api.lastImport().then(setReport).catch(() => {});
  }, [admin]);

  async function setStatus(item, status) {
    try {
      await api.patchContent(item.id, { status });
      load();
    } catch (e) { setError(e.message); }
  }
  async function saveEdit() {
    try {
      await api.patchContent(edit.id, { term: edit.term, translation: edit.translation || '', example: edit.example || '' });
      setEdit(null);
      load();
    } catch (e) { setError(e.message); }
  }
  async function runImport(replace = false) {
    setBusy(true);
    setError('');
    try { setReport(await api.runImport(replace)); load(); } catch (e) { setError(e.message); } finally { setBusy(false); }
  }
  async function approveHigh() {
    setBusy(true);
    try { await api.approveHigh(f.kind); load(); } catch (e) { setError(e.message); } finally { setBusy(false); }
  }

  const pages = Math.max(1, Math.ceil(data.total / data.size));
  const count = (kind, status) => stats.filter((s) => s.kind === kind && s.status === status).reduce((n, s) => n + Number(s.n), 0);

  return (
    <div>
      {error && <div className="alert alert-danger" onClick={() => setError('')}>{error}</div>}
      <div className="row row-cards mb-3">
        {KINDS.map((k) => (
          <div className="col-6 col-md-3" key={k}>
            <div className="card card-sm"><div className="card-body">
              <div className="subheader">{KIND_LABEL[k]}</div>
              <div className="h2 mb-0">{count(k, 'APPROVED')} <span className="text-secondary fs-5">approvati</span></div>
              <div className="text-secondary small">{count(k, 'DRAFT')} da rivedere · {count(k, 'REJECTED')} scartati</div>
            </div></div>
          </div>
        ))}
      </div>

      {admin && (
        <div className="card mb-3">
          <div className="card-body d-flex flex-wrap gap-2 align-items-center">
            <button className="btn btn-primary" disabled={busy} onClick={() => runImport(false)}>{busy ? 'Importazione…' : 'Importa il materiale del corso'}</button>
            <button className="btn btn-outline-secondary ms-2" disabled={busy}
              title="Aggiorna anche gli elementi già importati con il testo corretto; sovrascrive le modifiche manuali a quegli elementi"
              onClick={() => { if (window.confirm('Reimportare sostituendo gli elementi del corso? Le modifiche manuali a quegli elementi verranno sovrascritte; quelli che hai rifiutato restano rifiutati.')) runImport(true); }}>
              Reimporta e sostituisci
            </button>
            <button className="btn" disabled={busy} onClick={approveHigh}>Approva tutti gli HIGH ({KIND_LABEL[f.kind].toLowerCase()})</button>
            <span className="text-secondary small">L'importazione è ripetibile: i duplicati non vengono reinseriti (usa «Reimporta e sostituisci» se avevi già importato una versione precedente). Le risposte personali del corso non vengono importate.</span>
          </div>
          {report && (
            <div className="card-body border-top small">
              <strong>Ultima importazione:</strong> {report.filesRead} file letti, {report.found} elementi trovati, {report.inserted} nuovi, {report.duplicates} già presenti.
              {report.filesSkipped?.length > 0 && <div className="text-secondary mt-1">File saltati ({report.filesSkipped.length}): {report.filesSkipped.slice(0, 8).join(', ')}{report.filesSkipped.length > 8 ? '…' : ''}</div>}
              {report.discarded && <div className="text-secondary">Scartati: {Object.entries(report.discarded).map(([k, v]) => `${k} ${v}`).join(' · ')}</div>}
            </div>
          )}
        </div>
      )}

      <div className="card">
        <div className="card-header">
          <div className="d-flex flex-wrap gap-2 w-100">
            <select className="form-select w-auto" value={f.kind} onChange={(e) => setF({ ...f, kind: e.target.value, page: 0 })}>
              {KINDS.map((k) => <option key={k} value={k}>{KIND_LABEL[k]}</option>)}
            </select>
            <select className="form-select w-auto" value={f.status} onChange={(e) => setF({ ...f, status: e.target.value, page: 0 })}>
              <option value="">Tutti gli stati</option><option value="DRAFT">Da rivedere</option><option value="APPROVED">Approvati</option><option value="REJECTED">Scartati</option>
            </select>
            <select className="form-select w-auto" value={f.confidence} onChange={(e) => setF({ ...f, confidence: e.target.value, page: 0 })}>
              <option value="">Ogni affidabilità</option><option value="HIGH">HIGH</option><option value="LOW">LOW</option>
            </select>
            <input className="form-control w-auto" placeholder="Cerca…" value={f.q} onChange={(e) => setF({ ...f, q: e.target.value, page: 0 })} />
            <span className="ms-auto align-self-center text-secondary">{data.total} elementi</span>
          </div>
        </div>
        <div className="table-responsive">
          <table className="table table-vcenter card-table">
            <thead><tr><th>Testo</th><th>Traduzione / esempio</th><th>Origine</th><th></th></tr></thead>
            <tbody>
              {data.items.map((it) => (
                <tr key={it.id}>
                  <td style={{ maxWidth: '26rem' }}>{it.term}{it.target && <div className="small text-secondary">{it.target}</div>}</td>
                  <td className="text-secondary" style={{ maxWidth: '22rem' }}>{it.translation}{it.example && <div className="small">{it.example}</div>}</td>
                  <td className="small text-secondary">{it.confidence && <span className={'badge me-1 ' + (it.confidence === 'HIGH' ? 'bg-green-lt' : 'bg-yellow-lt')}>{it.confidence}</span>}{it.sourceRef}</td>
                  <td className="text-end text-nowrap">
                    {it.status !== 'APPROVED' && <button className="btn btn-sm btn-success me-1" onClick={() => setStatus(it, 'APPROVED')}>Approva</button>}
                    {it.status !== 'REJECTED' && <button className="btn btn-sm btn-outline-danger me-1" onClick={() => setStatus(it, 'REJECTED')}>Scarta</button>}
                    <button className="btn btn-sm" onClick={() => setEdit({ ...it })}>Modifica</button>
                  </td>
                </tr>
              ))}
              {data.items.length === 0 && <tr><td colSpan="4" className="text-secondary text-center py-4">Nessun elemento con questi filtri.</td></tr>}
            </tbody>
          </table>
        </div>
        <div className="card-footer d-flex align-items-center">
          <button className="btn btn-sm" disabled={f.page === 0} onClick={() => setF({ ...f, page: f.page - 1 })}>Precedente</button>
          <span className="mx-3 text-secondary">Pagina {f.page + 1} di {pages}</span>
          <button className="btn btn-sm" disabled={f.page + 1 >= pages} onClick={() => setF({ ...f, page: f.page + 1 })}>Successiva</button>
        </div>
      </div>

      {edit && (
        <div className="modal modal-blur show d-block" role="dialog" aria-modal="true">
          <div className="modal-dialog modal-dialog-centered"><div className="modal-content">
            <div className="modal-header"><h5 className="modal-title">Modifica elemento</h5></div>
            <div className="modal-body">
              <label className="form-label">Testo</label>
              <textarea className="form-control mb-2" rows={2} value={edit.term} onChange={(e) => setEdit({ ...edit, term: e.target.value })} />
              <label className="form-label">Traduzione</label>
              <input className="form-control mb-2" value={edit.translation || ''} onChange={(e) => setEdit({ ...edit, translation: e.target.value })} />
              <label className="form-label">Esempio</label>
              <input className="form-control" value={edit.example || ''} onChange={(e) => setEdit({ ...edit, example: e.target.value })} />
            </div>
            <div className="modal-footer">
              <button className="btn me-auto" onClick={() => setEdit(null)}>Annulla</button>
              <button className="btn btn-primary" onClick={saveEdit} disabled={!edit.term.trim()}>Salva</button>
            </div>
          </div></div>
        </div>
      )}
    </div>
  );
}
