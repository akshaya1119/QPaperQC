import axios from 'axios';
import { useEffect, useState } from 'react';
import { generateApiKey, listApiKeys, type ApiKey } from '../api/apiKeys';
import { useAuth } from '../auth/AuthContext';
import ChangePasswordModal from '../components/ChangePasswordModal';
import { IDLE_TIMEOUT_SECONDS } from '../hooks/useIdleTimer';
import { useTheme, type ThemeMode } from '../theme/ThemeContext';
import './SettingsPage.css';

const MODES: { mode: ThemeMode; label: string; swatch: string }[] = [
  { mode: 'DAY', label: 'Day', swatch: 'settings-page__swatch--day' },
  { mode: 'DUSK', label: 'Dusk', swatch: 'settings-page__swatch--dusk' },
  { mode: 'NIGHT', label: 'Night', swatch: 'settings-page__swatch--night' },
];

export default function SettingsPage() {
  const { user } = useAuth();
  const { theme, setTheme } = useTheme();
  const [showChangePassword, setShowChangePassword] = useState(false);

  const idleMinutes = Math.round(IDLE_TIMEOUT_SECONDS / 60);
  const isAdministrator = user?.role === 'ADMINISTRATOR';

  const [apiKeys, setApiKeys] = useState<ApiKey[] | null>(null);
  const [apiKeysError, setApiKeysError] = useState<string | null>(null);
  const [newKeyLabel, setNewKeyLabel] = useState('');
  const [generating, setGenerating] = useState(false);
  const [revealedKey, setRevealedKey] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);

  const loadApiKeys = async () => {
    setApiKeysError(null);
    try {
      setApiKeys(await listApiKeys());
    } catch {
      setApiKeysError('Could not load API keys');
    }
  };

  useEffect(() => {
    if (isAdministrator) loadApiKeys();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isAdministrator]);

  const handleGenerate = async () => {
    setApiKeysError(null);
    setGenerating(true);
    setCopied(false);
    try {
      const result = await generateApiKey(newKeyLabel.trim());
      setRevealedKey(result.apiKey);
      setNewKeyLabel('');
      await loadApiKeys();
    } catch (err) {
      const message =
        axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not generate a key';
      setApiKeysError(message);
    } finally {
      setGenerating(false);
    }
  };

  const handleCopy = async () => {
    if (!revealedKey) return;
    try {
      await navigator.clipboard.writeText(revealedKey);
      setCopied(true);
    } catch {
      setApiKeysError('Could not copy automatically — select and copy the key manually.');
    }
  };

  return (
    <div className={isAdministrator ? 'settings-page settings-page--with-keys' : 'settings-page'}>
      <div className="settings-page__col">
        <div className="settings-page__card">
          <h3 className="settings-page__card-title">Appearance</h3>
          <p className="settings-page__card-subtext">
            Choose Day, Dusk or Night. Your preference is saved to your account and applied on every login.
          </p>
          <div className="settings-page__modes">
            {MODES.map(({ mode, label, swatch }) => (
              <button
                key={mode}
                type="button"
                className={
                  mode === theme ? 'settings-page__mode settings-page__mode--active' : 'settings-page__mode'
                }
                onClick={() => setTheme(mode)}
              >
                <span className={`settings-page__swatch ${swatch}`} />
                <span>{label}</span>
              </button>
            ))}
          </div>
        </div>

        <div className="settings-page__card">
          <h3 className="settings-page__card-title">Account</h3>
          <div className="settings-page__account-grid">
            <label className="login-form__field">
              <span>Username</span>
              <span className="settings-page__account-value settings-page__account-value--mono">{user?.username}</span>
            </label>
            <label className="login-form__field">
              <span>Role</span>
              <span className="settings-page__account-value">{user?.role}</span>
            </label>
          </div>
          <button type="button" className="login-form__toggle-password" onClick={() => setShowChangePassword(true)}>
            Change password
          </button>
        </div>

        <div className="settings-page__card">
          <h3 className="settings-page__card-title">Session</h3>
          <div className="settings-page__session-row">
            <span>Automatic sign-out after inactivity</span>
            <span className="settings-page__account-value--mono">{idleMinutes} min</span>
          </div>
        </div>
      </div>

      {isAdministrator && (
        <div className="settings-page__card settings-page__card--keys">
          <h3 className="settings-page__card-title">Integration API Keys</h3>
          <p className="settings-page__card-subtext">
            Lets an external system push manuscripts in directly (Receiving Manuscript, via API)
            instead of a person using the upload screen. Each key is shown once, at creation.
          </p>

          {revealedKey && (
            <div className="settings-page__key-reveal">
              <span className="settings-page__key-reveal-label">
                New key &mdash; copy it now, you won't be able to see it again
              </span>
              <div className="settings-page__key-reveal-row">
                <code className="settings-page__key-value">{revealedKey}</code>
                <button type="button" className="login-form__toggle-password" onClick={handleCopy}>
                  {copied ? 'Copied' : 'Copy'}
                </button>
              </div>
              <button
                type="button"
                className="settings-page__key-reveal-dismiss"
                onClick={() => setRevealedKey(null)}
              >
                Done, I've saved it
              </button>
            </div>
          )}

          {apiKeysError && <p className="login-form__error">{apiKeysError}</p>}

          {apiKeys && apiKeys.length > 0 && (
            <div className="settings-page__keys-table-wrap">
              <table className="group-table">
                <thead>
                  <tr>
                    <th>Label</th>
                    <th>Status</th>
                    <th>Created</th>
                  </tr>
                </thead>
                <tbody>
                  {apiKeys.map((key) => (
                    <tr key={key.apiKeyId}>
                      <td>{key.label}</td>
                      <td>{key.active ? 'Active' : 'Revoked'}</td>
                      <td>{new Date(key.createdAt).toLocaleString()}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          <div className="settings-page__key-generate">
            <label className="login-form__field">
              <span>Label (optional)</span>
              <input
                value={newKeyLabel}
                onChange={(e) => setNewKeyLabel(e.target.value)}
                placeholder="e.g. Our Student Records System"
              />
            </label>
            <button type="button" className="login-form__submit" onClick={handleGenerate} disabled={generating}>
              {generating ? 'Generating…' : 'Generate new key'}
            </button>
          </div>
        </div>
      )}

      {showChangePassword && <ChangePasswordModal onClose={() => setShowChangePassword(false)} />}
    </div>
  );
}
