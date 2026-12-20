import { Suspense, useCallback, useEffect, useState } from 'react'
import { NavLink, Outlet } from 'react-router-dom'
import { useAuth } from '../auth/AuthContext'
import { ReferenceDataProvider } from '../data/ReferenceDataContext'
import { AssistantPanel } from './AssistantPanel'
import { BankIcon, ChatIcon, FileTextIcon, GridIcon, ListIcon, LogoutIcon, MenuIcon, PiggyIcon, RepeatIcon, SettingsIcon, TargetIcon, WalletIcon } from './icons'

const NAV_ITEMS = [
  { to: '/dashboard', label: 'Dashboard', Icon: GridIcon, end: false },
  { to: '/transactions', label: 'Transactions', Icon: ListIcon, end: false },
  { to: '/accounts', label: 'Accounts', Icon: BankIcon, end: false },
  { to: '/balances', label: 'Balances', Icon: WalletIcon, end: false },
  { to: '/statements', label: 'Statements', Icon: FileTextIcon, end: false },
  { to: '/recurring', label: 'Recurring', Icon: RepeatIcon, end: false },
  { to: '/budgets', label: 'Budgets', Icon: TargetIcon, end: false },
  { to: '/goals', label: 'Goals', Icon: PiggyIcon, end: false },
  { to: '/settings', label: 'Settings', Icon: SettingsIcon, end: false },
] as const

// Navigation is scoped to what's actually built. A page and its link ship together. The assistant is not a page: it is a
// panel docked on the right of every page, opened from the round button.
const PANEL_KEY = 'assistantPanelOpen'

function readPanelOpen(): boolean {
  try {
    return window.localStorage.getItem(PANEL_KEY) === 'true'
  } catch {
    return false
  }
}

export function Layout() {
  // Once the signed-in shell is up, fetch the other pages' code in the background so opening one later needs no download.
  useEffect(() => {
    const timer = window.setTimeout(() => {
      void import('../pages/TransactionsPage')
      void import('../pages/BalancesPage')
      void import('../pages/AccountsPage')
      void import('../pages/StatementsPage')
      void import('../pages/BudgetsPage')
      void import('../pages/GoalsPage')
      void import('../pages/RecurringPage')
      void import('../pages/SettingsPage')
    }, 2500)
    return () => window.clearTimeout(timer)
  }, [])

  const { user, logout } = useAuth()
  const [assistantOpen, setAssistantOpen] = useState(readPanelOpen)
  // On a phone the sidebar is a drawer behind a menu button; on a wide screen it is always shown and this does nothing.
  const [navOpen, setNavOpen] = useState(false)
  const closeNav = useCallback(() => setNavOpen(false), [])

  useEffect(() => {
    if (!navOpen) return
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setNavOpen(false)
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [navOpen])

  const setOpen = useCallback((open: boolean) => {
    setAssistantOpen(open)
    try {
      window.localStorage.setItem(PANEL_KEY, String(open))
    } catch {
      // remembering the panel is a convenience only
    }
  }, [])
  const closeAssistant = useCallback(() => setOpen(false), [setOpen])

  async function handleLogout() {
    await logout()
  }

  return (
    <ReferenceDataProvider>
      <div className="app-shell">
        <header className="mobile-topbar">
          <button type="button" className="mobile-menu" aria-label="Open menu" aria-expanded={navOpen} onClick={() => setNavOpen(true)}>
            <MenuIcon />
          </button>
          <span className="mobile-brand">Spendwise</span>
        </header>
        {navOpen && <div className="sidebar-backdrop" onClick={closeNav} aria-hidden="true" />}
        <aside className={`sidebar${navOpen ? ' sidebar-open' : ''}`}>
          <div className="sidebar-brand">
            <div className="sidebar-brand-name">Spendwise</div>
            <div className="sidebar-brand-tag">Personal Finance</div>
          </div>
          <nav className="sidebar-nav">
            {NAV_ITEMS.map(({ to, label, Icon, end }) => (
              <NavLink key={to} to={to} end={end} onClick={closeNav} className={({ isActive }) => `sidebar-link${isActive ? ' active' : ''}`}>
                <Icon />
                {label}
              </NavLink>
            ))}
          </nav>
          <div className="sidebar-footer">
            <div className="sidebar-divider" />
            <div className="sidebar-user">
              <div className="sidebar-avatar">{user ? user.fullName.charAt(0).toUpperCase() : '?'}</div>
              <div style={{ minWidth: 0 }}>
                <div className="sidebar-user-name">{user?.fullName}</div>
                <div className="sidebar-user-email">{user?.email}</div>
              </div>
            </div>
            <button type="button" className="sidebar-logout" onClick={() => {
                closeNav()
                void handleLogout()
              }}>
              <LogoutIcon />
              Log out
            </button>
          </div>
        </aside>
        <main className="main-content">
          <Suspense
            fallback={
              <div style={{ display: 'flex', justifyContent: 'center', padding: 48 }}>
                <span className="spinner" role="status" aria-label="Loading page" />
              </div>
            }
          >
            <Outlet />
          </Suspense>
        </main>
        <AssistantPanel open={assistantOpen} onClose={closeAssistant} />
        {!assistantOpen && (
          <button type="button" className="assistant-launcher" aria-label="Open assistant" title="Ask the assistant" onClick={() => setOpen(true)}>
            <ChatIcon size={22} />
          </button>
        )}
      </div>
    </ReferenceDataProvider>
  )
}
