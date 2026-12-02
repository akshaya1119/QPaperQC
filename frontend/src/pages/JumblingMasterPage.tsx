import axios from 'axios';
import { useEffect, useState, type FormEvent } from 'react';
import { useAuth } from '../auth/AuthContext';
import { getJumblingMaster, updateJumblingMaster, type JumblingMaster } from '../api/jumblingMaster';

/**
 * Jumbling Master — the organisation's jumbling settings. Today one: how full the last content page
 * must be (compared with the least-filled other page) before it may be moved by a page rule.
 * Only an Administrator can change it; every change is in the Transaction Log.
 */
export default function JumblingMasterPage() {
  const { user } = useAuth();
  const canEdit = user?.role === 'ADMINISTRATOR';

  const [settings, setSettings] = useState<JumblingMaster | null>(null);
  const [percent, setPercent] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    getJumblingMaster()
      .then((s) => {
        setSettings(s);
        setPercent(String(s.lastPageFillPercent));
      })
      .catch(() => setError('Could not load the Jumbling Master'));
  }, []);

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setSaved(false);
    const value = Number(percent);
    if (!Number.isInteger(value) || value < 1 || value > 100) {
      setError('Enter a whole number from 1 to 100');
      return;
    }
    setSubmitting(true);
    try {
      const updated = await updateJumblingMaster(value);
      setSettings(updated);
      setPercent(String(updated.lastPageFillPercent));
      setSaved(true);
    } catch (err) {
      setError(axios.isAxiosError(err) && err.response?.data?.error ? err.response.data.error : 'Could not save');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="group-master-page">
      <form className="group-form" onSubmit={handleSubmit} style={{ maxWidth: 520 }}>
        <label className="login-form__field">
          <span>Last page fill % (compared with the other pages)</span>
          <input
            type="number"
            min={1}
            max={100}
            step={1}
            value={percent}
            onChange={(e) => {
              setPercent(e.target.value);
              setSaved(false);
            }}
            disabled={!canEdit}
            required
          />
        </label>
        <p className="modal__hint">
          The last content page normally stays last in every jumbled copy, because it is usually shorter. It can be part of
          a page rule only when its content is at least this percentage as tall as the least-filled of the other content
          pages. Example: at 90%, if the fullest-but-one page holds 540 pt, a last page of 486 pt or more can move.
        </p>
        {settings?.updatedBy && (
          <p className="modal__hint">
            Last changed by {settings.updatedBy}
            {settings.updatedAt ? ` on ${new Date(settings.updatedAt).toLocaleString()}` : ''}.
          </p>
        )}
        {error && <p className="login-form__error">{error}</p>}
        {saved && <p className="modal__success">Saved.</p>}
        {canEdit && (
          <div className="group-form__actions">
            <button type="submit" className="login-form__submit" disabled={submitting}>
              {submitting ? 'Saving…' : 'Save'}
            </button>
          </div>
        )}
        {!canEdit && <p className="modal__hint">Only an Administrator can change this.</p>}
      </form>
    </div>
  );
}
