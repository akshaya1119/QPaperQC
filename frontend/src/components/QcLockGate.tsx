import { useEffect, useState, type ReactNode } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { lockManuscriptQc, unlockManuscriptQc, type QcLock, type QcScreen } from '../api/manuscriptQc';
import './QcLockGate.css';

/** How often an open screen renews its hold; the server lets a hold lapse after 90 s without one. */
const RENEW_MS = 30_000;

const formatTime = (iso: string) =>
  new Date(iso).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' });

/**
 * Paper QC and Question QC of one manuscript are open on one person's screen at a time. The
 * screen is shown only while this person holds the manuscript; anyone else sees who has it open
 * (an Administrator may take it over). The server refuses changes from anyone not holding it too.
 */
export default function QcLockGate({ screen, children }: { screen: QcScreen; children: ReactNode }) {
  const [searchParams] = useSearchParams();
  const transactionId = searchParams.get('transaction') ?? '';
  const [lock, setLock] = useState<QcLock | null>(null);
  // Each new attempt (Try again / Take over) asks again; `force` takes over someone else's hold.
  const [attempt, setAttempt] = useState({ n: 0, force: false });
  const [lost, setLost] = useState(false);

  useEffect(() => {
    if (!transactionId) return;
    let cancelled = false;
    let heldOnce = false;
    setLock(null);
    setLost(false);

    const renew = async (force = false) => {
      try {
        const result = await lockManuscriptQc(transactionId, screen, force);
        if (cancelled) return;
        if (heldOnce && !result.held) setLost(true);
        heldOnce = heldOnce || result.held;
        setLock(result);
      } catch {
        // A failed renewal (network blip, restart) keeps the screen; the next one tries again.
        if (!cancelled && !heldOnce) {
          setLock({ held: true, lockedBy: '', screen, since: new Date().toISOString(), canTakeOver: false });
        }
      }
    };

    renew(attempt.force);
    const timer = window.setInterval(() => renew(), RENEW_MS);
    const closing = () => unlockManuscriptQc(transactionId, true);
    window.addEventListener('pagehide', closing);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
      window.removeEventListener('pagehide', closing);
      if (heldOnce) unlockManuscriptQc(transactionId);
    };
  }, [transactionId, screen, attempt]);

  if (!transactionId) return <>{children}</>;
  if (!lock) return <p className="qc-lock-gate__checking">Opening…</p>;
  if (lock.held) return <>{children}</>;

  return (
    <div className="qc-lock-gate" role="alert">
      <h2>{lost ? `${lock.lockedBy} has taken over this manuscript` : 'Someone is already working on this manuscript'}</h2>
      <p>
        <strong>{lock.lockedBy}</strong> has it open in {lock.screen} since {formatTime(lock.since)}. Only one person can
        work on a manuscript&apos;s QC at a time, so it doesn&apos;t clash with their changes.
        {lost && ' Changes you had not yet saved were not saved.'}
      </p>
      <p className="qc-lock-gate__hint">
        It opens for you once they leave {lock.screen} (or within about a minute and a half of them closing the window).
      </p>
      <div className="qc-lock-gate__actions">
        <Link to="/manuscript-qc" className="qc-lock-gate__btn qc-lock-gate__btn--primary">
          Back to Manuscript QC
        </Link>
        <button type="button" className="qc-lock-gate__btn" onClick={() => setAttempt((a) => ({ n: a.n + 1, force: false }))}>
          Try again
        </button>
        {lock.canTakeOver && (
          <button
            type="button"
            className="qc-lock-gate__btn"
            onClick={() => {
              if (window.confirm(`Take over from ${lock.lockedBy}? Their screen will close and anything they haven't saved will be lost.`)) {
                setAttempt((a) => ({ n: a.n + 1, force: true }));
              }
            }}
          >
            Take over
          </button>
        )}
      </div>
    </div>
  );
}
