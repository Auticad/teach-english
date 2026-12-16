import { Link, NavLink, Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { IconHome, IconListDetails, IconLogout, IconSettings, IconMessages } from '@tabler/icons-react';
import { AuthProvider, useAuth } from './AuthContext.jsx';
import Login from './pages/Login.jsx';
import Home from './pages/Home.jsx';
import Lesson from './pages/Lesson.jsx';
import Lessons from './pages/Lessons.jsx';
import Content from './pages/Content.jsx';
import Settings from './pages/Settings.jsx';

function Shell({ children }) {
  const { user, logout } = useAuth();
  const link = ({ isActive }) => 'nav-link' + (isActive ? ' active' : '');
  return (
    <div className="page">
      <header className="navbar navbar-expand-md d-print-none">
        <div className="container-xl">
          <Link to="/" className="navbar-brand">teach-english</Link>
          <ul className="navbar-nav flex-row me-auto ms-3">
            <li className="nav-item"><NavLink to="/" end className={link}><IconHome size={18} className="me-1" />Home</NavLink></li>
            <li className="nav-item"><NavLink to="/lessons" className={link}><IconMessages size={18} className="me-1" />Lezioni</NavLink></li>
            <li className="nav-item"><NavLink to="/content" className={link}><IconListDetails size={18} className="me-1" />Contenuti</NavLink></li>
            <li className="nav-item"><NavLink to="/settings" className={link}><IconSettings size={18} className="me-1" />Impostazioni</NavLink></li>
          </ul>
          <span className="text-secondary me-3">{user.displayName || user.username}</span>
          <button className="btn btn-sm" onClick={logout}><IconLogout size={16} className="me-1" />Esci</button>
        </div>
      </header>
      <div className="page-wrapper">
        {import.meta.env.MODE === 'demo' && (
          <div className="alert alert-warning rounded-0 mb-0 text-center d-print-none" role="note">
            <strong>Versione dimostrativa.</strong> Gira tutta nel browser, senza server né modello: tutor, correzioni e lettura delle immagini
            sono simulati con poche regole fisse. Le lezioni restano solo in questo browser. La versione completa si installa con Docker
            (vedi il repository).
          </div>
        )}
        <div className="page-body"><div className="container-xl">{children}</div></div>
      </div>
    </div>
  );
}

function Protected({ children, admin = false }) {
  const { user } = useAuth();
  const loc = useLocation();
  if (user === undefined) return <div className="container py-5 text-center text-secondary">Caricamento…</div>;
  if (!user) return <Navigate to="/login" state={{ from: loc.pathname }} replace />;
  if (admin && user.role !== 'ADMIN') return <Navigate to="/" replace />;
  return <Shell>{children}</Shell>;
}

export default function App() {
  return (
    <AuthProvider>
      <Routes>
        <Route path="/login" element={<Login />} />
        <Route path="/" element={<Protected><Home /></Protected>} />
        <Route path="/lesson/:id" element={<Protected><Lesson /></Protected>} />
        <Route path="/lessons" element={<Protected><Lessons /></Protected>} />
        <Route path="/lessons/:id" element={<Protected><Lessons /></Protected>} />
        <Route path="/content" element={<Protected><Content /></Protected>} />
        <Route path="/settings" element={<Protected><Settings /></Protected>} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </AuthProvider>
  );
}
