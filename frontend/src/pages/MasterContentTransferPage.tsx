import axios from 'axios';
import { useEffect, useState } from 'react';
import { getEligibleManuscripts, type EligibleManuscript } from '../api/manuscriptQc';
import {
  getLatestMasterContentBatch,
  transferMasterContent,
  type MasterContentBatch,
} from '../api/masterContent';
import Pager from '../components/Pager';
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
  const [page, setPage] = useState(0); // 0-based
  const [pageSize, setPageSize] = useState(25);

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
      setPage(0);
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

  const totalElements = filteredManuscripts.length;
  const totalPages = totalElements === 0 ? 0 : Math.ceil(totalElements / pageSize);
  const currentPage = totalPages === 0 ? 0 : Math.min(page, totalPages - 1);
  const pagedManuscripts = filteredManuscripts.slice(currentPage * pageSize, currentPage * pageSize + pageSize);

  const goToPage = (pageIndex: number) => {
    const clamped = Math.min(Math.max(0, pageIndex), Math.max(0, totalPages - 1));
    setPage(clamped);
  };

  const pager = (
    <Pager
      page={currentPage}
      pageSize={pageSize}
      totalElements={totalElements}
      totalPages={totalPages}
      shown={pagedManuscripts.length}
      disabled={listLoading}
      onPageChange={goToPage}
      onPageSizeChange={(size) => {
        setPageSize(size);
        setPage(0);
      }}
    />
  );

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
          onChange={(e) => {
            setSearch(e.target.value);
            setPage(0);
          }}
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
            <>
              {pager}
              <table className="group-table master-content-transfer-page__list-table">
                <thead>
                  <tr>
                    <th>S.N.</th>
                    <th>Group</th>
                    <th>Code</th>
                    <th>Manuscript Name</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {pagedManuscripts.map((m, index) => (
                    <tr key={m.transactionId} className="group-table__row--clickable" onClick={() => openManuscript(m)}>
                      <td>{currentPage * pageSize + index + 1}</td>
                      <td>{m.groupName ?? '—'}</td>
                      <td>{m.code}</td>
                      <td>{m.manuscriptName}</td>
                      <td>
                        <button
                          type="button"
                          className="master-content-transfer-page__action-icon-btn"
                          title="Open"
                          aria-label="Open"
                          onClick={(e) => { e.stopPropagation(); openManuscript(m); }}
                        >
                          <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                            <path d="M1 12s4-7 11-7 11 7 11 7-4 7-11 7-11-7-11-7z" />
                            <circle cx="12" cy="12" r="3" />
                          </svg>
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              {pager}
            </>
          )}
        </div>
      )}
    </div>
  );
}
