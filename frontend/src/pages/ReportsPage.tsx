import { useState } from 'react';
import { useAuth } from '../auth/AuthContext';
import './ReportsPage.css';

// Sample content matching the design handoff — there's no manuscript-processing
// pipeline built yet to source real chart/batch data from.
const BAR_HEIGHTS = [40, 55, 48, 70, 62, 80, 58, 90, 74, 66];

const BATCHES: { id: string; reviewer: string; count: number; status: 'Approved' | 'In review' | 'QC pending' | 'Flagged' }[] = [
  { id: '#2291', reviewer: 'R. Iyer', count: 240, status: 'Approved' },
  { id: '#2292', reviewer: 'N. Das', count: 180, status: 'In review' },
  { id: '#2293', reviewer: '—', count: 96, status: 'QC pending' },
  { id: '#2288', reviewer: 'R. Iyer', count: 310, status: 'Approved' },
  { id: '#2286', reviewer: 'P. Singh', count: 74, status: 'Flagged' },
];

const STATUS_CLASS: Record<string, string> = {
  Approved: 'reports-page__status--approved',
  'In review': 'reports-page__status--review',
  'QC pending': 'reports-page__status--pending',
  Flagged: 'reports-page__status--flagged',
};

export default function ReportsPage() {
  const { user } = useAuth();
  const canExport = user?.role === 'ADMINISTRATOR';
  const [showExportNotice, setShowExportNotice] = useState(false);

  return (
    <div className="reports-page">
      <div className="reports-page__filter-bar">
        <span className="reports-page__filter-label">Date range</span>
        <span className="reports-page__filter-value">Last 30 days</span>
        <span className="reports-page__divider" />
        <span className="reports-page__filter-label">Examination type</span>
        <span className="reports-page__filter-value">All</span>
        {canExport && (
          <button type="button" className="reports-page__export" onClick={() => setShowExportNotice(true)}>
            Export report
          </button>
        )}
      </div>

      <div className="reports-page__charts">
        <div className="reports-page__card">
          <h3 className="reports-page__card-title">Papers processed / day</h3>
          <div className="reports-page__bars">
            {BAR_HEIGHTS.map((height, index) => (
              <div
                key={index}
                className="reports-page__bar"
                style={{ height: `${height}%`, opacity: 0.55 + height / 250 }}
              />
            ))}
          </div>
        </div>

        <div className="reports-page__card reports-page__donut-card">
          <h3 className="reports-page__card-title">QC pass rate</h3>
          <div className="reports-page__donut-row">
            <div className="reports-page__donut" />
            <div className="reports-page__legend">
              <span>
                <span className="reports-page__swatch reports-page__swatch--accent" />
                Passed — 92%
              </span>
              <span>
                <span className="reports-page__swatch reports-page__swatch--border" />
                Flagged — 8%
              </span>
            </div>
          </div>
        </div>
      </div>

      <div className="reports-page__card">
        <h3 className="reports-page__card-title">Batch approval status</h3>
        <table className="group-table">
          <thead>
            <tr>
              <th>Batch</th>
              <th>Reviewer</th>
              <th>Papers</th>
              <th>Status</th>
            </tr>
          </thead>
          <tbody>
            {BATCHES.map((batch) => (
              <tr key={batch.id}>
                <td className="dashboard-page__mono">{batch.id}</td>
                <td>{batch.reviewer}</td>
                <td>{batch.count}</td>
                <td>
                  <span className={`reports-page__status ${STATUS_CLASS[batch.status]}`}>{batch.status}</span>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {showExportNotice && (
        <div className="modal-backdrop" onClick={() => setShowExportNotice(false)}>
          <div className="modal" onClick={(e) => e.stopPropagation()}>
            <div className="modal__header">
              <h2>Export report</h2>
              <button
                type="button"
                className="modal__close"
                onClick={() => setShowExportNotice(false)}
                aria-label="Close"
              >
                ×
              </button>
            </div>
            <p className="modal__hint">Report export isn't available yet — it's planned for a future release.</p>
          </div>
        </div>
      )}
    </div>
  );
}
