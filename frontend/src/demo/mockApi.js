/**
 * Interfaccia di programmazione SIMULATA per la demo su GitHub Pages: gira tutta nel browser, senza server né
 * database né modello. Replica il comportamento della modalità dimostrativa del backend (regole fisse per le
 * correzioni, risposte del tutor predefinite) così la schermata si può provare senza installare nulla.
 *
 * I dati delle lezioni restano nel localStorage di questo browser (se disponibile) e non vanno da nessuna parte.
 * Nessuna chiamata di rete: nemmeno le immagini vengono lette davvero (si ottiene un testo di esempio).
 */
import { MAX_CHARS, MIN_CHARS, clampCount } from '../reading.js';

export class ApiError extends Error {
  constructor(status, message, body) {
    super(message);
    this.status = status;
    this.body = body;
  }
}

const STORE_KEY = 'teach-english-demo-v1';
const USER = { id: 1, username: 'demo', displayName: 'Demo', role: 'USER', enabled: true };
const NOT_IN_DEMO = 'Non disponibile nella demo: serve la versione completa con il server.';

const QUESTIONS = [
  ['present perfect', 'Have you ever travelled to another country?'],
  ['present perfect', 'What is the most interesting book you have read recently?'],
  ['present perfect', 'How long have you lived in your city?'],
  ['past simple', 'What did you do last weekend?'],
  ['past simple', 'Where did you go on your last holiday?'],
  ['past simple', 'What was the last film you saw?'],
  ['conditionals', 'What would you do if you won a lot of money?'],
  ['conditionals', 'If you could live anywhere, where would you live?'],
  ['conditionals', 'What will you do if the weather is bad this weekend?'],
  ['used to', 'What did you use to do as a child?'],
  ['used to', 'Is there something you used to like but do not like now?'],
  ['used to', 'Where did you use to spend your summers?'],
].map(([target, term], i) => ({
  id: i + 1, kind: 'QUESTION', term, target, translation: '', example: '', status: 'APPROVED', confidence: 'HIGH', sourceRef: 'demo',
}));

const RULES = [
  [/\bI am agree\b/i, 'GRAMMAR', 'I agree', '«Agree» è già un verbo: in inglese non si dice «I am agree».', 'MAJOR'],
  [/\b(he|she|it) don't\b/i, 'GRAMMAR', "doesn't", 'Con he, she, it il presente negativo usa «doesn\'t», non «don\'t».', 'MAJOR'],
  [/\bmore better\b/i, 'GRAMMAR', 'better', '«Better» è già un comparativo: non serve «more».', 'MINOR'],
  [/\bI have (went|ate|saw|did)\b/i, 'TENSE', 'I went / I have gone', 'Il present perfect vuole il participio passato (gone, eaten, seen, done); «went» è il passato semplice.', 'MAJOR'],
  [/\bdepend(s)? of\b/i, 'PREPOSITION', 'depend on', 'In inglese si dice «depend on», non «depend of».', 'MINOR'],
  [/\byesterday\b[^.?!]*\bI (go|eat|see|have|make)\b/i, 'TENSE', 'past simple', 'Con «yesterday» si usa il passato semplice (I went, I ate, I saw...).', 'MAJOR'],
];
const REACTIONS = ['Thanks for sharing that.', 'That sounds interesting.', 'Good, thank you. I see.', 'Nice answer, thank you.'];
const FREE_FOLLOWUPS = ['Can you tell me a bit more about that?', 'How did you feel about it?', 'What do you usually do in that situation?', 'Why is that important to you?'];
const PHRASES = { 'come stai': 'How are you?', 'mi piace': 'I like it.', 'non lo so': "I don't know.", 'ho fame': "I'm hungry.", 'grazie mille': 'Thank you very much.' };
const DEMO_IMAGE_TEXT = 'This is a demo text. In demo mode no real model reads your picture, so the text is always the same. '
  + 'Replace it with the text of your page before you start the lesson, or use the full version with a model key.';

/* ---------- stato (localStorage se c'è, altrimenti memoria) ---------- */

let memory = null;
function load() {
  if (memory) return memory;
  let s = null;
  try { s = JSON.parse(globalThis.localStorage?.getItem(STORE_KEY) || 'null'); } catch { s = null; }
  memory = s && s.version === 1 ? s : { version: 1, nextSession: 1, nextTurn: 1, sessions: [], turns: {}, calls: 0, questions: QUESTIONS, profile: null };
  return memory;
}
function save() {
  try { globalThis.localStorage?.setItem(STORE_KEY, JSON.stringify(memory)); } catch { /* spazio finito o accesso negato: si continua in memoria */ }
}
/** Solo per i test: riparte da zero. */
export function resetDemo() {
  memory = null;
  try { globalThis.localStorage?.removeItem(STORE_KEY); } catch { /* niente */ }
}

const wait = (ms = 120) => new Promise((r) => setTimeout(r, ms));
const clone = (x) => (x === undefined ? x : JSON.parse(JSON.stringify(x)));
const words = (s) => (s.trim() ? s.trim().split(/\s+/).length : 0);

function owned(id) {
  const s = load().sessions.find((x) => x.id === Number(id));
  if (!s) throw new ApiError(404, 'Lezione non trovata.');
  return s;
}

/* ---------- logica del tutor (porta della modalità dimostrativa del backend) ---------- */

function analyse(text, reading) {
  const corrections = [];
  for (const [re, category, corrected, explanationIt, severity] of RULES) {
    const m = text.match(re);
    if (m) corrections.push({ category, original: m[0], corrected, explanationIt, severity });
  }
  const n = words(text);
  const newWords = /very good/i.test(text) ? [{ term: 'excellent', translationIt: 'eccellente' }] : [];
  const a = {
    corrections, newWords, targetUsed: 'PARTLY', difficulty: Math.min(5, 1 + Math.floor(n / 12)),
    noteIt: corrections.length === 0 ? '(Demo) Risposta chiara: continua così e prova ad aggiungere un motivo con «because».'
      : '(Demo) Ricontrolla la correzione indicata: è l\'errore più utile da sistemare.',
    contentCheck: null, contentFeedbackIt: null,
  };
  if (reading) {
    a.contentCheck = n >= 8 ? 'CORRECT' : n >= 4 ? 'PARTLY' : 'WRONG';
    a.contentFeedbackIt = a.contentCheck === 'CORRECT' ? '(Demo) Risposta completa: riprende bene il testo.'
      : '(Demo) Risposta troppo breve: riguarda il testo e aggiungi un dettaglio.';
  }
  return a;
}

function readingQuestions(text, count) {
  const sentences = text.split(/(?<=[.!?])\s+/).filter(Boolean);
  const out = [];
  for (let i = 0; i < count; i++) {
    const s = sentences.length ? sentences[i % sentences.length].trim() : '';
    const head = s.split(/\s+/).slice(0, 5).join(' ').replace(/["“”]/g, '');
    out.push(head ? `(demo) Question ${i + 1}: what does the text say after the words: ${head}?` : `(demo) Question ${i + 1}: what is the main idea of the text?`);
  }
  return out;
}

function queueOf(s) {
  return s.mode === 'READING' ? s.questions : s.mode === 'INTERVIEW' ? s.queueIds : [];
}
function questionText(s, pos) {
  if (s.mode === 'READING') return s.questions[pos];
  const q = load().questions.find((x) => x.id === s.queueIds[pos]);
  return q ? q.term : '';
}
function view(s) {
  return {
    id: s.id, mode: s.mode, topic: s.topic, target: s.target, levelStart: s.levelStart, status: s.status,
    queuePos: s.queuePos, queueTotal: queueOf(s).length, startedAt: s.startedAt, endedAt: s.endedAt,
  };
}
function turnView(t) {
  const { _analysis, ...rest } = t;
  return clone(rest);
}
function addTurn(sid, role, text, extra = {}) {
  const st = load();
  const list = (st.turns[sid] ||= []);
  const t = {
    id: st.nextTurn++, seq: list.length + 1, role, text, inputMode: extra.inputMode || null, sttConfidence: extra.sttConfidence ?? null,
    latencyMs: extra.latencyMs ?? null, hintLevel: extra.hintLevel ?? null, analysisStatus: role === 'USER' ? 'PENDING' : 'NONE', analysis: null,
  };
  list.push(t);
  return t;
}

/* ---------- riepilogo e markdown ---------- */

function cell(s) { return (s || '').replace(/\|/g, '\\|').replace(/\s*\n\s*/g, ' ').trim(); }
const two = (n) => String(n).padStart(2, '0');

function buildDebrief(s, turns) {
  const users = turns.filter((t) => t.role === 'USER');
  const corrections = users.flatMap((t) => (t._analysis?.corrections || []));
  const newWords = [];
  for (const t of users) for (const w of t._analysis?.newWords || []) if (!newWords.some((x) => x.term.toLowerCase() === w.term.toLowerCase())) newWords.push(w);
  const verbs = [...new Set(corrections.filter((c) => c.category === 'TENSE').map((c) => `${c.original} → ${c.corrected} — ${c.explanationIt}`))];
  const hints = users.filter((t) => (t.hintLevel || 0) > 0).length;
  const conf = users.filter((t) => t.sttConfidence != null).map((t) => t.sttConfidence);
  const lat = users.filter((t) => t.latencyMs != null).map((t) => t.latencyMs);
  const avg = (a) => (a.length ? a.reduce((x, y) => x + y, 0) / a.length : null);
  const stats = {
    userTurns: users.length, hintsUsed: hints, avgSttConfidence: avg(conf), avgLatencyMs: avg(lat) == null ? null : Math.round(avg(lat)),
    correctionCount: corrections.length, majorCount: corrections.filter((c) => c.severity === 'MAJOR').length,
  };
  let comprehension = null;
  if (s.mode === 'READING') {
    const count = (v) => users.filter((t) => t._analysis?.contentCheck === v).length;
    const c = { correct: count('CORRECT'), partly: count('PARTLY'), wrong: count('WRONG') };
    comprehension = { ...c, total: c.correct + c.partly + c.wrong };
  }
  return {
    summaryIt: users.length === 0 ? 'Lezione chiusa senza risposte.'
      : `(Demo) Lezione completata: ${users.length} risposte e ${corrections.length} correzioni. Con la versione completa e una chiave del modello qui troverai un riepilogo personalizzato dei tuoi punti di forza e di quelli da migliorare.`,
    strengthsIt: users.length ? ['Hai risposto a tutte le domande.'] : [],
    newWords: newWords.slice(0, 12), verbsAndTenses: verbs.slice(0, 12),
    speakingTips: ['Speak a little slower and finish each sentence (parla un po\' più lentamente e concludi ogni frase).', 'Use connectors like because and so (usa connettivi come because e so).'],
    stats, corrections, comprehension,
  };
}

function renderMarkdown(s, turns, d) {
  const dt = new Date(s.startedAt);
  const date = `${dt.getFullYear()}-${two(dt.getMonth() + 1)}-${two(dt.getDate())}`;
  const q = (v) => '"' + String(v).replace(/\\/g, '\\\\').replace(/"/g, '\\"') + '"';
  const o = ['---', `title: ${q('Lezione di inglese ' + date)}`, `date: ${date}`, `time: ${two(dt.getHours())}:${two(dt.getMinutes())}`, `mode: ${s.mode.toLowerCase()}`];
  if (s.topic) o.push(`topic: ${q(s.topic)}`);
  if (s.target) o.push(`target: ${q(s.target)}`);
  o.push('level: B1', `answers: ${d.stats.userTurns}`, `corrections: ${d.stats.correctionCount}`, 'tags: [inglese, teach-english]', '---', '', `# Lezione di inglese del ${date}`, '', '## Riepilogo', '', d.summaryIt, '');
  if (d.strengthsIt.length) { o.push('Punti di forza:', ''); d.strengthsIt.forEach((x) => o.push('- ' + x)); o.push(''); }
  if (s.mode === 'READING' && s.sourceText) {
    o.push('## Testo letto', '');
    s.sourceText.split(/\r?\n/).forEach((l) => o.push('> ' + l));
    o.push('');
    if (d.comprehension && d.comprehension.total > 0) {
      const c = d.comprehension;
      o.push(`Comprensione: ${c.correct} risposte corrette, ${c.partly} parziali, ${c.wrong} da rivedere (su ${c.total}).`, '');
    }
  }
  o.push('## Dialogo', '');
  for (const t of turns) {
    o.push(`**${t.role === 'TUTOR' ? 'Tutor' : 'Tu'}:** ${t.text.trim()}`, '');
    const a = t._analysis;
    if (t.role === 'USER' && a?.contentFeedbackIt) o.push(`> Contenuto: ${cell(a.contentFeedbackIt)}`, '');
    if (t.role === 'USER' && a) {
      for (const c of a.corrections) o.push(`> Correzione: «${c.original}» → «${c.corrected}»${c.explanationIt ? ' — ' + c.explanationIt : ''}`, '');
    }
  }
  o.push('## Errori e correzioni', '');
  if (d.corrections.length === 0) o.push('Nessun errore rilevato in questa lezione.', '');
  else {
    o.push('| Categoria | Detto | Corretto | Spiegazione |', '|---|---|---|---|');
    d.corrections.forEach((c) => o.push(`| ${cell(c.category)} | ${cell(c.original)} | ${cell(c.corrected)} | ${cell(c.explanationIt)} |`));
    o.push('');
  }
  o.push('## Parole e frasi nuove', '');
  if (d.newWords.length === 0) o.push('Nessuna parola nuova segnalata.', '');
  else { d.newWords.forEach((w) => o.push(`- **${w.term}** — ${w.translationIt || ''}`)); o.push(''); }
  o.push('## Verbi e tempi da ripassare', '');
  if (d.verbsAndTenses.length === 0) o.push('Nessun tempo verbale da ripassare in particolare.', '');
  else { d.verbsAndTenses.forEach((x) => o.push('- ' + x)); o.push(''); }
  o.push('## Consigli per parlare meglio', '');
  d.speakingTips.forEach((x) => o.push('- ' + x));
  o.push('', 'Nota: la pronuncia non viene valutata, perché il riconoscimento vocale restituisce solo il testo. Un testo corretto indica che sei stato comprensibile.');
  return o.join('\n');
}

/* ---------- ricerca ---------- */

function searchSessions(query) {
  const p = new URLSearchParams((query || '').replace(/^\?/, ''));
  const st = load();
  const from = p.get('from');
  const to = p.get('to');
  if (from && to && to < from) throw new ApiError(400, 'La data finale precede quella iniziale.');
  const ctx = p.get('context');
  const terms = (p.get('q') || '').toLowerCase().split(/\s+/).filter(Boolean);
  const day = (iso) => { const d = new Date(iso); return `${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())}`; };
  return st.sessions
    .filter((s) => (!from || day(s.startedAt) >= from) && (!to || day(s.startedAt) <= to)
      && (!p.get('mode') || s.mode === p.get('mode')) && (!p.get('status') || s.status === p.get('status'))
      && (!ctx || s.target === ctx || s.topic === ctx))
    .filter((s) => {
      if (terms.length === 0) return true;
      const turns = st.turns[s.id] || [];
      const hay = [s.summaryMd, s.topic, s.target, s.sourceText, ...turns.map((t) => t.text),
        ...turns.flatMap((t) => (t._analysis?.corrections || []).flatMap((c) => [c.original, c.corrected, c.explanationIt]))]
        .filter(Boolean).join('\n').toLowerCase();
      return terms.every((t) => hay.includes(t));
    })
    .sort((a, b) => b.startedAt.localeCompare(a.startedAt))
    .slice(0, 200)
    .map(view);
}

/* ---------- l'API che le pagine usano (stessa forma di api.js) ---------- */

export const api = {
  csrf: async () => null,
  me: async () => clone(USER),
  login: async () => clone(USER),
  logout: async () => null,
  changePassword: async () => { throw new ApiError(400, NOT_IN_DEMO); },

  profile: async () => {
    const st = load();
    st.profile ||= { level: 2, feedbackMode: 'MIXED', hintMode: 'AUTO', hintTimeoutSec: 10, ttsRate: 1, autoSendMs: 3000, listenWhileSpeaking: false };
    return clone(st.profile);
  },
  saveProfile: async (p) => { load().profile = clone(p); save(); return clone(p); },

  usage: async () => ({ calls: load().calls, costUsd: 0, tokensIn: 0, tokensOut: 0, maxCalls: 200, maxCostUsd: 2, simulatedOnly: true }),
  saveLimits: async () => { throw new ApiError(400, NOT_IN_DEMO); },
  users: async () => [clone(USER)],
  createUser: async () => { throw new ApiError(400, NOT_IN_DEMO); },
  updateUser: async () => { throw new ApiError(400, NOT_IN_DEMO); },

  targets: async () => {
    const approved = load().questions.filter((q) => q.status === 'APPROVED');
    const counts = {};
    approved.forEach((q) => { counts[q.target] = (counts[q.target] || 0) + 1; });
    return { targets: Object.entries(counts).sort().map(([target, n]) => ({ target, n })), approvedQuestions: approved.length };
  },
  sessions: async (query = '') => { await wait(60); return searchSessions(query); },
  sessionContexts: async () => [...new Set(load().sessions.flatMap((s) => [s.target, s.topic]).filter(Boolean))].sort(),

  startSession: async (b) => {
    await wait(250);
    const st = load();
    const mode = b.mode;
    if (!['INTERVIEW', 'FREE', 'READING'].includes(mode)) throw new ApiError(400, 'Modalità non valida.');
    const s = {
      id: st.nextSession++, mode, topic: (b.topic || '').trim() || null, target: null, levelStart: 2, status: 'ACTIVE', queuePos: 0, followups: 0,
      startedAt: new Date().toISOString(), endedAt: null, summaryMd: null, debrief: null, sourceText: null, queueIds: [], questions: [],
    };
    let opening;
    if (mode === 'INTERVIEW') {
      const pool = st.questions.filter((q) => q.status === 'APPROVED' && (!b.target || q.target === b.target));
      if (pool.length === 0) throw new ApiError(409, 'Non ci sono domande approvate per questa struttura.');
      const count = Math.max(1, Math.min(30, Number(b.count) || 8));
      s.target = b.target || null;
      s.queueIds = [...pool].sort(() => Math.random() - 0.5).slice(0, count).map((q) => q.id);
      opening = `Hello! Let's practise English together. I have ${s.queueIds.length} questions for you. Take your time. Here is the first one: ${questionText(s, 0)}`;
    } else if (mode === 'READING') {
      const raw = (b.text || '').trim();
      if (raw.length > MAX_CHARS) throw new ApiError(400, `Il testo è troppo lungo (massimo ${MAX_CHARS} caratteri): usa un brano più breve.`);
      if (raw.length < MIN_CHARS) throw new ApiError(400, `Il testo è troppo corto: servono almeno ${MIN_CHARS} caratteri per preparare delle domande.`);
      s.sourceText = raw.replace(/"""/g, "'''").replace(/\r\n?/g, '\n');
      s.questions = readingQuestions(s.sourceText, clampCount(b.count));
      s.topic ||= 'Testo: ' + s.sourceText.replace(/\s+/g, ' ').split(' ').slice(0, 6).join(' ').slice(0, 60);
      opening = `Hello! Let's talk about the text you chose. I have ${s.questions.length} questions about it. Take your time. Here is the first one: ${s.questions[0]}`;
    } else {
      opening = `Hello! Let's have a relaxed chat${s.topic ? ' about ' + s.topic : ''}. ${s.topic ? 'What do you like most about ' + s.topic + '?' : 'What is on your mind today?'}`;
    }
    st.sessions.push(s);
    st.calls += 1;
    const tutorTurn = addTurn(s.id, 'TUTOR', opening);
    save();
    return { session: view(s), tutorTurn: turnView(tutorTurn), simulated: true };
  },

  session: async (id) => {
    const s = owned(id);
    const st = load();
    return {
      session: view(s), turns: (st.turns[s.id] || []).map(turnView), debrief: clone(s.debrief),
      sourceText: s.mode === 'READING' ? s.sourceText : null,
    };
  },

  answer: async (id, b) => {
    await wait(250);
    const s = owned(id);
    if (s.status !== 'ACTIVE') throw new ApiError(409, 'La lezione è chiusa.');
    const text = (b.text || '').trim();
    if (!text) throw new ApiError(400, 'La risposta è vuota.');
    const st = load();
    st.calls += 2;
    const userTurn = addTurn(s.id, 'USER', text, b);
    userTurn._analysis = analyse(text, s.mode === 'READING');
    const turnsCount = (st.turns[s.id] || []).filter((t) => t.role === 'USER').length;
    const reaction = REACTIONS[turnsCount % REACTIONS.length];
    let utterance;
    let finished = false;
    if (s.mode === 'FREE') {
      utterance = `${reaction} ${FREE_FOLLOWUPS[turnsCount % FREE_FOLLOWUPS.length]}`;
    } else if (words(text) < 6 && s.followups < 1) {
      s.followups += 1;
      utterance = `${reaction} Can you tell me a little more?`;
    } else {
      s.queuePos += 1;
      s.followups = 0;
      if (s.queuePos < queueOf(s).length) utterance = `${reaction} Next question: ${questionText(s, s.queuePos)}`;
      else { finished = true; utterance = `${reaction} That was the last question. Well done! Say "end lesson" when you are ready for your summary.`; }
    }
    const tutorTurn = addTurn(s.id, 'TUTOR', utterance);
    save();
    return { userTurn: turnView(userTurn), tutorTurn: turnView(tutorTurn), queuePos: s.queuePos, queueTotal: queueOf(s).length, queueFinished: finished };
  },

  /** L'analisi «arriva dopo»: la prima richiesta la trova pronta, come nel polling del backend. */
  turn: async (id, turnId) => {
    await wait(300);
    const s = owned(id);
    const t = (load().turns[s.id] || []).find((x) => x.id === Number(turnId));
    if (!t) throw new ApiError(404, 'Risposta non trovata.');
    if (t.role === 'USER' && t.analysisStatus === 'PENDING') {
      t.analysisStatus = 'DONE';
      t.analysis = clone(t._analysis);
      save();
    }
    return turnView(t);
  },

  hint: async (id, level) => {
    const s = owned(id);
    const lv = Math.max(1, Math.min(3, Number(level) || 1));
    load().calls += lv === 1 ? 0 : 1;
    const q = questionText(s, Math.min(s.queuePos, Math.max(0, queueOf(s).length - 1))) || 'the question';
    const text = lv === 1 ? q : lv === 2 ? 'Try starting with: "I usually ... because ..."'
      : `For example: "I think it depends. Usually I prefer the simple option, because it is easier."  (question: ${q})`;
    save();
    return { level: lv, text };
  },

  endSession: async (id) => {
    await wait(300);
    const s = owned(id);
    if (s.status === 'ACTIVE') {
      const turns = load().turns[s.id] || [];
      turns.filter((t) => t.role === 'USER' && t.analysisStatus === 'PENDING').forEach((t) => { t.analysisStatus = 'DONE'; t.analysis = clone(t._analysis); });
      s.debrief = buildDebrief(s, turns);
      s.summaryMd = renderMarkdown(s, turns, s.debrief);
      s.status = 'ENDED';
      s.endedAt = new Date().toISOString();
      save();
    }
    return api.session(id);
  },

  deleteSession: async (id) => {
    const st = load();
    owned(id);
    st.sessions = st.sessions.filter((x) => x.id !== Number(id));
    delete st.turns[Number(id)];
    save();
    return null;
  },

  markdown: async (id) => {
    const s = owned(id);
    if (s.status === 'ACTIVE') throw new ApiError(409, 'La lezione è ancora aperta.');
    return s.summaryMd;
  },

  translate: async (text) => {
    await wait(200);
    load().calls += 1;
    const key = (text || '').toLowerCase().replace(/[^\p{L} ]/gu, '').trim();
    return {
      english: PHRASES[key] || `(demo mode: an API key is needed to translate) ${text}`,
      tipIt: 'Tip: ripeti la frase ad alta voce due volte, la seconda più velocemente.',
    };
  },

  /** Nella demo nessuna immagine viene letta: si restituisce sempre lo stesso testo di esempio. */
  extractText: async () => {
    await wait(600);
    return { text: DEMO_IMAGE_TEXT, noteIt: '(Demo) Nessun modello ha letto davvero l\'immagine: questo è un testo di esempio.', truncated: false, simulated: true };
  },

  content: async (params = {}) => {
    const p = params instanceof URLSearchParams ? Object.fromEntries(params) : params;
    const q = (p.q || '').toLowerCase();
    const items = load().questions.filter((x) => (!p.kind || x.kind === p.kind) && (!p.status || x.status === p.status)
      && (!p.confidence || x.confidence === p.confidence) && (!q || x.term.toLowerCase().includes(q)));
    const size = Number(p.size) || 50;
    const page = Number(p.page) || 0;
    return { items: clone(items.slice(page * size, page * size + size)), total: items.length, size };
  },
  contentStats: async () => {
    const n = {};
    load().questions.forEach((x) => { const k = x.kind + '|' + x.status; n[k] = (n[k] || 0) + 1; });
    return Object.entries(n).map(([k, v]) => { const [kind, status] = k.split('|'); return { kind, status, n: v }; });
  },
  patchContent: async (id, b) => {
    const it = load().questions.find((x) => x.id === Number(id));
    if (!it) throw new ApiError(404, 'Elemento non trovato.');
    Object.assign(it, b);
    save();
    return clone(it);
  },
  approveHigh: async () => ({ approved: 0 }),
  runImport: async () => { throw new ApiError(400, NOT_IN_DEMO); },
  lastImport: async () => null,
};

