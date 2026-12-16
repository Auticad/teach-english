import { useState } from 'react';
import { Navigate, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '../AuthContext.jsx';

export default function Login() {
  const { user, login } = useAuth();
  const nav = useNavigate();
  const loc = useLocation();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  if (user) return <Navigate to={loc.state?.from || '/'} replace />;

  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      await login(username.trim(), password);
      nav(loc.state?.from || '/', { replace: true });
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="page page-center">
      <div className="container container-tight py-4">
        <h1 className="text-center mb-4">teach-english</h1>
        <form className="card card-md" onSubmit={submit} autoComplete="on">
          <div className="card-body">
            <h2 className="card-title text-center mb-4">Accedi</h2>
            {error && <div className="alert alert-danger" role="alert">{error}</div>}
            <div className="mb-3">
              <label className="form-label" htmlFor="u">Utente</label>
              <input id="u" className="form-control" value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username" autoFocus required />
            </div>
            <div className="mb-3">
              <label className="form-label" htmlFor="p">Password</label>
              <input id="p" type="password" className="form-control" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" required />
            </div>
            {import.meta.env.MODE === 'demo' && <div className="text-secondary small mb-3">Demo: va bene qualsiasi utente e password.</div>}
            <button className="btn btn-primary w-100" disabled={busy}>{busy ? 'Accesso…' : 'Accedi'}</button>
          </div>
        </form>
      </div>
    </div>
  );
}
