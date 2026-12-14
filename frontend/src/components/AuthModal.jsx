import React, { useState, useEffect } from 'react';
import axios from 'axios';

export default function AuthModal({ isOpen, onClose, onSuccess, apiUrl }) {
  const [isLogin, setIsLogin] = useState(true);
  const [step, setStep] = useState('FORM'); // 'FORM' | 'OTP'
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [otp, setOtp] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [successMsg, setSuccessMsg] = useState('');
  const [cooldown, setCooldown] = useState(0);
  const [unverifiedEmail, setUnverifiedEmail] = useState('');

  // Handle countdown timer for Resend OTP
  useEffect(() => {
    let interval = null;
    if (cooldown > 0) {
      interval = setInterval(() => {
        setCooldown((prev) => (prev > 0 ? prev - 1 : 0));
      }, 1000);
    }
    return () => {
      if (interval) clearInterval(interval);
    };
  }, [cooldown]);

  if (!isOpen) return null;

  const currentEmail = (unverifiedEmail || email).trim().toLowerCase();

  const handleClose = () => {
    setStep('FORM');
    setError('');
    setSuccessMsg('');
    setOtp('');
    setCooldown(0);
    setUnverifiedEmail('');
    onClose();
  };

  const validateEmailFormat = (emailStr) => {
    const trimmed = emailStr.trim().toLowerCase();
    const emailRegex = /^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}$/;
    if (!emailRegex.test(trimmed)) {
      return 'Please enter a valid email address.';
    }
    if (!trimmed.endsWith('@gmail.com')) {
      return 'Registration requires a valid @gmail.com address.';
    }
    return null;
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError('');
    setSuccessMsg('');
    setUnverifiedEmail('');

    const normalizedEmail = email.trim().toLowerCase();

    if (!isLogin) {
      const emailValidationError = validateEmailFormat(normalizedEmail);
      if (emailValidationError) {
        setError(emailValidationError);
        return;
      }
      if (password.length < 6) {
        setError('Password must be at least 6 characters.');
        return;
      }
    }

    setLoading(true);

    try {
      if (isLogin) {
        const response = await axios.post(`${apiUrl}/api/auth/login`, {
          email: normalizedEmail,
          password
        });
        if (response.data && response.data.token) {
          const userData = {
            id: response.data.id,
            name: response.data.name,
            email: response.data.email,
            role: response.data.role || 'CUSTOMER'
          };
          localStorage.setItem('token', response.data.token);
          localStorage.setItem('user', JSON.stringify(userData));
          onSuccess(userData, response.data.token);
          handleClose();
        } else {
          setError('Unexpected response from server.');
        }
      } else {
        const response = await axios.post(`${apiUrl}/api/auth/register`, {
          name: name.trim(),
          email: normalizedEmail,
          password
        });

        // If backend requests email verification with OTP
        if (response.data && response.data.otpRequired) {
          setStep('OTP');
          setSuccessMsg(response.data.message || 'Verification code sent to your Gmail.');
          setCooldown(60);
          setOtp('');
        } else if (response.data && response.data.token) {
          // Direct login fallback if verification is disabled on backend
          const userData = {
            id: response.data.id,
            name: response.data.name,
            email: response.data.email,
            role: response.data.role || 'CUSTOMER'
          };
          localStorage.setItem('token', response.data.token);
          localStorage.setItem('user', JSON.stringify(userData));
          onSuccess(userData, response.data.token);
          handleClose();
        } else {
          setError('Unexpected response from server.');
        }
      }
    } catch (err) {
      console.error('Auth error:', err);
      // Check if user is unverified on login
      if (isLogin && err.response?.status === 403 && err.response?.data?.unverified) {
        setUnverifiedEmail(err.response.data.email || normalizedEmail);
        setError(err.response.data.error || 'Your email address is not verified yet.');
      } else {
        setError(
          err.response?.data?.error || 
          err.response?.data?.message || 
          'An error occurred. Please check your credentials and try again.'
        );
      }
    } finally {
      setLoading(false);
    }
  };

  const handleVerifyOtp = async (e) => {
    e.preventDefault();
    setError('');
    setSuccessMsg('');

    const trimmedOtp = otp.trim();
    if (trimmedOtp.length !== 6) {
      setError('Please enter the complete 6-digit verification code.');
      return;
    }

    setLoading(true);

    try {
      const response = await axios.post(`${apiUrl}/api/auth/verify-email`, {
        email: currentEmail,
        otp: trimmedOtp
      });

      if (response.data && response.data.token) {
        const userData = {
          id: response.data.id,
          name: response.data.name,
          email: response.data.email,
          role: response.data.role || 'CUSTOMER'
        };
        localStorage.setItem('token', response.data.token);
        localStorage.setItem('user', JSON.stringify(userData));
        onSuccess(userData, response.data.token);
        handleClose();
      } else {
        setError(response.data?.message || 'Verification succeeded, but no session token received.');
      }
    } catch (err) {
      console.error('OTP verification error:', err);
      setError(
        err.response?.data?.error ||
        err.response?.data?.message ||
        'Failed to verify OTP. Please ensure the code is correct and not expired.'
      );
    } finally {
      setLoading(false);
    }
  };

  const handleResendOtp = async () => {
    if (cooldown > 0 || loading) return;

    setError('');
    setSuccessMsg('');
    setLoading(true);

    try {
      const response = await axios.post(`${apiUrl}/api/auth/resend-otp`, {
        email: currentEmail
      });

      setSuccessMsg(response.data?.message || 'A fresh verification code was sent to your Gmail.');
      setCooldown(60);
      setOtp('');
    } catch (err) {
      console.error('Resend OTP error:', err);
      setError(
        err.response?.data?.error ||
        err.response?.data?.message ||
        'Failed to resend verification code. Please wait before trying again.'
      );
    } finally {
      setLoading(false);
    }
  };

  const handleGoToVerificationFromLogin = () => {
    setStep('OTP');
    setError('');
    setSuccessMsg('Enter your 6-digit verification code to complete activation.');
    setCooldown(0);
  };

  return (
    <div className="auth-overlay" onClick={handleClose}>
      <div className="auth-modal glass-panel" onClick={(e) => e.stopPropagation()} style={{ width: '100%', maxWidth: '440px', padding: '2.5rem', position: 'relative' }}>
        <button className="auth-close-btn" onClick={handleClose} aria-label="Close authentication modal">
          <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round">
            <line x1="18" y1="6" x2="6" y2="18"></line>
            <line x1="6" y1="6" x2="18" y2="18"></line>
          </svg>
        </button>

        {step === 'FORM' ? (
          <>
            <h2 style={{ color: 'white', marginBottom: '0.5rem', fontWeight: 700, fontSize: '1.75rem', textAlign: 'center' }}>
              {isLogin ? 'Welcome Back' : 'Create Account'}
            </h2>
            <p className="subtitle" style={{ textAlign: 'center', marginBottom: '1.75rem', fontSize: '0.9rem' }}>
              {isLogin ? 'Access your ForgeAI workspace and cart' : 'Create your ForgeAI account with Gmail OTP verification'}
            </p>

            {error && (
              <div className="error-alert" style={{ marginBottom: '1.25rem', display: 'flex', flexDirection: 'column', gap: '0.5rem' }}>
                <div style={{ display: 'flex', gap: '0.75rem', alignItems: 'center' }}>
                  <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" style={{ flexShrink: 0 }}>
                    <circle cx="12" cy="12" r="10"></circle>
                    <line x1="12" y1="8" x2="12" y2="12"></line>
                    <line x1="12" y1="16" x2="12.01" y2="16"></line>
                  </svg>
                  <span>{error}</span>
                </div>
                {unverifiedEmail && (
                  <button
                    type="button"
                    onClick={handleGoToVerificationFromLogin}
                    style={{
                      background: 'rgba(239, 68, 68, 0.15)',
                      border: '1px solid rgba(239, 68, 68, 0.4)',
                      color: '#fca5a5',
                      padding: '0.4rem 0.75rem',
                      borderRadius: '6px',
                      fontSize: '0.8rem',
                      fontWeight: 600,
                      cursor: 'pointer',
                      alignSelf: 'flex-start',
                      marginTop: '0.25rem'
                    }}
                  >
                    Enter Verification Code →
                  </button>
                )}
              </div>
            )}

            <form onSubmit={handleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
              {!isLogin && (
                <div style={{ display: 'flex', flexDirection: 'column', gap: '0.5rem' }}>
                  <label htmlFor="auth-name" style={{ color: 'var(--text-muted)', fontSize: '0.8rem', fontWeight: 500 }}>Full Name</label>
                  <input
                    id="auth-name"
                    type="text"
                    className="auth-input"
                    placeholder="John Doe"
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                    required
                  />
                </div>
              )}

              <div style={{ display: 'flex', flexDirection: 'column', gap: '0.5rem' }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                  <label htmlFor="auth-email" style={{ color: 'var(--text-muted)', fontSize: '0.8rem', fontWeight: 500 }}>Email Address</label>
                  {!isLogin && (
                    <span style={{ fontSize: '0.72rem', color: '#818cf8', fontWeight: 600 }}>@gmail.com required</span>
                  )}
                </div>
                <input
                  id="auth-email"
                  type="email"
                  className="auth-input"
                  placeholder={isLogin ? 'you@example.com' : 'yourname@gmail.com'}
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  required
                />
                {!isLogin && (
                  <p style={{ margin: 0, fontSize: '0.75rem', color: 'var(--text-muted)' }}>
                    A 6-digit verification code will be sent to this Gmail address to verify ownership.
                  </p>
                )}
              </div>

              <div style={{ display: 'flex', flexDirection: 'column', gap: '0.5rem' }}>
                <label htmlFor="auth-password" style={{ color: 'var(--text-muted)', fontSize: '0.8rem', fontWeight: 500 }}>
                  {isLogin ? 'Password' : 'Create ForgeAI Password'}
                </label>
                <input
                  id="auth-password"
                  type="password"
                  className="auth-input"
                  placeholder={isLogin ? '••••••••' : 'Min 6 characters'}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  required
                />
              </div>

              <button
                type="submit"
                className="btn"
                disabled={loading}
                style={{ width: '100%', padding: '0.85rem', marginTop: '0.5rem', display: 'flex', justifyContent: 'center', alignItems: 'center' }}
              >
                {loading ? (
                  <span className="spinner" style={{ borderLeftColor: 'transparent', width: '20px', height: '20px' }}></span>
                ) : (
                  isLogin ? 'Sign In' : 'Create Account & Send Code'
                )}
              </button>
            </form>

            <div style={{ marginTop: '1.75rem', textAlign: 'center', fontSize: '0.85rem' }}>
              <span style={{ color: 'var(--text-muted)' }}>
                {isLogin ? "Don't have an account? " : "Already have an account? "}
              </span>
              <button
                onClick={() => {
                  setIsLogin(!isLogin);
                  setError('');
                  setUnverifiedEmail('');
                }}
                style={{
                  background: 'none',
                  border: 'none',
                  color: '#8b5cf6',
                  fontWeight: 600,
                  cursor: 'pointer',
                  padding: 0,
                  marginLeft: '4px'
                }}
              >
                {isLogin ? 'Sign Up' : 'Sign In'}
              </button>
            </div>
          </>
        ) : (
          /* OTP VERIFICATION VIEW */
          <div>
            <div style={{ textAlign: 'center', marginBottom: '1.5rem' }}>
              <div style={{
                width: '56px',
                height: '56px',
                borderRadius: '50%',
                background: 'rgba(99, 102, 241, 0.15)',
                border: '1px solid rgba(99, 102, 241, 0.3)',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                margin: '0 auto 1rem',
                color: '#818cf8'
              }}>
                <svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
                  <path d="M4 4h16c1.1 0 2 .9 2 2v12c0 1.1-.9 2-2 2H4c-1.1 0-2-.9-2-2V6c0-1.1.9-2 2-2z"></path>
                  <polyline points="22,6 12,13 2,6"></polyline>
                </svg>
              </div>

              <h2 style={{ color: 'white', marginBottom: '0.5rem', fontWeight: 700, fontSize: '1.5rem' }}>
                Verify Your Gmail
              </h2>
              <p className="subtitle" style={{ margin: 0, fontSize: '0.85rem' }}>
                Enter the 6-digit verification code sent to:
              </p>
              <div style={{ color: '#c7d2fe', fontWeight: 600, fontSize: '0.9rem', marginTop: '0.25rem', wordBreak: 'break-all' }}>
                {currentEmail}
              </div>
            </div>

            {successMsg && (
              <div style={{
                marginBottom: '1.25rem',
                background: 'rgba(16, 185, 129, 0.1)',
                border: '1px solid rgba(16, 185, 129, 0.3)',
                borderRadius: '12px',
                padding: '0.75rem 1rem',
                color: '#34d399',
                fontSize: '0.85rem',
                fontWeight: 500,
                display: 'flex',
                alignItems: 'center',
                gap: '0.5rem'
              }}>
                <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" style={{ flexShrink: 0 }}>
                  <path d="M22 11.08V12a10 10 0 1 1-5.93-9.14"></path>
                  <polyline points="22 4 12 14.01 9 11.01"></polyline>
                </svg>
                <span>{successMsg}</span>
              </div>
            )}

            {error && (
              <div className="error-alert" style={{ marginBottom: '1.25rem', display: 'flex', gap: '0.75rem', alignItems: 'center' }}>
                <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" style={{ flexShrink: 0 }}>
                  <circle cx="12" cy="12" r="10"></circle>
                  <line x1="12" y1="8" x2="12" y2="12"></line>
                  <line x1="12" y1="16" x2="12.01" y2="16"></line>
                </svg>
                <span>{error}</span>
              </div>
            )}

            <form onSubmit={handleVerifyOtp} style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
              <div style={{ display: 'flex', flexDirection: 'column', gap: '0.5rem' }}>
                <label htmlFor="auth-otp" style={{ color: 'var(--text-muted)', fontSize: '0.8rem', fontWeight: 500, textAlign: 'center' }}>
                  6-Digit Verification Code
                </label>
                <input
                  id="auth-otp"
                  type="text"
                  inputMode="numeric"
                  autoComplete="one-time-code"
                  maxLength={6}
                  value={otp}
                  onChange={(e) => setOtp(e.target.value.replace(/\D/g, ''))}
                  placeholder="••••••"
                  required
                  autoFocus
                  style={{
                    width: '100%',
                    padding: '0.85rem 1rem',
                    textAlign: 'center',
                    fontSize: '1.75rem',
                    fontWeight: 700,
                    letterSpacing: '0.45em',
                    background: 'rgba(255, 255, 255, 0.05)',
                    border: '1px solid rgba(255, 255, 255, 0.15)',
                    borderRadius: '12px',
                    color: '#ffffff',
                    outline: 'none',
                    boxSizing: 'border-box'
                  }}
                />
                <p style={{ margin: 0, fontSize: '0.75rem', color: 'var(--text-muted)', textAlign: 'center' }}>
                  Code expires in 5 minutes
                </p>
              </div>

              <button
                type="submit"
                className="btn"
                disabled={loading || otp.trim().length !== 6}
                style={{ width: '100%', padding: '0.85rem', display: 'flex', justifyContent: 'center', alignItems: 'center' }}
              >
                {loading ? (
                  <span className="spinner" style={{ borderLeftColor: 'transparent', width: '20px', height: '20px' }}></span>
                ) : (
                  'Verify & Activate Account'
                )}
              </button>
            </form>

            <div style={{ marginTop: '1.5rem', display: 'flex', flexDirection: 'column', gap: '0.75rem', alignItems: 'center' }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', fontSize: '0.85rem' }}>
                <span style={{ color: 'var(--text-muted)' }}>Didn't receive code?</span>
                <button
                  type="button"
                  onClick={handleResendOtp}
                  disabled={cooldown > 0 || loading}
                  style={{
                    background: 'none',
                    border: 'none',
                    color: cooldown > 0 ? 'var(--text-muted)' : '#8b5cf6',
                    fontWeight: 600,
                    cursor: cooldown > 0 ? 'not-allowed' : 'pointer',
                    padding: 0
                  }}
                >
                  {cooldown > 0 ? `Resend Code (${cooldown}s)` : 'Resend Code'}
                </button>
              </div>

              <button
                type="button"
                onClick={() => {
                  setStep('FORM');
                  setError('');
                  setSuccessMsg('');
                  setUnverifiedEmail('');
                }}
                style={{
                  background: 'none',
                  border: 'none',
                  color: 'var(--text-muted)',
                  fontSize: '0.8rem',
                  cursor: 'pointer',
                  textDecoration: 'underline'
                }}
              >
                ← Back / Edit Email
              </button>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
