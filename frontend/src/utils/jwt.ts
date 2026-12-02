/**
 * Reads the issued-at / expiry times out of a JWT's payload — client-side only, purely to decide
 * when to renew or when a session is already dead. Never trusted for authorization: the backend
 * verifies the signature on every request regardless.
 */
export interface TokenTimes {
  issuedAtMs: number;
  expiresAtMs: number;
}

export function readTokenTimes(token: string | null): TokenTimes | null {
  if (!token) return null;
  try {
    const payload = token.split('.')[1];
    const json = atob(payload.replace(/-/g, '+').replace(/_/g, '/'));
    const { iat, exp } = JSON.parse(json) as { iat?: number; exp?: number };
    if (typeof iat !== 'number' || typeof exp !== 'number') return null;
    return { issuedAtMs: iat * 1000, expiresAtMs: exp * 1000 };
  } catch {
    return null;
  }
}

export function isTokenExpired(token: string | null): boolean {
  const times = readTokenTimes(token);
  return times !== null && times.expiresAtMs <= Date.now();
}
