import { useEffect, useState } from 'react';
import axios from 'axios';
import { useAuth } from '../auth/AuthContext';
import {
  deleteManuscript,
  downloadExtractionExcel,
  getManuscriptDeletionEnabled,
  getExtractionResult,
  type ExtractionResult,
  type ManuscriptProcessingTransaction,
} from '../api/manuscriptProcessing';
import { CollapseIcon, ExpandIcon } from './icons';
import QuestionsTable from './QuestionsTable';

interface Props {
  transaction: ManuscriptProcessingTransaction;
  onClose: () => void;
  /** Called after the manuscript has been permanently deleted, so the list can drop it. */
  onDeleted?: (transactionId: string) => void;
}

export default function ManuscriptLogDetailModal({ transaction, onClose, onDeleted }: Props) {
  const { user } = useAuth();
  const [extraction, setExtraction] = useState<ExtractionResult | null>(null);
  const [viewLoading, setViewLoading] = useState(false);
  const [viewError, setViewError] = useState<string | null>(null);
  const [downloading, setDownloading] = useState(false);
  const [maximized, setMaximized] = useState(false);

  // Permanent delete: Administrators only, and only on a system where it is switched on.
  const [canDelete, setCanDelete] = useState(false);
  const [confirmingDelete, setConfirmingDelete] = useState(false);
  const [deletePassword, setDeletePassword] = useState('');
  const [deleting, setDeleting] = useState(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);

  useEffect(() => {
    if (user?.role !== 'ADMINISTRATOR') return;
    let active = true;
    getManuscriptDeletionEnabled().then((enabled) => {
      if (active) setCanDelete(enabled);
    });
    return () => {
      active = false;
    };
  }, [user?.role]);

  const handleDelete = async () => {
    setDeleteError(null);
    setDeleting(true);
    try {
      await deleteManuscript(transaction.transactionId, deletePassword);
      onDeleted?.(transaction.transactionId);
      onClose();
    } catch (err) {
      setDeleteError(
        (axios.isAxiosError(err) && err.response?.data?.error) || 'Could not delete the manuscript',
      );
    } finally {
      setDeleting(false);
    }
  };

  const handleView = async () => {
    setViewError(null);
    setViewLoading(true);
    try {
      setExtraction(await getExtractionResult(transaction.transactionId));
    } catch {
      setViewError('Could not load the extracted questions');
    } finally {
      setViewLoading(false);
    }
  };

  const handleDownload = async () => {
    setViewError(null);
    setDownloading(true);
    try {
      await downloadExtractionExcel(transaction.transactionId);
    } catch {
      setViewError('Could not download the Excel file');
    } finally {
      setDownloading(false);
    }
  };

  const fields = [transaction.field1, transaction.field2, transaction.field3, transaction.field4, transaction.field5];

  const sizeClass = maximized
    ? 'manuscript-log-detail-modal--maximized'
    : extraction
      ? 'manuscript-log-detail-modal--wide'
      : '';

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className={`modal manuscript-log-detail-modal ${sizeClass}`} onClick={(e) => e.stopPropagation()}>
        <div className="modal__header">
          <h2>{transaction.transactionId}</h2>
          <div className="modal__header-actions">
            <button
              type="button"
              className="modal__close"
              onClick={() => setMaximized((m) => !m)}
              aria-label={maximized ? 'Restore' : 'Maximize'}
              title={maximized ? 'Restore' : 'Maximize'}
            >
              {maximized ? <CollapseIcon className="modal__header-icon" /> : <ExpandIcon className="modal__header-icon" />}
            </button>
            <button type="button" className="modal__close" onClick={onClose} aria-label="Close">
              ×
            </button>
          </div>
        </div>

        <div className="modal__section">
          {transaction.status === 'FAILED' && transaction.failureReason && (
            <p className="login-form__error">{transaction.failureReason}</p>
          )}

          <dl className="manuscript-log-detail-modal__summary">
            <div>
              <dt>Program</dt>
              <dd>{transaction.programName ?? '—'}</dd>
            </div>
            <div>
              <dt>Subject</dt>
              <dd>{transaction.subjectName}</dd>
            </div>
            <div>
              <dt>Code</dt>
              <dd>{transaction.code}</dd>
            </div>
            <div>
              <dt>Processing date</dt>
              <dd>{transaction.processingDate}</dd>
            </div>
            <div>
              <dt>Language</dt>
              <dd>{transaction.language}</dd>
            </div>
            <div>
              <dt>File</dt>
              <dd>{transaction.originalFileName}</dd>
            </div>
            <div>
              <dt>Status</dt>
              <dd>{transaction.status}</dd>
            </div>
            <div>
              <dt>Priority</dt>
              <dd>{transaction.priority}</dd>
            </div>
            <div>
              <dt>Received by</dt>
              <dd>{transaction.uploadedBy}</dd>
            </div>
            <div>
              <dt>Received at</dt>
              <dd>{new Date(transaction.createdAt).toLocaleString()}</dd>
            </div>
            {transaction.prioritizedBy && (
              <div>
                <dt>Prioritized by</dt>
                <dd>
                  {transaction.prioritizedBy}
                  {transaction.prioritizedAt && ` at ${new Date(transaction.prioritizedAt).toLocaleString()}`}
                </dd>
              </div>
            )}
            {transaction.processingStartedBy && (
              <div>
                <dt>Processing started by</dt>
                <dd>
                  {transaction.processingStartedBy}
                  {transaction.processingStartedAt &&
                    ` at ${new Date(transaction.processingStartedAt).toLocaleString()}`}
                </dd>
              </div>
            )}
            {fields.some((f) => f) &&
              fields.map(
                (value, i) =>
                  value && (
                    <div key={i}>
                      <dt>Field {i + 1}</dt>
                      <dd>{value}</dd>
                    </div>
                  ),
              )}
          </dl>

          {transaction.status === 'PROCESSED' && (
            <div className="group-form__actions manuscript-log-detail-modal__actions">
              <button type="button" className="login-form__submit" onClick={handleView} disabled={viewLoading}>
                {viewLoading ? 'Loading…' : 'View'}
              </button>
              <button
                type="button"
                className="login-form__toggle-password"
                onClick={handleDownload}
                disabled={downloading}
              >
                {downloading ? 'Downloading…' : 'Download'}
              </button>
            </div>
          )}

          {viewError && <p className="login-form__error">{viewError}</p>}

          {canDelete && !confirmingDelete && (
            <div className="group-form__actions manuscript-log-detail-modal__actions">
              <button type="button" className="login-form__toggle-password" onClick={() => setConfirmingDelete(true)}>
                Delete manuscript…
              </button>
            </div>
          )}

          {canDelete && confirmingDelete && (
            <div className="manuscript-log-detail-modal__delete">
              <p className="login-form__error">
                This permanently deletes {transaction.transactionId} and all its data: extracted and transferred
                questions, QC results, jumbling runs and exports, IDML imports, AI usage records, its history and its
                files. This cannot be undone.
              </p>
              <label className="login-form__field">
                <span>Deletion password</span>
                <input
                  type="password"
                  value={deletePassword}
                  onChange={(e) => setDeletePassword(e.target.value)}
                  autoComplete="off"
                  autoFocus
                />
              </label>
              {deleteError && <p className="login-form__error">{deleteError}</p>}
              <div className="group-form__actions">
                <button
                  type="button"
                  className="login-form__submit"
                  onClick={handleDelete}
                  disabled={deleting || deletePassword === ''}
                >
                  {deleting ? 'Deleting…' : 'Delete permanently'}
                </button>
                <button
                  type="button"
                  className="login-form__toggle-password"
                  onClick={() => {
                    setConfirmingDelete(false);
                    setDeletePassword('');
                    setDeleteError(null);
                  }}
                  disabled={deleting}
                >
                  Cancel
                </button>
              </div>
            </div>
          )}

          {extraction && (
            <div className="manuscript-log-detail-modal__questions">
              <h3>
                {extraction.questionCount} question{extraction.questionCount === 1 ? '' : 's'} extracted
              </h3>
              <div className="manuscript-log-detail-modal__table-scroll">
                <QuestionsTable questions={extraction.questions} groups={extraction.groups} transactionId={transaction.transactionId} />
              </div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
