import type { ReactNode } from 'react'
import { Link } from 'react-router-dom'

/** The header and footer shared by every public page (home, the bank pages), so each links to the others. */
export function LandingShell({ children }: { children: ReactNode }) {
  return (
    <div className="landing">
      <header className="landing-header">
        <Link to="/" className="landing-brand">
          Spendwise
        </Link>
        <nav className="landing-nav" aria-label="Account">
          <Link to="/login" className="landing-link">
            Log in
          </Link>
          <Link to="/register" className="landing-button landing-button-small">
            Create account
          </Link>
        </nav>
      </header>
      <main>{children}</main>
      <footer className="landing-footer">
        <span>&copy; {new Date().getFullYear()} Spendwise</span>
        <Link to="/privacy" className="landing-link">
          Privacy policy
        </Link>
      </footer>
    </div>
  )
}
