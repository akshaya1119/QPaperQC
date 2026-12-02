-- One-time codes emailed at login when app.auth.email-otp.enabled is true (second factor).
-- Only a hash of the code is stored. A code is single-use, expires, and allows limited attempts.
CREATE TABLE login_otp_codes (
    otp_id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    user_id UUID NOT NULL REFERENCES users(user_id),
    code_hash TEXT NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    used BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_login_otp_codes_user ON login_otp_codes (user_id, created_at DESC);
