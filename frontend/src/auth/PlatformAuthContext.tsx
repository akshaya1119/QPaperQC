import { createContext, useContext, useState, type ReactNode } from 'react';
import platformClient from '../api/platformClient';

interface PlatformAdmin {
  username: string;
}

interface PlatformAuthContextValue {
  admin: PlatformAdmin | null;
  login: (username: string, password: string) => Promise<void>;
  logout: () => void;
}

const STORAGE_KEY = 'platform-jwt';
const PlatformAuthContext = createContext<PlatformAuthContextValue | undefined>(undefined);

function readStoredAdmin(): PlatformAdmin | null {
  const username = localStorage.getItem('platform-username');
  if (!localStorage.getItem(STORAGE_KEY) || !username) {
    return null;
  }
  return { username };
}

export function PlatformAuthProvider({ children }: { children: ReactNode }) {
  const [admin, setAdmin] = useState<PlatformAdmin | null>(() => readStoredAdmin());

  const login = async (username: string, password: string) => {
    const response = await platformClient.post('/api/v1/platform-auth/login', { username, password });
    const { token } = response.data;

    localStorage.setItem(STORAGE_KEY, token);
    localStorage.setItem('platform-username', username);

    setAdmin({ username });
  };

  const logout = () => {
    localStorage.removeItem(STORAGE_KEY);
    localStorage.removeItem('platform-username');
    setAdmin(null);
  };

  return <PlatformAuthContext.Provider value={{ admin, login, logout }}>{children}</PlatformAuthContext.Provider>;
}

export function usePlatformAuth(): PlatformAuthContextValue {
  const ctx = useContext(PlatformAuthContext);
  if (!ctx) {
    throw new Error('usePlatformAuth must be used within a PlatformAuthProvider');
  }
  return ctx;
}
