import axios from 'axios';
import { useEffect, useState } from 'react';
import { getEligibleManuscripts, type EligibleManuscript } from '../api/manuscriptQc';
import {
  getLatestMasterContentBatch,
  transferMasterContent,
  type MasterContentBatch,
} from '../api/masterContent';
import './MasterContentTransferPage.css';

/**
 * First slice of the InDesign/Jumbling pipeline — see the "Master Content bridge table" plan.
 * Deliberately minimal: pick a manuscript, see whether it's already been transferred, click
 * Transfer Data. No correction UI here — that's the (separate, not-yet-built) QC review screen's
 * job; this screen exists so the export/jumbling pipeline has real data to build against without
 * waiting for that screen to be designed.
 */
export default function MasterContentTransferPage() {
  const [manuscripts, setManuscripts] = useState<EligibleManuscript[] | null>(null);
  const [listError, setListError] = useState<string | null>(null);
  const [listLoading, setListLoading] = useState(false);
  const [search, setSearch] = useState('');

  const [active, setActive] = useState<EligibleManuscript | null>(null);
  const [latestBatch, setLatestBatch] = useState<MasterContentBatch | null>(null);
  const [statusLoading, setStatusLoading] = useState(false);

  const [transferring, setTransferring] = useState(false);
  const [transferError, setTransferError] = useState<string | null>(null);

  const loadManuscripts = async () => {
    setListError(null);
    setListLoading(true);
    try {
      setManuscripts(await getEligibleManuscripts());
    } catch {
      setListError('Could not load manuscripts');
    } finally {
      setListLoading(false);
    }
  };

  useEffect(() => {
    loadManuscripts();
  }, []);

  const filteredManuscripts = (manuscripts ?? []).filter((m) => {
    const query = search.trim().toLowerCase();
    if (!query) return true;
    return (
      (m.groupName ?? '').toLowerCase().includes(query) ||
      m.code.toLowerCase().includes(query) ||
      m.manuscriptName.toLowerCase().includes(query)
    );
  });

  const openManuscript = async (manuscript: EligibleManuscript) => {
    setActive(manuscript);
    setTransferError(null);
    setLatestBatch(null);
    setStatusLoading(true);
    try {
      setLatestBatch(await getLatestMasterContentBatch(manuscript.transactionId));
    } finally {
      setStatusLoading(false);
    }
  };

  const backToList = () => {
    setActive(null);
    setLatestBatch(null);
    setTransferError(null);
    loadManuscripts();
  };

  const handleTransfer = async () => {
    if (!active) return;
    setTransferError(null);
    setTransferring(true);
    try {
      const batch = await transferMasterContent(active.transactionId);
      setLatestBatch(batch);
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not transfer data';
      setTransferError(message);
    } finally {
      setTransferring(false);
    }
  };

  if (active) {
    return (
      <div className="master-content-transfer-page">
        <button type="button" className="login-form__toggle-password" onClick={backToList}>
          ← Back to list
        </button>

        <div className="master-content-transfer-page__header">
          <h2>{active.manuscriptName}</h2>
          <p className="master-content-transfer-page__meta">
            {active.groupName ?? '—'} · {active.code}
          </p>
        </div>

        {statusLoading ? (
          <p className="group-search-results__empty">Checking transfer status…</p>
        ) : latestBatch ? (
          <div className="master-content-transfer-page__status master-content-transfer-page__status--done">
            <p>
              <strong>{latestBatch.questionCount}</strong> question(s) transferred on{' '}
              {new Date(latestBatch.transferredAt).toLocaleString()} by {latestBatch.transferredBy}
            </p>
            <p className="master-content-transfer-page__meta">
              Program: {latestBatch.programName ?? '—'} · Paper Config: {latestBatch.paperConfigCode ?? '—'}
            </p>
          </div>
        ) : (
          <p className="master-content-transfer-page__status">Not yet transferred.</p>
        )}

        {transferError && <p className="login-form__error">{transferError}</p>}

        <button
          type="button"
          className="login-form__submit"
          onClick={handleTransfer}
          disabled={transferring}
        >
          {transferring ? 'Transferring…' : latestBatch ? 'Transfer Data Again' : 'Transfer Data'}
        </button>
      </div>
    );
  }

  return (
    <div className="master-content-transfer-page">
      <div className="master-content-transfer-page__toolbar">
        <input
          className="master-content-transfer-page__search"
          placeholder="Search by group, code, or manuscript name"
          value={search}
          onChange={(e) => setSearch(e.target.value)}
        />
        <button type="button" className="login-form__toggle-password" onClick={loadManuscripts} disabled={listLoading}>
          {listLoading ? 'Refreshing…' : 'Refresh'}
        </button>
      </div>

      {listError && <p className="login-form__error">{listError}</p>}

      {manuscripts && (
        <div className="master-content-transfer-page__results">
          {filteredManuscripts.length === 0 ? (
            <p className="group-search-results__empty">No manuscripts are ready for transfer yet.</p>
          ) : (
            <table className="group-table">
              <thead>
                <tr>
                  <th>Group</th>
                  <th>Code</th>
                  <th>Manuscript Name</th>
                  <th></th>
                </tr>
              </thead>
              <tbody>
                {filteredManuscripts.map((m) => (
                  <tr key={m.transactionId} className="group-table__row--clickable" onClick={() => openManuscript(m)}>
                    <td>{m.groupName ?? '—'}</td>
                    <td>{m.code}</td>
                    <td>{m.manuscriptName}</td>
                    <td>
                      <button type="button" onClick={(e) => { e.stopPropagation(); openManuscript(m); }}>
                        Open
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      )}
    </div>
  );
}
