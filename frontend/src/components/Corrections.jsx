export default function Corrections({ turn }) {
  if (turn.analysisStatus === 'PENDING') return <div className="text-secondary small mt-1">Analisi in corso…</div>;
  if (turn.analysisStatus === 'FAILED') return <div className="text-secondary small mt-1">Analisi non disponibile per questa risposta.</div>;
  const a = turn.analysis;
  if (!a) return null;
  const corr = a.corrections || [];
  const check = { CORRECT: ['bg-green-lt', 'Risposta corretta'], PARTLY: ['bg-yellow-lt', 'Risposta parziale'], WRONG: ['bg-red-lt', 'Da rivedere nel testo'] }[a.contentCheck];
  return (
    <div className="mt-2 small">
      {check && (
        <div className="mb-1">
          <span className={'badge me-1 ' + check[0]}>{check[1]}</span>
          {a.contentFeedbackIt && <span>{a.contentFeedbackIt}</span>}
        </div>
      )}
      {corr.length === 0 && <div className="text-success">Nessun errore rilevato.</div>}
      {corr.map((c, i) => (
        <div key={i} className={'correction' + (c.severity === 'MAJOR' ? ' major' : '')}>
          <span className="badge bg-secondary-lt me-1">{c.category}</span>
          <s className="text-danger">{c.original}</s> → <strong className="text-success">{c.corrected}</strong>
          <div className="text-secondary">{c.explanationIt}</div>
        </div>
      ))}
      {(a.newWords || []).length > 0 && (
        <div className="mt-1">
          <span className="text-secondary">Parole nuove: </span>
          {a.newWords.map((w, i) => <span key={i} className="badge bg-blue-lt me-1">{w.term} = {w.translationIt}</span>)}
        </div>
      )}
      {a.noteIt && <div className="text-secondary mt-1">{a.noteIt}</div>}
    </div>
  );
}
