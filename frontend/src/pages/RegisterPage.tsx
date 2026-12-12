import { useState } from 'react'
import type { FormEvent } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { ApiRequestError } from '../api/client'
import { useAuth } from '../auth/AuthContext'
import { Button } from '../components/ui/Button'
import { GoogleSignIn } from '../components/auth/GoogleSignIn'
import { Field } from '../components/ui/Field'
import { usePageMeta } from '../lib/pageMeta'

export function RegisterPage() {
  usePageMeta('Create an account - Spendwise', 'Create a Spendwise account to import your bank statements and track spending, balances, budgets and goals.', '/register')
  const { register, loginWithGoogle } = useAuth()
  const navigate = useNavigate()
  const [fullName, setFullName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [confirm, setConfirm] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  async function handleSubmit(e: FormEvent) {
    e.preventDefault()
    setError(null)

    if (password !== confirm) {
      setError('Passwords do not match.')
      return
    }

    setSubmitting(true)
    try {
      await register({ email, password, fullName })
      navigate('/dashboard', { replace: true })
    } catch (err) {
      setError(err instanceof ApiRequestError ? err.message : 'Something went wrong. Please try again.')
    } finally {
      setSubmitting(false)
    }
  }

  async function handleGoogle(credential: string) {
    setError(null)
    try {
      await loginWithGoogle(credential)
      navigate('/dashboard', { replace: true })
    } catch (err) {
      setError(err instanceof ApiRequestError ? err.message : 'Something went wrong. Please try again.')
    }
  }

  return (
    <div className="auth-shell">
      <div className="auth-brand">
        <div>
          <div className="auth-brand-name">Spendwise</div>
          <div className="auth-brand-tag">Personal Finance Intelligence</div>
        </div>
        <div className="auth-brand-quote">
          &ldquo;Every account, every category, one honest number for what you actually saved.&rdquo;
        </div>
        <div className="auth-brand-copyright">&copy; {new Date().getFullYear()} Spendwise</div>
      </div>
      <div className="auth-form-panel">
        <div className="auth-form-box">
          <div>
            <h1>Create your account</h1>
            <p className="auth-form-subtitle">Takes less than a minute.</p>
          </div>
          {error && <div className="form-error-banner">{error}</div>}
          <GoogleSignIn onCredential={(credential) => void handleGoogle(credential)} />
          <form onSubmit={(e) => void handleSubmit(e)}>
            <Field
              label="Full name"
              type="text"
              autoComplete="name"
              required
              value={fullName}
              onChange={(e) => setFullName(e.target.value)}
              placeholder="Deepanshu Yadav"
            />
            <Field
              label="Email"
              type="email"
              autoComplete="email"
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="you@example.com"
            />
            <div className="field-row">
              <Field
                label="Password"
                type="password"
                autoComplete="new-password"
                required
                minLength={8}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="8+ characters"
              />
              <Field
                label="Confirm"
                type="password"
                autoComplete="new-password"
                required
                value={confirm}
                onChange={(e) => setConfirm(e.target.value)}
                placeholder="Repeat it"
              />
            </div>
            <Button type="submit" block disabled={submitting}>
              {submitting ? 'Creating account…' : 'Create account'}
            </Button>
          </form>
          <div className="auth-form-footer">
            Already have an account? <Link to="/login">Log in</Link>
            <div className="auth-legal">
              By creating an account you agree to the <Link to="/privacy">privacy policy</Link>.
            </div>
          </div>
        </div>
      </div>
    </div>
  )
}
