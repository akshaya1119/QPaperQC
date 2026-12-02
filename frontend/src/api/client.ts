import axios from 'axios';
import { isTokenExpired } from '../utils/jwt';

const apiClient = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080',
});

apiClient.interceptors.request.use((config) => {
  const token = localStorage.getItem('jwt');
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

/**
 * Fired when a request is rejected and the stored token has already expired — AuthContext listens
 * and signs the user out with an explanation, instead of every screen silently failing to load.
 * (The backend answers a missing/expired/invalid login with 401 "please sign in again", and a
 * role it doesn't allow with 403.)
 */
export const SESSION_EXPIRED_EVENT = 'qpaperqc:session-expired';

apiClient.interceptors.response.use(undefined, (error) => {
  const status = error?.response?.status;
  const url: string = error?.config?.url ?? '';
  const signingIn = url.includes('/auth/login') || url.includes('/platform-auth/login') || url.includes('/auth/forgot-password')
    || url.includes('/auth/reset-password');
  // 401 = the server has no valid login for this request (expired, or refused) — sign out with an
  // explanation even if this browser still thinks the login is current. A 403 is a role the screen
  // doesn't allow, unless the login has also run out.
  if (!signingIn && localStorage.getItem('jwt')
      && (status === 401 || (status === 403 && isTokenExpired(localStorage.getItem('jwt'))))) {
    window.dispatchEvent(new Event(SESSION_EXPIRED_EVENT));
  }
  return Promise.reject(error);
});

export default apiClient;
