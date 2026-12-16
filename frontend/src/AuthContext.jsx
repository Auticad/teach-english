import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { api } from './api.js';

const Ctx = createContext(null);
export const useAuth = () => useContext(Ctx);

export function AuthProvider({ children }) {
  const [user, setUser] = useState(undefined); // undefined = verifica in corso, null = non autenticato

  useEffect(() => {
    api.me().then(setUser).catch(() => setUser(null));
  }, []);

  const login = useCallback(async (u, p) => {
    const me = await api.login(u, p);
    setUser(me);
    return me;
  }, []);
  const logout = useCallback(async () => {
    try { await api.logout(); } finally { setUser(null); }
  }, []);

  return <Ctx.Provider value={{ user, login, logout }}>{children}</Ctx.Provider>;
}
