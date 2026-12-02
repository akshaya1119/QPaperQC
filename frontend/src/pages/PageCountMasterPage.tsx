import axios from 'axios';
import { useEffect, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import {
  createPageCount,
  listPageCounts,
  updatePageCount,
  type PageCountMaster,
  compactPagePattern,
  expandPagePattern,
} from '../api/pageCountMasters';
import { SearchIcon } from '../components/icons';
import VersionHistoryModal from '../components/VersionHistoryModal';
import { useEntityVersions } from '../hooks/useEntityVersions';
import { relativeTime } from '../utils/relativeTime';

// Same closed set as Paper Config Master — widen both together if more paper types are added.
const PAPER_TYPE_OPTIONS: { value: string; label: string }[] = [
  { value: 'SINGLE', label: 'Single' },
  { value: 'BILINGUAL', label: 'Bilingual' },
];

function paperTypeLabel(value: string): string {
  return PAPER_TYPE_OPTIONS.find((o) => o.value === value)?.label ?? value;
}

/**
 * Expected page count for a (Number of Questions, Paper Type) combination — the fixed page-count
 * budget the Export-to-InDesign/jumbling pipeline will read. Exact-match catalog, same shape as
 * Paper Config Master, just a different key.
 */
export default function PageCountMasterPage() {
  const { user } = useAuth();
  const canEdit = user?.role === 'ADMINISTRATOR';

  const [pageCounts, setPageCounts] = useState<PageCountMaster[]>([]);
  const [editingPageCount, setEditingPageCount] = useState<PageCountMaster | null>(null);
  const [searchResults, setSearchResults] = useState<PageCountMaster[] | null>(null);
  const [historyPageCount, setHistoryPageCount] = useState<PageCountMaster | null>(null);

  const [numberOfQuestions, setNumberOfQuestions] = useState('');
  const [paperType, setPaperType] = useState(PAPER_TYPE_OPTIONS[0].value);
  const [expectedPages, setExpectedPages] = useState('');
  const [questionsPerPage, setQuestionsPerPage] = useState('');
  const [templateFilePathOneRow, setTemplateFilePathOneRow] = useState('');
  const [templateFilePathTwoRow, setTemplateFilePathTwoRow] = useState('');
  const [pagePattern, setPagePattern] = useState('');

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const { versions, refresh: refreshVersions } = useEntityVersions('PageCount', canEdit);

  const loadPageCounts = async () => {
    setPageCounts(await listPageCounts());
  };

  useEffect(() => {
    loadPageCounts();
  }, []);

  const resetForm = () => {
    setEditingPageCount(null);
    setNumberOfQuestions('');
    setPaperType(PAPER_TYPE_OPTIONS[0].value);
    setExpectedPages('');
    setQuestionsPerPage('');
    setTemplateFilePathOneRow('');
    setTemplateFilePathTwoRow('');
    setPagePattern('');
    setError(null);
    setSearchResults(null);
  };

  const startEdit = (pageCount: PageCountMaster) => {
    setEditingPageCount(pageCount);
    setNumberOfQuestions(String(pageCount.numberOfQuestions));
    setPaperType(pageCount.paperType);
    setExpectedPages(String(pageCount.expectedPages));
    setQuestionsPerPage(pageCount.questionsPerPage != null ? String(pageCount.questionsPerPage) : '');
    setTemplateFilePathOneRow(pageCount.templateFilePathOneRow ?? '');
    setTemplateFilePathTwoRow(pageCount.templateFilePathTwoRow ?? '');
    setPagePattern(compactPagePattern(pageCount.pagePattern));
    setError(null);
  };

  const searchByQuestions = () => {
    const query = numberOfQuestions.trim();
    if (!query) {
      setSearchResults([]);
      return;
    }
    setSearchResults(pageCounts.filter((p) => String(p.numberOfQuestions).includes(query)));
  };

  const selectSearchResult = (pageCount: PageCountMaster) => {
    startEdit(pageCount);
    setSearchResults(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    const request = {
      numberOfQuestions: Number(numberOfQuestions),
      paperType,
      expectedPages: Number(expectedPages),
      questionsPerPage: questionsPerPage.trim() ? Number(questionsPerPage) : undefined,
      templateFilePathOneRow: templateFilePathOneRow.trim() || undefined,
      templateFilePathTwoRow: templateFilePathTwoRow.trim() || undefined,
      pagePattern: pagePattern.trim() || undefined,
    };

    try {
      if (editingPageCount) {
        await updatePageCount(editingPageCount.id, request);
      } else {
        await createPageCount(request);
      }
      resetForm();
      await loadPageCounts();
      refreshVersions();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save page count';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  const editingVersion = editingPageCount ? versions[editingPageCount.id] : undefined;
  const listRows = searchResults ?? pageCounts;

  return (
    <div className="group-master-page">
      {canEdit && (
        <div className="group-master-page__row">
          <form className="group-form" onSubmit={handleSubmit}>
            <div className="group-form__header">
              <h2>{editingPageCount ? 'Edit Page Count' : 'New Page Count'}</h2>
              {editingVersion && (
                <span className="group-form__version-badge">
                  v{editingVersion.version} · edited {relativeTime(editingVersion.lastChangedAt)}
                </span>
              )}
            </div>

            <label className="login-form__field">
              <span>Number of Questions</span>
              <div className="group-form__search-field">
                <input
                  type="number"
                  min={1}
                  value={numberOfQuestions}
                  onChange={(e) => setNumberOfQuestions(e.target.value)}
                  required
                />
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={searchByQuestions}
                  aria-label="Search by number of questions"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            <label className="login-form__field">
              <span>Paper Type</span>
              <select value={paperType} onChange={(e) => setPaperType(e.target.value)}>
                {PAPER_TYPE_OPTIONS.map((option) => (
                  <option key={option.value} value={option.value}>
                    {option.label}
                  </option>
                ))}
              </select>
            </label>

            <label className="login-form__field">
              <span>Expected Number of Pages</span>
              <input
                type="number"
                min={1}
                value={expectedPages}
                onChange={(e) => setExpectedPages(e.target.value)}
                required
              />
            </label>

            <label className="login-form__field">
              <span>Questions Per Page</span>
              <input
                type="number"
                min={1}
                value={questionsPerPage}
                onChange={(e) => setQuestionsPerPage(e.target.value)}
              />
            </label>

            <label className="login-form__field">
              <span>Questions on each page (optional) — e.g. 4,4,4,3 or 15x4, 5x3</span>
              <input
                type="text"
                value={pagePattern}
                onChange={(e) => setPagePattern(e.target.value)}
                placeholder="15x4, 5x3"
              />
              {pagePattern.trim() && (() => {
                const pages = expandPagePattern(pagePattern);
                if (!pages) return <small className="login-form__error">Use numbers separated by commas, e.g. 4,4,4,3 — or 15x4 for fifteen pages of 4.</small>;
                const total = pages.reduce((a, b) => a + b, 0);
                const wrongTotal = numberOfQuestions.trim() !== '' && total !== Number(numberOfQuestions);
                const tooManyPages = expectedPages.trim() !== '' && pages.length > Number(expectedPages);
                const zero = pages.some((x) => x < 1);
                return (
                  <small className={wrongTotal || tooManyPages || zero ? 'login-form__error' : undefined}>
                    {pages.length} content page(s), {total} question(s)
                    {wrongTotal ? ` — must add up to ${numberOfQuestions}` : ''}
                    {tooManyPages ? ` — more pages than Expected Pages (${expectedPages})` : ''}
                    {zero ? ' — every page needs at least 1 question' : ''}
                    . The export lays the pages out exactly so; leave empty to fill pages by question height.
                  </small>
                );
              })()}
            </label>

            <label className="login-form__field">
              <span>Template File Path (One Row)</span>
              <input
                type="text"
                value={templateFilePathOneRow}
                onChange={(e) => setTemplateFilePathOneRow(e.target.value)}
                placeholder="IdmlTemplates/75Q-Single/75Q-Single.idml"
              />
            </label>

            <label className="login-form__field">
              <span>Template File Path (Two Row)</span>
              <input
                type="text"
                value={templateFilePathTwoRow}
                onChange={(e) => setTemplateFilePathTwoRow(e.target.value)}
                placeholder="IdmlTemplates/75Q-Bilingual-TwoRow/75Q-Bilingual-TwoRow.idml"
              />
            </label>

            {error && <p className="login-form__error">{error}</p>}

            <div className="group-form__actions">
              <button type="submit" className="login-form__submit" disabled={submitting}>
                {submitting ? 'Saving…' : editingPageCount ? 'Update Page Count' : 'Create Page Count'}
              </button>
              <button type="button" className="login-form__toggle-password" onClick={resetForm}>
                Reset
              </button>
            </div>

            {editingPageCount && editingVersion && editingVersion.history.length > 1 && (
              <button
                type="button"
                className="group-form__history-link"
                onClick={() => setHistoryPageCount(editingPageCount)}
              >
                View version history →
              </button>
            )}
          </form>

          <div className="group-search-results">
            <div className="group-search-results__header">
              <h2>{searchResults !== null ? 'Search results' : 'Page Counts'}</h2>
              <span className="group-search-results__count">
                {searchResults !== null
                  ? `${searchResults.length} match${searchResults.length === 1 ? '' : 'es'}`
                  : `${pageCounts.length} page count${pageCounts.length === 1 ? '' : 's'} · never deleted, only versioned`}
              </span>
            </div>
            {listRows.length === 0 ? (
              <p className="group-search-results__empty">No matching page counts found.</p>
            ) : (
              <table className="group-table">
                <thead>
                  <tr>
                    <th># Questions</th>
                    <th>Paper Type</th>
                    <th>Expected Pages</th>
                    <th>Questions/Page</th>
                    <th>Questions on each page</th>
                    <th>Template (One Row)</th>
                    <th>Template (Two Row)</th>
                    {canEdit && <th>Version</th>}
                    <th></th>
                  </tr>
                </thead>
                <tbody>
                  {listRows.map((pageCount) => (
                    <tr
                      key={pageCount.id}
                      className="group-table__row--clickable"
                      onClick={() => selectSearchResult(pageCount)}
                    >
                      <td>{pageCount.numberOfQuestions}</td>
                      <td>{paperTypeLabel(pageCount.paperType)}</td>
                      <td>{pageCount.expectedPages}</td>
                      <td>{pageCount.questionsPerPage ?? '—'}</td>
                      <td>{compactPagePattern(pageCount.pagePattern) || '—'}</td>
                      <td>{pageCount.templateFilePathOneRow || '—'}</td>
                      <td>{pageCount.templateFilePathTwoRow || '—'}</td>
                      {canEdit && (
                        <td>
                          {versions[pageCount.id] && (
                            <span className="version-pill">v{versions[pageCount.id].version}</span>
                          )}
                        </td>
                      )}
                      <td>
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            selectSearchResult(pageCount);
                          }}
                        >
                          Edit
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </div>
        </div>
      )}

      {!canEdit && (
        <div className="group-search-results">
          <div className="group-search-results__header">
            <h2>Page Counts</h2>
            <span className="group-search-results__count">{pageCounts.length} page counts</span>
          </div>
          <table className="group-table">
            <thead>
              <tr>
                <th># Questions</th>
                <th>Paper Type</th>
                <th>Expected Pages</th>
                <th>Questions/Page</th>
                <th>Questions on each page</th>
                <th>Template (One Row)</th>
                <th>Template (Two Row)</th>
              </tr>
            </thead>
            <tbody>
              {pageCounts.map((pageCount) => (
                <tr key={pageCount.id}>
                  <td>{pageCount.numberOfQuestions}</td>
                  <td>{paperTypeLabel(pageCount.paperType)}</td>
                  <td>{pageCount.expectedPages}</td>
                  <td>{pageCount.questionsPerPage ?? '—'}</td>
                  <td>{compactPagePattern(pageCount.pagePattern) || '—'}</td>
                  <td>{pageCount.templateFilePathOneRow || '—'}</td>
                  <td>{pageCount.templateFilePathTwoRow || '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {historyPageCount && versions[historyPageCount.id] && (
        <VersionHistoryModal
          title={`Version history — ${historyPageCount.numberOfQuestions} questions / ${paperTypeLabel(historyPageCount.paperType)}`}
          history={versions[historyPageCount.id].history}
          onClose={() => setHistoryPageCount(null)}
        />
      )}
    </div>
  );
}
