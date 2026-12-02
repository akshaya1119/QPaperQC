import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { searchTransactionLogs, type TransactionLog } from '../api/transactionLogs';
import { getDashboardSummary, type DashboardSummary } from '../api/dashboard';
import './DashboardPage.css';

// Live figures (see DashboardService): the first three for the chosen date range, QC Pending as of now.

/** Today in the browser's time zone, as YYYY-MM-DD (what a date box holds). */
function today(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function rangeLabel(from: string, to: string): string {
  const show = (iso: string) => new Date(`${iso}T00:00:00`).toLocaleDateString('en-IN', { day: 'numeric', month: 'short' });
  if (from === to) return from === today() ? 'today' : `on ${show(from)}`;
  return `${show(from)} – ${show(to)}`;
}

function describeActivity(log: TransactionLog): { action: string; detail: string } {
  const verb = log.changeType === 'ADD' ? 'Created' : log.changeType === 'EDIT' ? 'Updated' : 'Deleted';
  let detail = log.recordId.slice(0, 8);
  try {
    const data = JSON.parse(log.afterData ?? log.beforeData ?? '{}');
    detail = data.groupName ?? data.username ?? detail;
  } catch {
    // keep fallback detail
  }
  return { action: `${verb} ${log.entityType.toLowerCase()}`, detail };
}

export default function DashboardPage() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const isAdmin = user?.role === 'ADMINISTRATOR';

  const [activity, setActivity] = useState<TransactionLog[]>([]);
  const [showLockNotice, setShowLockNotice] = useState(false);
  const [fromDate, setFromDate] = useState(today);
  const [toDate, setToDate] = useState(today);
  const [summary, setSummary] = useState<DashboardSummary | null>(null);
  const [summaryError, setSummaryError] = useState<string | null>(null);

  useEffect(() => {
    if (!isAdmin) return;
    if (!fromDate || !toDate) return;
    if (toDate < fromDate) {
      setSummaryError('The To date is before the From date.');
      return;
    }
    let cancelled = false;
    setSummaryError(null);
    getDashboardSummary(fromDate, toDate)
      .then((s) => !cancelled && setSummary(s))
      .catch(() => !cancelled && setSummaryError('Could not load the figures for these dates.'));
    return () => {
      cancelled = true;
    };
  }, [isAdmin, fromDate, toDate]);

  useEffect(() => {
    if (!isAdmin) return;
    searchTransactionLogs({})
      .then((logs) => setActivity(logs.slice(0, 6)))
      .catch(() => setActivity([]));
  }, [isAdmin]);

  if (!isAdmin) {
    return (
      <div className="dashboard-page">
        <p>
          Welcome back, <strong>{user?.username}</strong>.
        </p>
        <p>Role: {user?.role}</p>
      </div>
    );
  }

  return (
    <div className="dashboard-page">
      <div className="dashboard-page__range">
        <label className="dashboard-page__date">
          From
          <input type="date" value={fromDate} max={toDate || undefined} onChange={(e) => setFromDate(e.target.value)} />
        </label>
        <label className="dashboard-page__date">
          To
          <input type="date" value={toDate} min={fromDate || undefined} onChange={(e) => setToDate(e.target.value)} />
        </label>
        {(fromDate !== today() || toDate !== today()) && (
          <button type="button" className="dashboard-page__today" onClick={() => { setFromDate(today()); setToDate(today()); }}>
            Today
          </button>
        )}
        {summaryError && <span className="login-form__error">{summaryError}</span>}
      </div>

      <div className="dashboard-page__kpis">
        {(() => {
          const when = rangeLabel(fromDate, toDate);
          const value = (n: number | undefined) => (summary && n !== undefined ? n.toLocaleString('en-IN') : '…');
          const cards = [
            { kicker: 'Digital Typing', value: value(summary?.digitallyTyped), note: `manuscripts digitally typed ${when}` },
            { kicker: 'Batches QC Done', value: value(summary?.qcDone), note: `QC completed ${when}` },
            { kicker: 'Number of Errors Found', value: value(summary?.errorsFound), note: `found by the error checks ${when}` },
            { kicker: 'QC Pending', value: value(summary?.qcPending), note: 'typed, QC not yet done · as of now' },
          ];
          return cards.map((kpi) => (
            <div key={kpi.kicker} className="dashboard-page__kpi">
              <span className="dashboard-page__kpi-kicker">{kpi.kicker}</span>
              <span className="dashboard-page__kpi-value">{kpi.value}</span>
              <span className="dashboard-page__kpi-note">{kpi.note}</span>
            </div>
          ));
        })()}
      </div>

      <div className="dashboard-page__row">
        <div className="dashboard-page__card">
          <h3 className="dashboard-page__card-title">Recent activity</h3>
          <p className="dashboard-page__card-subtext">Every action on the system is logged and searchable.</p>
          {activity.length === 0 ? (
            <p className="group-search-results__empty">No activity recorded yet.</p>
          ) : (
            <table className="group-table">
              <thead>
                <tr>
                  <th>User</th>
                  <th>Action</th>
                  <th>Detail</th>
                  <th>Timestamp</th>
                </tr>
              </thead>
              <tbody>
                {activity.map((log) => {
                  const { action, detail } = describeActivity(log);
                  return (
                    <tr key={log.id}>
                      <td className="dashboard-page__mono">{log.changedByUsername}</td>
                      <td>{action}</td>
                      <td className="dashboard-page__muted">{detail}</td>
                      <td className="dashboard-page__mono dashboard-page__muted">
                        {new Date(log.changedAt).toLocaleString()}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          )}
        </div>

        <div className="dashboard-page__side">
          <div className="dashboard-page__card dashboard-page__quick-actions">
            <h4 className="dashboard-page__card-title dashboard-page__card-title--small">Quick actions</h4>
            <button type="button" className="dashboard-page__action" onClick={() => navigate('/masters')}>
              Manage masters
            </button>
            <button type="button" className="dashboard-page__action" onClick={() => navigate('/reports')}>
              View reports
            </button>
            <button
              type="button"
              className="dashboard-page__action dashboard-page__action--danger"
              onClick={() => setShowLockNotice(true)}
            >
              Lock application
            </button>
          </div>

          <div className="dashboard-page__callout">
            <h4>Sole authority</h4>
            <p>
              Only Administrators can authorize data export or change auto-fixing rules. 2 export requests are
              awaiting your sign-off.
            </p>
          </div>
        </div>
      </div>

      {showLockNotice && (
        <div className="modal-backdrop" onClick={() => setShowLockNotice(false)}>
          <div className="modal" onClick={(e) => e.stopPropagation()}>
            <div className="modal__header">
              <h2>Lock application</h2>
              <button
                type="button"
                className="modal__close"
                onClick={() => setShowLockNotice(false)}
                aria-label="Close"
              >
                ×
              </button>
            </div>
            <p className="modal__hint">System-wide locking isn't available yet — it's planned for a future release.</p>
          </div>
        </div>
      )}
    </div>
  );
}
