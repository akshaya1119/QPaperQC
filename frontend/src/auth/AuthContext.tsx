import axios from 'axios';
import { createContext, useContext, useEffect, useState, type ReactNode } from 'react';
import apiClient, { SESSION_EXPIRED_EVENT } from '../api/client';
import { IDLE_NOTICE_STORAGE_KEY } from '../hooks/useIdleTimer';
import { isTokenExpired, readTokenTimes } from '../utils/jwt';

interface AuthUser {
  username: string;
  role: string;
  tenantId: string;
}

export interface OtpChallenge {
  challengeId: string;
  maskedEmail: string;
}

interface AuthContextValue {
  user: AuthUser | null;
  /** Resolves with a challenge when the server wants an emailed code too; otherwise signs in. */
  login: (username: string, password: string) => Promise<OtpChallenge | null>;
  verifyOtp: (username: string, challengeId: string, code: string) => Promise<void>;
  resendOtp: (challengeId: string) => Promise<OtpChallenge>;
  logout: () => void;
}

const STORAGE_KEY = 'jwt';
const SESSION_CHECK_INTERVAL_MS = 60_000;
const SESSION_EXPIRED_NOTICE = 'Your session expired. Please sign in again.';
const SIGNED_OUT_ELSEWHERE_NOTICE = 'You were signed out because your session ended in another QPaperQC tab. Please sign in again.';
const AuthContext = createContext<AuthContextValue | undefined>(undefined);

function readStoredUser(): AuthUser | null {
  const username = localStorage.getItem('auth-username');
  const role = localStorage.getItem('auth-role');
  const tenantId = localStorage.getItem('auth-tenant-id');
  const token = localStorage.getItem(STORAGE_KEY);
  if (!token || !username || !role || !tenantId) {
    return null;
  }
  // Reopening the app after the token died (e.g. next morning) goes straight to the login page
  // rather than into a shell where every request silently fails.
  if (isTokenExpired(token)) {
    clearStoredSession();
    sessionStorage.setItem(IDLE_NOTICE_STORAGE_KEY, SESSION_EXPIRED_NOTICE);
    return null;
  }
  return { username, role, tenantId };
}

function clearStoredSession() {
  localStorage.removeItem(STORAGE_KEY);
  localStorage.removeItem('auth-username');
  localStorage.removeItem('auth-role');
  localStorage.removeItem('auth-tenant-id');
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<AuthUser | null>(() => readStoredUser());

  const storeSession = (username: string, data: { token: string; role: string; tenantId: string }) => {
    localStorage.setItem(STORAGE_KEY, data.token);
    localStorage.setItem('auth-username', username);
    localStorage.setItem('auth-role', data.role);
    localStorage.setItem('auth-tenant-id', data.tenantId);
    setUser({ username, role: data.role, tenantId: data.tenantId });
  };

  const login = async (username: string, password: string): Promise<OtpChallenge | null> => {
    const response = await apiClient.post('/api/v1/auth/login', { username, password });
    if (response.data.otpRequired) {
      return { challengeId: response.data.challengeId, maskedEmail: response.data.maskedEmail };
    }
    storeSession(username, response.data);
    return null;
  };

  const verifyOtp = async (username: string, challengeId: string, code: string) => {
    const response = await apiClient.post('/api/v1/auth/login/verify-otp', { challengeId, code });
    storeSession(username, response.data);
  };

  const resendOtp = async (challengeId: string): Promise<OtpChallenge> => {
    const response = await apiClient.post('/api/v1/auth/login/resend-otp', { challengeId });
    return { challengeId: response.data.challengeId, maskedEmail: response.data.maskedEmail };
  };

  const logout = () => {
    clearStoredSession();
    setUser(null);
  };

  /**
   * Sliding session: the server's token has a fixed lifetime from when it was issued, so while the
   * app is open it's renewed once less than half that lifetime remains — an actively used session
   * is never cut off mid-work; only the 15-minute idle sign-out ends it. Checked every minute and
   * again whenever the tab becomes visible, since browsers throttle timers in background tabs. If
   * the token has already died anyway (e.g. the laptop slept), sign out with an explanation.
   */
  useEffect(() => {
    if (!user) return;

    const expireSession = () => {
      sessionStorage.setItem(IDLE_NOTICE_STORAGE_KEY, SESSION_EXPIRED_NOTICE);
      clearStoredSession();
      setUser(null);
    };

    let refreshing = false;
    const checkSession = async () => {
      const times = readTokenTimes(localStorage.getItem(STORAGE_KEY));
      if (!times) return;
      const now = Date.now();
      if (times.expiresAtMs <= now) {
        expireSession();
        return;
      }
      const lifetimeMs = times.expiresAtMs - times.issuedAtMs;
      if (refreshing || times.expiresAtMs - now > lifetimeMs / 2) return;

      refreshing = true;
      try {
        const response = await apiClient.post('/api/v1/auth/refresh');
        localStorage.setItem(STORAGE_KEY, response.data.token);
      } catch (err) {
        // 401 = the account or its tenant was deactivated since login — end the session now.
        // Anything else (network blip, server restarting) is retried on the next check.
        if (axios.isAxiosError(err) && err.response?.status === 401) {
          expireSession();
        }
      } finally {
        refreshing = false;
      }
    };

    const onVisible = () => {
      if (document.visibilityState === 'visible') checkSession();
    };

    checkSession();
    const interval = setInterval(checkSession, SESSION_CHECK_INTERVAL_MS);
    document.addEventListener('visibilitychange', onVisible);
    window.addEventListener(SESSION_EXPIRED_EVENT, expireSession);
    return () => {
      clearInterval(interval);
      document.removeEventListener('visibilitychange', onVisible);
      window.removeEventListener(SESSION_EXPIRED_EVENT, expireSession);
    };
  }, [user]);

  /**
   * Every QPaperQC tab of this browser shares one sign-in (localStorage): when another tab signs
   * out — timeout, idle or the Sign out button — this tab signs out too, at once, instead of
   * carrying on with a login the server will refuse; when another tab signs in, this one picks
   * the new sign-in up. (Other browsers on the same PC keep their own sign-in.)
   */
  useEffect(() => {
    const onStorage = (event: StorageEvent) => {
      if (event.key !== STORAGE_KEY && event.key !== 'auth-username' && event.key !== null) return;
      const token = localStorage.getItem(STORAGE_KEY);
      if (!token) {
        if (user) {
          sessionStorage.setItem(IDLE_NOTICE_STORAGE_KEY, SIGNED_OUT_ELSEWHERE_NOTICE);
          setUser(null);
        }
        return;
      }
      const stored = readStoredUser();
      if (stored && (!user || stored.username !== user.username)) {
        setUser(stored);
      }
    };
    window.addEventListener('storage', onStorage);
    return () => window.removeEventListener('storage', onStorage);
  }, [user]);

  return <AuthContext.Provider value={{ user, login, verifyOtp, resendOtp, logout }}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return ctx;
}
