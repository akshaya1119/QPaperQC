import { useState, type FormEvent } from 'react';
import apiClient from '../api/client';

interface Props {
  onClose: () => void;
}

export default function ForgotPasswordModal({ onClose }: Props) {
  const [username, setUsername] = useState('');
  const [requested, setRequested] = useState(false);
  const [requestError, setRequestError] = useState<string | null>(null);
  const [requestSubmitting, setRequestSubmitting] = useState(false);

  const [code, setCode] = useState('');
  const [verified, setVerified] = useState(false);
  const [verifyError, setVerifyError] = useState<string | null>(null);
  const [verifySubmitting, setVerifySubmitting] = useState(false);

  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [resetError, setResetError] = useState<string | null>(null);
  const [resetSubmitting, setResetSubmitting] = useState(false);
  const [resetSuccess, setResetSuccess] = useState(false);

  const handleRequest = async (event: FormEvent) => {
    event.preventDefault();
    setRequestError(null);
    setRequestSubmitting(true);

    try {
      await apiClient.post('/api/v1/auth/forgot-password', { username });
      setRequested(true);
    } catch {
      setRequestError('Something went wrong. Please try again.');
    } finally {
      setRequestSubmitting(false);
    }
  };

  const handleVerify = async (event: FormEvent) => {
    event.preventDefault();
    setVerifyError(null);
    setVerifySubmitting(true);

    try {
      await apiClient.post('/api/v1/auth/reset-password/verify', { username, code });
      setVerified(true);
    } catch {
      setVerifyError('Invalid or expired code');
    } finally {
      setVerifySubmitting(false);
    }
  };

  const handleReset = async (event: FormEvent) => {
    event.preventDefault();
    setResetError(null);

    if (newPassword !== confirmPassword) {
      setResetError('Passwords do not match');
      return;
    }

    setResetSubmitting(true);
    try {
      await apiClient.post('/api/v1/auth/reset-password/confirm', { username, code, newPassword, confirmPassword });
      setResetSuccess(true);
    } catch {
      setResetError('Could not reset password. The code may have expired.');
    } finally {
      setResetSubmitting(false);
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

        {resetSuccess ? (
          <p className="modal__success">Your password has been reset. You can now sign in with your new password.</p>
        ) : (
          <>
            <form onSubmit={handleRequest} className="modal__section">
              <label className="login-form__field">
                <span>Username</span>
                <input
                  type="text"
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                  disabled={requested}
                  required
                />
              </label>
              {requestError && <p className="login-form__error">{requestError}</p>}
              {!requested && (
                <button type="submit" className="login-form__submit" disabled={requestSubmitting}>
                  {requestSubmitting ? 'Submitting…' : 'Submit'}
                </button>
              )}
            </form>

            {requested && !verified && (
              <p className="modal__hint">If that username exists, a reset code has been sent to the account's email.</p>
            )}

            {requested && (
              <form onSubmit={handleVerify} className="modal__section">
                <label className="login-form__field">
                  <span>OTP code</span>
                  <div className="login-form__password">
                    <input
                      type="text"
                      value={code}
                      onChange={(e) => setCode(e.target.value)}
                      disabled={verified}
                      required
                    />
                    {!verified && (
                      <button type="submit" className="login-form__toggle-password" disabled={verifySubmitting}>
                        {verifySubmitting ? 'Verifying…' : 'Verify'}
                      </button>
                    )}
                  </div>
                </label>
                {verifyError && <p className="login-form__error">{verifyError}</p>}
              </form>
            )}

            {verified && (
              <form onSubmit={handleReset} className="modal__section">
                <label className="login-form__field">
                  <span>New password</span>
                  <input type="password" value={newPassword} onChange={(e) => setNewPassword(e.target.value)} required />
                </label>
                <label className="login-form__field">
                  <span>Confirm password</span>
                  <input
                    type="password"
                    value={confirmPassword}
                    onChange={(e) => setConfirmPassword(e.target.value)}
                    required
                  />
                </label>
                {resetError && <p className="login-form__error">{resetError}</p>}
                <button type="submit" className="login-form__submit" disabled={resetSubmitting}>
                  {resetSubmitting ? 'Saving…' : 'Save new password'}
                </button>
              </form>
            )}
          </>
        )}
      </div>
    </div>
  );
}
