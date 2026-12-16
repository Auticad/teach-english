/** Client HTTP: sessione via cookie, protezione CSRF con cookie XSRF-TOKEN + intestazione X-XSRF-TOKEN. */

function readCookie(name) {
  const m = document.cookie.match(new RegExp('(?:^|; )' + name + '=([^;]*)'));
  return m ? decodeURIComponent(m[1]) : null;
}

export class ApiError extends Error {
  constructor(status, message, body) {
    super(message);
    this.status = status;
    this.body = body;
  }
}

async function ensureCsrf() {
  if (readCookie('XSRF-TOKEN')) return;
  await fetch('/api/auth/csrf', { credentials: 'same-origin' });
}

async function request(method, url, body, { raw = false } = {}) {
  const headers = { Accept: 'application/json' };
  const unsafe = method !== 'GET';
  if (unsafe) {
    await ensureCsrf();
    const token = readCookie('XSRF-TOKEN');
    if (token) headers['X-XSRF-TOKEN'] = token;
  }
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  let res;
  try {
    res = await fetch(url, { method, headers, credentials: 'same-origin', body: body === undefined ? undefined : JSON.stringify(body) });
  } catch {
    throw new ApiError(0, 'Server non raggiungibile. Controlla che il backend sia avviato.');
  }
  if (res.status === 204) return null;
  if (raw) {
    if (!res.ok) throw new ApiError(res.status, 'Richiesta non riuscita');
    return res.text();
  }
  const text = await res.text();
  let data = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch {
    data = null;
  }
  if (!res.ok) {
    const msg = data?.message || data?.error || (res.status === 401 ? 'Sessione scaduta: accedi di nuovo.' : `Errore ${res.status}`);
    throw new ApiError(res.status, msg, data);
  }
  return data;
}

const get = (u) => request('GET', u);
const post = (u, b) => request('POST', u, b ?? {});
const put = (u, b) => request('PUT', u, b);
const patch = (u, b) => request('PATCH', u, b);
const del = (u) => request('DELETE', u);

export const api = {
  csrf: () => fetch('/api/auth/csrf', { credentials: 'same-origin' }),
  me: () => get('/api/auth/me'),
  login: (username, password) => post('/api/auth/login', { username, password }),
  logout: () => post('/api/auth/logout'),
  changePassword: (currentPassword, newPassword) => post('/api/auth/password', { currentPassword, newPassword }),

  profile: () => get('/api/profile'),
  saveProfile: (p) => put('/api/profile', p),

  usage: () => get('/api/usage/today'),
  saveLimits: (maxCalls, maxCostUsd) => put('/api/admin/limits', { maxCalls, maxCostUsd }),

  users: () => get('/api/admin/users'),
  createUser: (u) => post('/api/admin/users', u),
  updateUser: (id, u) => patch(`/api/admin/users/${id}`, u),

  targets: () => get('/api/sessions/targets'),
  sessions: (query = '') => get('/api/sessions' + query),
  sessionContexts: () => get('/api/sessions/contexts'),
  startSession: (b) => post('/api/sessions', b),
  session: (id) => get(`/api/sessions/${id}`),
  answer: (id, b) => post(`/api/sessions/${id}/answer`, b),
  turn: (id, turnId) => get(`/api/sessions/${id}/turns/${turnId}`),
  hint: (id, level) => post(`/api/sessions/${id}/hint?level=${level}`),
  endSession: (id) => post(`/api/sessions/${id}/end`),
  deleteSession: (id) => del(`/api/sessions/${id}`),
  markdown: (id) => request('GET', `/api/sessions/${id}/export.md`, undefined, { raw: true }),
  extractText: (mime, data) => post('/api/reading/extract', { mime, data }),
  translate: (text) => post('/api/tutor/translate', { text }),

  content: (params) => get('/api/content?' + new URLSearchParams(Object.entries(params).filter(([, v]) => v !== '' && v != null))),
  contentStats: () => get('/api/content/stats'),
  patchContent: (id, b) => patch(`/api/content/${id}`, b),
  approveHigh: (kind) => post('/api/content/approve-high' + (kind ? `?kind=${kind}` : '')),
  runImport: (replace = false) => post('/api/admin/import/run' + (replace ? '?replace=true' : '')),
  lastImport: () => get('/api/admin/import/last'),
};
