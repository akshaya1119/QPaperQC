import axios from 'axios';
import { useEffect, useState, type FormEvent } from 'react';
import {
  createErrorRule,
  listErrorRules,
  updateErrorRule,
  type ErrorRuleMaster,
} from '../api/errorRuleMasters';
import { listSeverities, type SeverityMaster } from '../api/severityMasters';
import { useAuth } from '../auth/AuthContext';
import { SearchIcon } from '../components/icons';
import VersionHistoryModal from '../components/VersionHistoryModal';
import { useEntityVersions } from '../hooks/useEntityVersions';
import { relativeTime } from '../utils/relativeTime';

export default function ErrorRuleMasterPage() {
  const { user } = useAuth();
  const canEdit = user?.role === 'ADMINISTRATOR';

  const [rules, setRules] = useState<ErrorRuleMaster[]>([]);
  const [editingRule, setEditingRule] = useState<ErrorRuleMaster | null>(null);
  const [searchResults, setSearchResults] = useState<ErrorRuleMaster[] | null>(null);
  const [historyRule, setHistoryRule] = useState<ErrorRuleMaster | null>(null);

  const [ruleName, setRuleName] = useState('');
  const [description, setDescription] = useState('');
  const [severityId, setSeverityId] = useState('');
  const [displayOrder, setDisplayOrder] = useState('');
  const [severities, setSeverities] = useState<SeverityMaster[]>([]);

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const { versions, refresh: refreshVersions } = useEntityVersions('Error Rule', canEdit);

  const loadRules = async () => {
    const loaded = await listErrorRules();
    setRules(loaded);
    return loaded;
  };

  useEffect(() => {
    loadRules().then((loaded) => setDisplayOrder(String(nextDisplayOrder(loaded))));
    listSeverities().then(setSeverities).catch(() => setSeverities([]));
  }, []);

  const nextDisplayOrder = (list: ErrorRuleMaster[]) =>
    list.reduce((max, r) => Math.max(max, r.displayOrder), 0) + 1;

  const resetForm = () => {
    setEditingRule(null);
    setRuleName('');
    setDescription('');
    setSeverityId('');
    setDisplayOrder(String(nextDisplayOrder(rules)));
    setError(null);
    setSearchResults(null);
  };

  const startEdit = (rule: ErrorRuleMaster) => {
    setEditingRule(rule);
    setRuleName(rule.ruleName);
    setDescription(rule.description ?? '');
    setSeverityId(rule.severityId ?? '');
    setDisplayOrder(String(rule.displayOrder));
    setError(null);
  };

  const searchByName = () => {
    const query = ruleName.trim().toLowerCase();
    if (!query) {
      setSearchResults([]);
      return;
    }
    setSearchResults(rules.filter((rule) => rule.ruleName.toLowerCase().includes(query)));
  };

  const selectSearchResult = (rule: ErrorRuleMaster) => {
    startEdit(rule);
    setSearchResults(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    try {
      const request = {
        ruleName,
        description,
        severityId: severityId || null,
        displayOrder: Number(displayOrder),
      };
      if (editingRule) {
        await updateErrorRule(editingRule.ruleId, request);
      } else {
        await createErrorRule(request);
      }
      setEditingRule(null);
      setRuleName('');
      setDescription('');
      setSeverityId('');
      setError(null);
      setSearchResults(null);
      const loaded = await loadRules();
      setDisplayOrder(String(nextDisplayOrder(loaded)));
      refreshVersions();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save the rule';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  const editingVersion = editingRule ? versions[editingRule.ruleId] : undefined;
  const listRows = searchResults ?? rules;

  return (
    <div className="group-master-page">
      {canEdit && (
        <div className="group-master-page__row">
          <form className="group-form" onSubmit={handleSubmit}>
            <div className="group-form__header">
              <h2>{editingRule ? 'Edit Error Rule' : 'New Error Rule'}</h2>
              {editingVersion && (
                <span className="group-form__version-badge">
                  v{editingVersion.version} · edited {relativeTime(editingVersion.lastChangedAt)}
                </span>
              )}
            </div>

            <label className="login-form__field">
              <span>Rule Name</span>
              <div className="group-form__search-field">
                <input value={ruleName} onChange={(e) => setRuleName(e.target.value)} required />
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={searchByName}
                  aria-label="Search by rule name"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            <label className="login-form__field">
              <span>Description</span>
              <textarea
                rows={4}
                value={description}
                onChange={(e) => setDescription(e.target.value)}
                placeholder="What this error rule checks for"
              />
            </label>

            <label className="login-form__field">
              <span>Severity</span>
              <select value={severityId} onChange={(e) => setSeverityId(e.target.value)}>
                <option value="">— None —</option>
                {severities.map((s) => (
                  <option key={s.severityId} value={s.severityId}>
                    {s.severityName}
                  </option>
                ))}
              </select>
            </label>

            <label className="login-form__field">
              <span>Ordering</span>
              <input
                type="number"
                min={1}
                value={displayOrder}
                onChange={(e) => setDisplayOrder(e.target.value)}
                required
              />
            </label>

            {error && <p className="login-form__error">{error}</p>}

            <div className="group-form__actions">
              <button type="submit" className="login-form__submit" disabled={submitting}>
                {submitting ? 'Saving…' : editingRule ? 'Update Rule' : 'Create Rule'}
              </button>
              <button type="button" className="login-form__toggle-password" onClick={resetForm}>
                Reset
              </button>
            </div>

            {editingRule && editingVersion && editingVersion.history.length > 1 && (
              <button type="button" className="group-form__history-link" onClick={() => setHistoryRule(editingRule)}>
                View version history →
              </button>
            )}
          </form>

          <div className="group-search-results">
            <div className="group-search-results__header">
              <h2>{searchResults !== null ? 'Search results' : 'Error Rules'}</h2>
              <span className="group-search-results__count">
                {searchResults !== null
                  ? `${searchResults.length} match${searchResults.length === 1 ? '' : 'es'}`
                  : `${rules.length} rule${rules.length === 1 ? '' : 's'} · never deleted, only versioned`}
              </span>
            </div>
            {listRows.length === 0 ? (
              <p className="group-search-results__empty">No matching rules found.</p>
            ) : (
              <table className="group-table">
                <thead>
                  <tr>
                    <th>Order</th>
                    <th>Name</th>
                    <th>Description</th>
                    <th>Severity</th>
                    {canEdit && <th>Version</th>}
                    <th></th>
                  </tr>
                </thead>
                <tbody>
                  {listRows.map((rule) => (
                    <tr key={rule.ruleId} className="group-table__row--clickable" onClick={() => selectSearchResult(rule)}>
                      <td>{rule.displayOrder}</td>
                      <td>{rule.ruleName}</td>
                      <td>{rule.description || '—'}</td>
                      <td>{rule.severityName || '—'}</td>
                      {canEdit && (
                        <td>
                          {versions[rule.ruleId] && <span className="version-pill">v{versions[rule.ruleId].version}</span>}
                        </td>
                      )}
                      <td>
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            selectSearchResult(rule);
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
            <h2>Error Rules</h2>
            <span className="group-search-results__count">{rules.length} rules</span>
          </div>
          <table className="group-table">
            <thead>
              <tr>
                <th>Order</th>
                <th>Name</th>
                <th>Description</th>
                <th>Severity</th>
              </tr>
            </thead>
            <tbody>
              {rules.map((rule) => (
                <tr key={rule.ruleId}>
                  <td>{rule.displayOrder}</td>
                  <td>{rule.ruleName}</td>
                  <td>{rule.description || '—'}</td>
                  <td>{rule.severityName || '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {historyRule && versions[historyRule.ruleId] && (
        <VersionHistoryModal
          title={`Version history — ${historyRule.ruleName}`}
          history={versions[historyRule.ruleId].history}
          onClose={() => setHistoryRule(null)}
        />
      )}
    </div>
  );
}
