import { useEffect, useRef, useState } from 'react';

const ACTIVITY_EVENTS = ['mousemove', 'mousedown', 'keydown', 'scroll', 'touchstart'] as const;

/** sessionStorage key used to hand an explanatory message to the login page after an idle logout. */
export const IDLE_NOTICE_STORAGE_KEY = 'qpaperqc-idle-notice';

/** Seconds of inactivity before automatic sign-out (shared by AppShell and SettingsPage). */
export const IDLE_TIMEOUT_SECONDS = 15 * 60;

/**
 * Tracks seconds since the last user activity (mouse/keyboard/scroll/touch) and
 * fires `onTimeout` once when `timeoutSeconds` of inactivity has elapsed. Any
 * activity resets the countdown. `onTimeout` doesn't need to be memoized.
 */
/** localStorage key holding the last activity time in any QPaperQC tab of this browser. */
const SHARED_ACTIVITY_KEY = 'qpaperqc-last-activity';

function sharedLastActivity(): number {
  try {
    return Number(localStorage.getItem(SHARED_ACTIVITY_KEY)) || 0;
  } catch {
    return 0;
  }
}

/**
 * Inactivity is counted across every QPaperQC tab of the browser: activity in one tab keeps them
 * all signed in — signing out in one tab now signs out the others, so an unused background tab
 * must not end the session of the tab being worked in.
 */
export function useIdleTimer(timeoutSeconds: number, onTimeout: () => void): number {
  const [secondsRemaining, setSecondsRemaining] = useState(timeoutSeconds);
  const lastActivityRef = useRef(Date.now());
  const lastSharedWriteRef = useRef(0);
  const firedRef = useRef(false);
  const onTimeoutRef = useRef(onTimeout);
  onTimeoutRef.current = onTimeout;

  useEffect(() => {
    const markActive = () => {
      const now = Date.now();
      lastActivityRef.current = now;
      firedRef.current = false;
      if (now - lastSharedWriteRef.current > 5000) { // shared at most every 5 s — mousemove fires constantly
        lastSharedWriteRef.current = now;
        try {
          localStorage.setItem(SHARED_ACTIVITY_KEY, String(now));
        } catch {
          // storage unavailable — this tab's own activity still counts
        }
      }
    };

    markActive();
    ACTIVITY_EVENTS.forEach((event) => window.addEventListener(event, markActive, { passive: true }));

    const interval = setInterval(() => {
      const lastActivity = Math.max(lastActivityRef.current, sharedLastActivity());
      const elapsedSeconds = Math.floor((Date.now() - lastActivity) / 1000);
      const remaining = Math.max(0, timeoutSeconds - elapsedSeconds);
      setSecondsRemaining(remaining);

      if (remaining === 0 && !firedRef.current) {
        firedRef.current = true;
        onTimeoutRef.current();
      }
    }, 1000);

    return () => {
      ACTIVITY_EVENTS.forEach((event) => window.removeEventListener(event, markActive));
      clearInterval(interval);
    };
  }, [timeoutSeconds]);

  return secondsRemaining;
}
