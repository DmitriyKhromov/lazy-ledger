import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { api, setUnauthorizedHandler, tokenStorage } from '../api/client';
import { unwrap } from '../api/http';

interface AuthValue {
  token: string | null;
  email: string | null;
  login: (email: string, password: string) => Promise<void>;
  register: (email: string, password: string) => Promise<void>;
  logout: () => void;
}

const AuthContext = createContext<AuthValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [token, setToken] = useState<string | null>(tokenStorage.get());
  const [email, setEmail] = useState<string | null>(null);

  const logout = useCallback(() => {
    tokenStorage.clear();
    setToken(null);
    setEmail(null);
  }, []);

  useEffect(() => {
    setUnauthorizedHandler(logout);
    return () => setUnauthorizedHandler(null);
  }, [logout]);

  useEffect(() => {
    if (!token) return;
    let cancelled = false;
    unwrap(api.GET('/auth/me'))
      .then((user) => {
        if (!cancelled) setEmail(user.email);
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [token]);

  const login = useCallback(async (emailValue: string, password: string) => {
    const result = await unwrap(api.POST('/auth/login', { body: { email: emailValue, password } }));
    tokenStorage.set(result.accessToken);
    setEmail(emailValue);
    setToken(result.accessToken);
  }, []);

  const register = useCallback(
    async (emailValue: string, password: string) => {
      await unwrap(api.POST('/auth/register', { body: { email: emailValue, password } }));
      await login(emailValue, password);
    },
    [login],
  );

  const value = useMemo(() => ({ token, email, login, register, logout }), [token, email, login, register, logout]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthValue {
  const value = useContext(AuthContext);
  if (!value) throw new Error('AuthProvider отсутствует');
  return value;
}
