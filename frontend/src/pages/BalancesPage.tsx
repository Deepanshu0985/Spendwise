import { useCallback, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { balancesApi } from '../api/balances'
import { ApiRequestError } from '../api/client'
import type { BalanceAccountView, BalanceCurrencyTotals, BalanceHighlight, BalanceOverview } from '../api/types'
import { ChevronIcon } from '../components/icons'
import { Button } from '../components/ui/Button'
import { CardListSkeleton, Skeleton } from '../components/ui/Skeletons'
import { useDataChanged } from '../lib/dataEvents'
import { formatCurrency, formatDate, formatMonthLabel } from '../lib/format'
import { ACCOUNT_TYPE_LABELS } from '../lib/labels'

// The server refuses anything older than five years or later than this month, so the arrows stop at the same places.
const MAX_MONTHS_BACK = 60

function monthKey(date: Date): string {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`
}

function shiftMonth(key: string, by: number): string {
  const [year, month] = key.split('-').map(Number)
  return monthKey(new Date(year, month - 1 + by, 1))
}

function monthsBetween(from: string, to: string): number {
  const [fy, fm] = from.split('-').map(Number)
  const [ty, tm] = to.split('-').map(Number)
  return (ty - fy) * 12 + (tm - fm)
}

function monthTitle(key: string): string {
  const [year, month] = key.split('-').map(Number)
  return new Date(year, month - 1, 1).toLocaleDateString('en-IN', { month: 'long', year: 'numeric' })
}

function percentText(value: number | null): string {
  return value === null ? '' : `${Math.round(value)}%`
}

/** The sentence for one highlight. The server sends the facts; the wording lives here. */
function highlightText(h: BalanceHighlight): string {
  const money = (value: number | null) => (value === null ? '' : formatCurrency(value, h.currency))
  switch (h.kind) {
    case 'CARD_OVER_LIMIT':
      return `${h.accountName} is over its limit: ${money(h.amount)} owed against a ${money(h.other)} limit.`
    case 'CARD_NEAR_LIMIT':
      return `${h.accountName} has used ${percentText(h.percent)} of its limit (${money(h.amount)} of ${money(h.other)}).`
    case 'CARD_SPEND_UP':
      return `Spending on ${h.accountName} is up ${percentText(h.percent)} on last month: ${money(h.amount)} against ${money(h.other)}.`
    case 'BALANCE_DOWN':
      return `${h.accountName} fell ${percentText(h.percent)} this month, from ${money(h.amount)} to ${money(h.other)}.`
    case 'OVERDRAWN':
      return `${h.accountName} is below zero: ${money(h.amount)}.`
    case 'SPEND_CONCENTRATION':
      return `${percentText(h.percent)} of this month's spending (${money(h.amount)} of ${money(h.other)}) came from ${h.accountName}.`
    case 'NO_BALANCE':
      return `${h.accountName} has no balance yet. Add one to see what is left.`
    default:
      return h.accountName
  }
}

function BalancesSkeleton() {
  return (
    <div role="status" aria-busy="true" aria-label="Loading balances">
      <span className="visually-hidden">Loading balances</span>
      <div className="summary-grid" aria-hidden="true">
        {Array.from({ length: 4 }, (_, i) => (
          <div className="summary-card" key={i}>
            <Skeleton width="55%" height={11} />
            <Skeleton width="70%" height={26} style={{ marginTop: 12 }} />
            <Skeleton width="40%" height={11} style={{ marginTop: 10 }} />
          </div>
        ))}
      </div>
      <CardListSkeleton label="Loading accounts" count={3} />
    </div>
  )
}

function CurrencySummary({ totals, isCurrent }: { totals: BalanceCurrencyTotals; isCurrent: boolean }) {
  const c = totals.currency
  const when = isCurrent ? 'now' : 'at month end'
  return (
    <div className="summary-grid">
      <div className="summary-card">
        <div className="summary-label">In your accounts</div>
        <div className="summary-value">{formatCurrency(totals.inAccounts, c)}</div>
        <div className="summary-note">Bank, cash and wallets, {when}</div>
      </div>
      <div className="summary-card">
        <div className="summary-label">Owed on cards</div>
        <div className="summary-value">{formatCurrency(totals.cardOwed, c)}</div>
        <div className="summary-note">
          {totals.totalLimit !== null
            ? `${percentText(totals.utilizationPercent)} of ${formatCurrency(totals.totalLimit, c)} in limits`
            : 'Add a credit limit to see how much is used'}
        </div>
      </div>
      <div className="summary-card">
        <div className="summary-label">Net position</div>
        <div className={`summary-value ${totals.netPosition < 0 ? 'negative-text' : ''}`}>{formatCurrency(totals.netPosition, c)}</div>
        <div className="summary-note">What you have, less what you owe</div>
      </div>
      <div className="summary-card">
        <div className="summary-label">Spent</div>
        <div className="summary-value">{formatCurrency(totals.spent, c)}</div>
        <div className="summary-note">Across all accounts this month</div>
      </div>
    </div>
  )
}

/** Six small bars: what was spent from the account in each of the last months. */
function SpendTrend({ account }: { account: BalanceAccountView }) {
  const max = Math.max(...account.trend.map((p) => p.spent), 0)
  const label = account.trend.map((p) => `${formatMonthLabel(p.month)} ${formatCurrency(p.spent, account.currency)}`).join(', ')
  return (
    <div className="bal-trend" role="img" aria-label={`Spent per month: ${label}`}>
      {account.trend.map((point, index) => {
        const last = index === account.trend.length - 1
        return (
          <div className="bal-trend-col" key={point.month} title={`${monthTitle(point.month)}: ${formatCurrency(point.spent, account.currency)} spent`}>
            <div className="bal-trend-bar-area">
              <div className={`bal-trend-bar${last ? ' bal-trend-bar-current' : ''}`} style={{ height: `${max > 0 ? Math.max(4, (point.spent / max) * 100) : 4}%` }} />
            </div>
            <div className="bal-trend-label">{formatMonthLabel(point.month)}</div>
          </div>
        )
      })}
    </div>
  )
}

function AccountBalanceCard({ account, isCurrent }: { account: BalanceAccountView; isCurrent: boolean }) {
  const isCard = account.accountType === 'CREDIT_CARD'
  const c = account.currency
  const over = account.utilizationPercent !== null && account.utilizationPercent > 100
  const shownBalance = isCurrent ? account.currentBalance : account.closing
  return (
    <div className="card balance-card">
      <div className="balance-card-head">
        <div>
          <div className="account-name">{account.name}</div>
          <div className="account-meta">
            {account.institutionName ? `${account.institutionName} · ` : ''}
            {ACCOUNT_TYPE_LABELS[account.accountType]}
            {account.last4 ? ` · •••• ${account.last4}` : ''}
          </div>
        </div>
        <span className="badge">{c}</span>
      </div>

      {account.hasBalance && shownBalance !== null ? (
        <div>
          <div className="summary-label">{isCard ? (isCurrent ? 'You owe' : 'Owed at month end') : isCurrent ? 'Balance' : 'Balance at month end'}</div>
          <div className={`balance-figure ${!isCard && shownBalance < 0 ? 'negative-text' : ''}`}>{formatCurrency(shownBalance, c)}</div>
          {account.opening !== null && account.closing !== null && (
            <div className="balance-journey">
              {formatCurrency(account.opening, c)} at the start → {formatCurrency(account.closing, c)} at the end
            </div>
          )}
        </div>
      ) : (
        <div className="balance-empty">
          <div>{isCard ? 'No amount owed entered yet.' : 'No balance entered yet.'}</div>
          <Link to="/accounts" className="balance-empty-link">
            Set it on the Accounts page
          </Link>
        </div>
      )}

      {isCard && account.creditLimit !== null && account.utilizationPercent !== null && (
        <div>
          <div className="balance-row">
            <span>Limit used</span>
            <span className={over ? 'negative-text' : ''}>
              {percentText(account.utilizationPercent)} of {formatCurrency(account.creditLimit, c)}
            </span>
          </div>
          <div className="bar-track">
            <div
              className="bar-fill"
              style={{
                width: `${Math.min(100, Math.max(2, account.utilizationPercent))}%`,
                background: account.utilizationPercent >= 90 ? 'var(--negative)' : account.utilizationPercent >= 70 ? '#b8862b' : 'var(--positive)',
              }}
            />
          </div>
          {account.availableCredit !== null && (
            <div className="balance-journey">
              {account.availableCredit >= 0 ? `${formatCurrency(account.availableCredit, c)} available` : `${formatCurrency(-account.availableCredit, c)} over the limit`}
            </div>
          )}
        </div>
      )}

      <div className="balance-flows">
        <div>
          <div className="summary-label">Spent</div>
          <div className="balance-flow-value">{formatCurrency(account.spent, c)}</div>
        </div>
        <div>
          <div className="summary-label">{isCard ? 'Paid to card' : 'Money in'}</div>
          <div className="balance-flow-value">{formatCurrency(isCard ? account.cardPayments : account.moneyIn, c)}</div>
        </div>
        <div>
          <div className="summary-label">Money out</div>
          <div className="balance-flow-value">{formatCurrency(account.moneyOut, c)}</div>
        </div>
      </div>

      <SpendTrend account={account} />
      {account.balanceAsOf && <div className="balance-footnote">Counted from {formatDate(account.balanceAsOf)} and kept up to date by your transactions.</div>}
    </div>
  )
}

/** Who the month's spending came from: a bar per account, as a share of everything spent in this currency. */
function SpendByAccount({ accounts, currency }: { accounts: BalanceAccountView[]; currency: string }) {
  const total = accounts.reduce((sum, a) => sum + a.spent, 0)
  const ranked = [...accounts].filter((a) => a.spent > 0).sort((a, b) => b.spent - a.spent)
  return (
    <div className="card">
      <div className="card-title">Where the spending came from</div>
      {ranked.length === 0 ? (
        <div className="balance-footnote">Nothing was spent from these accounts this month.</div>
      ) : (
        <div className="share-list">
          {ranked.map((a) => {
            const share = total > 0 ? (a.spent / total) * 100 : 0
            return (
              <div key={a.id}>
                <div className="balance-row">
                  <span>{a.name}</span>
                  <span>
                    {formatCurrency(a.spent, currency)} · {Math.round(share)}%
                  </span>
                </div>
                <div className="bar-track">
                  <div className="bar-fill" style={{ width: `${Math.max(2, share)}%`, background: 'var(--accent)' }} />
                </div>
              </div>
            )
          })}
        </div>
      )}
    </div>
  )
}

function Highlights({ items }: { items: BalanceHighlight[] }) {
  if (items.length === 0) return null
  return (
    <div className="card" style={{ marginBottom: 20 }}>
      <div className="card-title">Worth a look</div>
      <ul className="highlight-list">
        {items.map((h, i) => (
          <li key={`${h.kind}-${h.accountId}-${i}`} className={`highlight highlight-${h.severity.toLowerCase()}`}>
            <span className="highlight-dot" aria-hidden="true" />
            <span>{highlightText(h)}</span>
          </li>
        ))}
      </ul>
    </div>
  )
}

export function BalancesPage() {
  const thisMonth = monthKey(new Date())
  const [month, setMonth] = useState(thisMonth)
  const [overview, setOverview] = useState<BalanceOverview | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  // Only the latest request may write to the screen: a slow earlier month must not overwrite the one now showing.
  const latest = useRef(0)

  const load = useCallback(async (target: string) => {
    const ticket = ++latest.current
    setLoading(true)
    setError(null)
    try {
      const result = await balancesApi.overview(target === monthKey(new Date()) ? undefined : target)
      if (ticket === latest.current) setOverview(result)
    } catch (err) {
      if (ticket === latest.current) setError(err instanceof ApiRequestError ? err.message : 'Something went wrong. Please try again.')
    } finally {
      if (ticket === latest.current) setLoading(false)
    }
  }, [])

  useEffect(() => {
    void load(month)
  }, [load, month])

  useDataChanged(() => void load(month))

  const isCurrent = month === thisMonth
  const canGoBack = monthsBetween(month, thisMonth) < MAX_MONTHS_BACK
  const currencies = overview ? overview.totals.map((t) => t.currency) : []

  return (
    <div>
      <div className="page-header">
        <div>
          <h1>Balances</h1>
          <div className="page-subtitle">What is in each account, what you owe on cards, and where the month's spending came from</div>
        </div>
        <div className="month-nav" role="group" aria-label="Month">
          <button type="button" className="month-nav-btn" aria-label="Previous month" disabled={!canGoBack} onClick={() => setMonth(shiftMonth(month, -1))}>
            <ChevronIcon direction="left" />
          </button>
          <span className="month-nav-label" aria-live="polite">
            {monthTitle(month)}
          </span>
          <button type="button" className="month-nav-btn" aria-label="Next month" disabled={isCurrent} onClick={() => setMonth(shiftMonth(month, 1))}>
            <ChevronIcon direction="right" />
          </button>
        </div>
      </div>

      {error && (
        <div className="form-error-banner" role="alert" style={{ marginBottom: 16 }}>
          {error}{' '}
          <Button variant="secondary" small onClick={() => void load(month)}>
            Try again
          </Button>
        </div>
      )}

      {loading && !overview ? (
        <BalancesSkeleton />
      ) : overview && overview.accounts.length === 0 ? (
        <div className="empty-state">
          <p>Add an account with its current balance to see what is left in it, month by month.</p>
          <Link to="/accounts">Go to Accounts</Link>
        </div>
      ) : overview ? (
        <div className={loading ? 'is-refreshing' : undefined}>
          <Highlights items={overview.highlights} />
          {currencies.map((currency) => {
            const totals = overview.totals.find((t) => t.currency === currency)
            const accounts = overview.accounts.filter((a) => a.currency === currency)
            if (!totals) return null
            return (
              <section key={currency} className="balance-section">
                {currencies.length > 1 && <h2 className="balance-section-title">{currency} accounts</h2>}
                <CurrencySummary totals={totals} isCurrent={isCurrent} />
                {totals.accountsWithoutBalance > 0 && (
                  <div className="balance-footnote" style={{ marginBottom: 16 }}>
                    {totals.accountsWithoutBalance} account{totals.accountsWithoutBalance === 1 ? ' has' : 's have'} no balance entered and{' '}
                    {totals.accountsWithoutBalance === 1 ? 'is' : 'are'} left out of these totals.
                  </div>
                )}
                <div className="balance-grid">
                  {accounts.map((a) => (
                    <AccountBalanceCard key={a.id} account={a} isCurrent={isCurrent} />
                  ))}
                </div>
                <SpendByAccount accounts={accounts} currency={currency} />
              </section>
            )
          })}
        </div>
      ) : null}
    </div>
  )
}
