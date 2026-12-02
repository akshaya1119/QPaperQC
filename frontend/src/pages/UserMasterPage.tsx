import axios from 'axios';
import { useEffect, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import {
  createUser,
  listUsers,
  resetUserPassword,
  updateUser,
  type TenantUser,
  type UserRole,
} from '../api/users';
import { SearchIcon } from '../components/icons';
import VersionHistoryModal from '../components/VersionHistoryModal';
import { useEntityVersions } from '../hooks/useEntityVersions';
import { relativeTime } from '../utils/relativeTime';

const ROLE_OPTIONS: UserRole[] = ['ADMINISTRATOR', 'OPERATOR', 'REVIEWER', 'MANAGEMENT'];

export default function UserMasterPage() {
  const { user } = useAuth();
  const canEdit = user?.role === 'ADMINISTRATOR';

  const [users, setUsers] = useState<TenantUser[]>([]);
  const [editingUser, setEditingUser] = useState<TenantUser | null>(null);
  const [searchResults, setSearchResults] = useState<TenantUser[] | null>(null);
  const [historyUser, setHistoryUser] = useState<TenantUser | null>(null);

  const [username, setUsername] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [role, setRole] = useState<UserRole>('OPERATOR');
  const [active, setActive] = useState(true);

  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const [resetTarget, setResetTarget] = useState<TenantUser | null>(null);

  const { versions, refresh: refreshVersions } = useEntityVersions('User', canEdit);

  const loadUsers = async () => {
    setUsers(await listUsers());
  };

  useEffect(() => {
    loadUsers();
  }, []);

  const resetForm = () => {
    setEditingUser(null);
    setUsername('');
    setEmail('');
    setPassword('');
    setRole('OPERATOR');
    setActive(true);
    setError(null);
    setSearchResults(null);
  };

  const startEdit = (target: TenantUser) => {
    setEditingUser(target);
    setUsername(target.username);
    setEmail(target.email);
    setPassword('');
    setRole(target.role);
    setActive(target.active);
    setError(null);
  };

  const searchByField = (field: 'username' | 'email') => {
    const query = (field === 'username' ? username : email).trim().toLowerCase();
    if (!query) {
      setSearchResults([]);
      return;
    }
    setSearchResults(users.filter((target) => target[field].toLowerCase().includes(query)));
  };

  const selectSearchResult = (target: TenantUser) => {
    startEdit(target);
    setSearchResults(null);
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSubmitting(true);

    try {
      if (editingUser) {
        await updateUser(editingUser.userId, { username, email, role, active });
      } else {
        await createUser({ username, email, password, role });
      }
      resetForm();
      await loadUsers();
      refreshVersions();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save user';
      setError(message);
    } finally {
      setSubmitting(false);
    }
  };

  const editingVersion = editingUser ? versions[editingUser.userId] : undefined;
  const listRows = searchResults ?? users;

  return (
    <div className="group-master-page">
      {canEdit && (
        <div className="group-master-page__row">
          <form className="group-form" onSubmit={handleSubmit}>
            <div className="group-form__header">
              <h2>{editingUser ? 'Edit User' : 'New User'}</h2>
              {editingVersion && (
                <span className="group-form__version-badge">
                  v{editingVersion.version} · edited {relativeTime(editingVersion.lastChangedAt)}
                </span>
              )}
            </div>

            <label className="login-form__field">
              <span>Username</span>
              <div className="group-form__search-field">
                <input value={username} onChange={(e) => setUsername(e.target.value)} required />
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={() => searchByField('username')}
                  aria-label="Search by username"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            <label className="login-form__field">
              <span>Email</span>
              <div className="group-form__search-field">
                <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required />
                <button
                  type="button"
                  className="group-form__search-button"
                  onClick={() => searchByField('email')}
                  aria-label="Search by email"
                >
                  <SearchIcon className="group-form__search-icon" />
                </button>
              </div>
            </label>

            {!editingUser && (
              <label className="login-form__field">
                <span>Password</span>
                <input
                  type="password"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  minLength={8}
                  required
                />
              </label>
            )}

            <label className="login-form__field">
              <span>Role</span>
              <select value={role} onChange={(e) => setRole(e.target.value as UserRole)}>
                {ROLE_OPTIONS.map((option) => (
                  <option key={option} value={option}>
                    {option}
                  </option>
                ))}
              </select>
            </label>

            {editingUser && (
              <label className="login-form__field login-form__field--checkbox">
                <input type="checkbox" checked={active} onChange={(e) => setActive(e.target.checked)} />
                <span>Active</span>
              </label>
            )}

            {error && <p className="login-form__error">{error}</p>}

            <div className="group-form__actions">
              <button type="submit" className="login-form__submit" disabled={submitting}>
                {submitting ? 'Saving…' : editingUser ? 'Update User' : 'Create User'}
              </button>
              <button type="button" className="login-form__toggle-password" onClick={resetForm}>
                Reset
              </button>
            </div>

            {editingUser && editingVersion && editingVersion.history.length > 1 && (
              <button type="button" className="group-form__history-link" onClick={() => setHistoryUser(editingUser)}>
                View version history →
              </button>
            )}
          </form>

          <div className="group-search-results">
            <div className="group-search-results__header">
              <h2>{searchResults !== null ? 'Search results' : 'Users'}</h2>
              <span className="group-search-results__count">
                {searchResults !== null
                  ? `${searchResults.length} match${searchResults.length === 1 ? '' : 'es'}`
                  : `${users.length} users · never deleted, only versioned`}
              </span>
            </div>
            {listRows.length === 0 ? (
              <p className="group-search-results__empty">No matching users found.</p>
            ) : (
              <table className="group-table">
                <thead>
                  <tr>
                    <th>Username</th>
                    <th>Email</th>
                    <th>Role</th>
                    <th>Status</th>
                    {canEdit && <th>Version</th>}
                    <th></th>
                  </tr>
                </thead>
                <tbody>
                  {listRows.map((target) => (
                    <tr
                      key={target.userId}
                      className="group-table__row--clickable"
                      onClick={() => selectSearchResult(target)}
                    >
                      <td>{target.username}</td>
                      <td>{target.email}</td>
                      <td>{target.role}</td>
                      <td>{target.active ? 'Active' : 'Inactive'}</td>
                      {canEdit && (
                        <td>
                          {versions[target.userId] && <span className="version-pill">v{versions[target.userId].version}</span>}
                        </td>
                      )}
                      <td>
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            setResetTarget(target);
                          }}
                        >
                          Reset Password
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
            <h2>Users</h2>
            <span className="group-search-results__count">{users.length} users</span>
          </div>
          <table className="group-table">
            <thead>
              <tr>
                <th>Username</th>
                <th>Email</th>
                <th>Role</th>
                <th>Status</th>
              </tr>
            </thead>
            <tbody>
              {users.map((target) => (
                <tr key={target.userId}>
                  <td>{target.username}</td>
                  <td>{target.email}</td>
                  <td>{target.role}</td>
                  <td>{target.active ? 'Active' : 'Inactive'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {resetTarget && <ResetPasswordModal target={resetTarget} onClose={() => setResetTarget(null)} />}

      {historyUser && versions[historyUser.userId] && (
        <VersionHistoryModal
          title={`Version history — ${historyUser.username}`}
          history={versions[historyUser.userId].history}
          onClose={() => setHistoryUser(null)}
        />
      )}
    </div>
  );
}

function ResetPasswordModal({ target, onClose }: { target: TenantUser; onClose: () => void }) {
  const [defaultPassword, setDefaultPassword] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const handleReset = async () => {
    setError(null);
    setSubmitting(true);
    try {
      const value = await resetUserPassword(target.userId);
      setDefaultPassword(value);
    } catch {
      setError('Could not reset password');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal__header">
          <h2>Reset password</h2>
          <button type="button" className="modal__close" onClick={onClose} aria-label="Close">
            ×
          </button>
        </div>

        {defaultPassword ? (
          <div className="modal__section">
            <p className="modal__success">
              Password for <strong>{target.username}</strong> has been reset. Share this with the user:
            </p>
            <p>
              <code>{defaultPassword}</code>
            </p>
          </div>
        ) : (
          <div className="modal__section">
            <p>
              Reset <strong>{target.username}</strong>'s password to the default password? They will need to sign in
              with it and can then use Forgot Password to set their own.
            </p>
            {error && <p className="login-form__error">{error}</p>}
            <button type="button" className="login-form__submit" onClick={handleReset} disabled={submitting}>
              {submitting ? 'Resetting…' : 'Reset to default password'}
            </button>
          </div>
        )}
      </div>
    </div>
  );
}
