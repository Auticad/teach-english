import React from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter, HashRouter } from 'react-router-dom';
import '@tabler/core/dist/css/tabler.min.css';
import './style.css';
import App from './App.jsx';

// la demo su GitHub Pages usa gli indirizzi con # perché il sito è statico: un ricarica su /lessons darebbe 404
const Router = import.meta.env.MODE === 'demo' ? HashRouter : BrowserRouter;

createRoot(document.getElementById('root')).render(
  <React.StrictMode>
    <Router>
      <App />
    </Router>
  </React.StrictMode>,
);
