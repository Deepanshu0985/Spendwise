import { useState } from 'react'
import type { FormEvent } from 'react'
import { accountsApi } from '../api/accounts'
import { ApiRequestError } from '../api/client'
import type { Account, AccountType } from '../api/types'
import { BankIcon, PlusIcon } from '../components/icons'
import { Button } from '../components/ui/Button'
import { Field } from '../components/ui/Field'
import { Modal } from '../components/ui/Modal'
import { SelectField } from '../components/ui/SelectField'
import { useReferenceData } from '../data/ReferenceDataContext'
import { ACCOUNT_TYPE_LABELS, colorForKey } from '../lib/labels'
import { AccountGridSkeleton } from '../components/ui/Skeletons'
import { formatCurrency, formatDate, today } from '../lib/format'

const ACCOUNT_TYPES: AccountType[] = ['BANK', 'CREDIT_CARD', 'CASH', 'WALLET', 'OTHER']
const CURRENCIES = ['INR', 'USD', 'EUR', 'GBP']

interface AccountFormState {
  name: string
  accountType: AccountType
  institutionName: string
  last4: string
  currency: string
  /** Text so a half-typed number is never rewritten under the person's fingers; parsed on save. */
  balance: string
  balanceAsOf: string
  creditLimit: string
}

const EMPTY_FORM: AccountFormState = {
  name: '',
  accountType: 'BANK',
  institutionName: '',
  last4: '',
  currency: 'INR',
  balance: '',
  balanceAsOf: '',
  creditLimit: '',
}

function numberText(value: number | null): string {
  return value === null || value === undefined ? '' : String(value)
}

function parseAmount(text: string): number | undefined {
  const trimmed = text.trim()
  if (trimmed === '') return undefined
  const value = Number(trimmed)
  return Number.isFinite(value) ? value : undefined
}

export function AccountsPage() {
  const { accounts, loading, refreshAccounts } = useReferenceData()
  const [modal, setModal] = useState<'create' | Account | null>(null)
  const [form, setForm] = useState<AccountFormState>(EMPTY_FORM)
  const [error, setError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [pendingId, setPendingId] = useState<string | null>(null)
  // What the edit form was opened with, to send a balance or limit only when the person actually changed it.
  const [opened, setOpened] = useState<AccountFormState>(EMPTY_FORM)

  function openCreate() {
    setForm({ ...EMPTY_FORM, balanceAsOf: today() })
    setOpened(EMPTY_FORM)
    setError(null)
    setModal('create')
  }

  function openEdit(account: Account) {
    const state: AccountFormState = {
      name: account.name,
      accountType: account.accountType,
      institutionName: account.institutionName ?? '',
      last4: account.last4 ?? '',
      currency: account.currency,
      balance: numberText(account.currentBalance),
      balanceAsOf: today(),
      creditLimit: numberText(account.creditLimit),
    }
    setForm(state)
    setOpened(state)
    setError(null)
    setModal(account)
  }

  async function handleSubmit(e: FormEvent) {
    e.preventDefault()
    setError(null)
    setSubmitting(true)
    try {
      const isCard = (modal === 'create' ? form.accountType : modal ? modal.accountType : form.accountType) === 'CREDIT_CARD'
      const balance = parseAmount(form.balance)
      if (form.balance.trim() !== '' && balance === undefined) {
        setError(`Enter ${isCard ? 'the amount you owe' : 'the balance'} as a number, like 12500.50.`)
        return
      }
      const limit = parseAmount(form.creditLimit)
      if (isCard && form.creditLimit.trim() !== '' && (limit === undefined || limit <= 0)) {
        setError('Enter the credit limit as a number above zero, like 100000.')
        return
      }
      if (modal === 'create') {
        await accountsApi.create({
          name: form.name,
          accountType: form.accountType,
          institutionName: form.institutionName || undefined,
          last4: form.last4 || undefined,
          currency: form.currency,
          currentBalance: balance,
          balanceAsOf: balance === undefined ? undefined : form.balanceAsOf || undefined,
          creditLimit: isCard ? limit : undefined,
        })
      } else if (modal) {
        const balanceChanged = form.balance !== opened.balance
        const limitChanged = isCard && form.creditLimit !== opened.creditLimit
        await accountsApi.update(modal.id, {
          name: form.name,
          institutionName: form.institutionName || undefined,
          last4: form.last4 || undefined,
          currentBalance: balanceChanged ? balance : undefined,
          balanceAsOf: balanceChanged && balance !== undefined ? form.balanceAsOf || undefined : undefined,
          creditLimit: limitChanged ? limit : undefined,
          removeCreditLimit: limitChanged && limit === undefined ? true : undefined,
        })
      }
      await refreshAccounts()
      setModal(null)
    } catch (err) {
      setError(err instanceof ApiRequestError ? err.message : 'Something went wrong. Please try again.')
    } finally {
      setSubmitting(false)
    }
  }

  async function handleDeactivate(account: Account) {
    if (!window.confirm(`Deactivate "${account.name}"? You can still see its past transactions.`)) return
    setPendingId(account.id)
    try {
      await accountsApi.deactivate(account.id)
      await refreshAccounts()
    } finally {
      setPendingId(null)
    }
  }

  const activeCount = accounts.filter((a) => a.active).length
  const currencies = new Set(accounts.map((a) => a.currency))

  return (
    <div>
      <div className="page-header">
        <div>
          <h1>Accounts</h1>
          <div className="page-subtitle">
            {accounts.length} account{accounts.length === 1 ? '' : 's'} &middot; {currencies.size} currenc
            {currencies.size === 1 ? 'y' : 'ies'} &middot; {activeCount} active
          </div>
        </div>
        <Button onClick={openCreate}>
          <PlusIcon />
          Add account
        </Button>
      </div>

      {loading ? (
        <AccountGridSkeleton label="Loading accounts" />
      ) : (
        <div className="accounts-grid">
          {accounts.map((account) => (
            <div className="account-card" key={account.id}>
              <div className="account-card-top">
                <div className="account-icon" style={{ background: colorForKey(account.accountType) }}>
                  <BankIcon size={20} />
                </div>
                <span className={`badge ${account.active ? 'positive' : ''}`}>{account.active ? 'Active' : 'Inactive'}</span>
              </div>
              <div>
                <div className="account-name">{account.name}</div>
                <div className="account-meta">
                  {account.institutionName ? `${account.institutionName} · ` : ''}
                  {ACCOUNT_TYPE_LABELS[account.accountType]}
                </div>
              </div>
              <AccountStanding account={account} onSet={() => openEdit(account)} />
              <div className="account-card-footer">
                <div className="account-number">{account.last4 ? `•••• ${account.last4}` : 'No card'}</div>
                <span className="badge">{account.currency}</span>
              </div>
              <div className="account-actions">
                <Button variant="secondary" small style={{ flex: 1 }} onClick={() => openEdit(account)}>
                  Edit
                </Button>
                {account.active && (
                  <Button
                    variant="danger"
                    small
                    style={{ flex: 1 }}
                    disabled={pendingId === account.id}
                    onClick={() => void handleDeactivate(account)}
                  >
                    {pendingId === account.id ? 'Deactivating…' : 'Deactivate'}
                  </Button>
                )}
              </div>
            </div>
          ))}

          <button type="button" className="add-account-card" onClick={openCreate}>
            <PlusIcon size={26} />
            Add another account
          </button>
        </div>
      )}

      {modal && (
        <Modal title={modal === 'create' ? 'Add account' : 'Edit account'} onClose={() => setModal(null)}>
          <form onSubmit={(e) => void handleSubmit(e)} style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
            {error && <div className="form-error-banner">{error}</div>}
            <Field
              label="Account name"
              required
              value={form.name}
              onChange={(e) => setForm({ ...form, name: e.target.value })}
              placeholder="HDFC Card"
            />
            {modal === 'create' && (
              <>
                <SelectField
                  label="Account type"
                  value={form.accountType}
                  onChange={(e) => setForm({ ...form, accountType: e.target.value as AccountType })}
                >
                  {ACCOUNT_TYPES.map((t) => (
                    <option key={t} value={t}>
                      {ACCOUNT_TYPE_LABELS[t]}
                    </option>
                  ))}
                </SelectField>
                <SelectField label="Currency" value={form.currency} onChange={(e) => setForm({ ...form, currency: e.target.value })}>
                  {CURRENCIES.map((c) => (
                    <option key={c} value={c}>
                      {c}
                    </option>
                  ))}
                </SelectField>
              </>
            )}
            <div className="field-row">
              <Field
                label="Institution (optional)"
                value={form.institutionName}
                onChange={(e) => setForm({ ...form, institutionName: e.target.value })}
                placeholder="HDFC Bank"
              />
              <Field
                label="Last 4 digits (optional)"
                maxLength={4}
                value={form.last4}
                onChange={(e) => setForm({ ...form, last4: e.target.value.replace(/\D/g, '') })}
                placeholder="4521"
              />
            </div>
            <BalanceFields
              accountType={modal === 'create' ? form.accountType : modal.accountType}
              currency={modal === 'create' ? form.currency : modal.currency}
              form={form}
              onChange={setForm}
              editing={modal !== 'create'}
            />
            <div className="modal-actions">
              <Button type="button" variant="secondary" onClick={() => setModal(null)}>
                Cancel
              </Button>
              <Button type="submit" disabled={submitting}>
                {submitting ? 'Saving…' : modal === 'create' ? 'Add account' : 'Save changes'}
              </Button>
            </div>
          </form>
        </Modal>
      )}
    </div>
  )
}

/** What an account holds today, on its card: money for a bank/cash/wallet account, the amount owed (and what is left) for a card. */
function AccountStanding({ account, onSet }: { account: Account; onSet: () => void }) {
  const isCard = account.accountType === 'CREDIT_CARD'
  if (!account.hasBalance || account.currentBalance === null) {
    return (
      <button type="button" className="account-standing account-standing-empty" onClick={onSet}>
        {isCard ? 'Add what you owe to see your available credit' : 'Add a balance to track what is left'}
      </button>
    )
  }
  return (
    <div className="account-standing">
      <div className="summary-label">{isCard ? 'You owe' : 'Balance'}</div>
      <div className="account-standing-value">{formatCurrency(account.currentBalance, account.currency)}</div>
      {isCard && account.creditLimit !== null && (
        <div className="account-standing-note">
          {account.availableCredit === null
            ? 'Limit '
            : account.availableCredit >= 0
              ? `${formatCurrency(account.availableCredit, account.currency)} available of `
              : `${formatCurrency(-account.availableCredit, account.currency)} over the limit of `}
          {formatCurrency(account.creditLimit, account.currency)}
          {account.utilizationPercent !== null ? ` · ${Math.round(account.utilizationPercent)}% used` : ''}
        </div>
      )}
      {account.balanceAsOf && <div className="account-standing-note">Counted from {formatDate(account.balanceAsOf)}, updated with every transaction</div>}
    </div>
  )
}

/** The optional money section of the account form. Skipping it is fine: it can be added later from here. */
function BalanceFields({
  accountType,
  currency,
  form,
  onChange,
  editing,
}: {
  accountType: AccountType
  currency: string
  form: AccountFormState
  onChange: (next: AccountFormState) => void
  editing: boolean
}) {
  const isCard = accountType === 'CREDIT_CARD'
  return (
    <fieldset className="form-section">
      <legend>{isCard ? 'What you owe' : 'Balance'} (optional)</legend>
      <div className="field-row">
        <Field
          label={isCard ? `Amount you owe right now (${currency})` : `Current balance (${currency})`}
          type="number"
          inputMode="decimal"
          step="0.01"
          value={form.balance}
          onChange={(e) => onChange({ ...form, balance: e.target.value })}
          placeholder={isCard ? '0' : '25000'}
        />
        <Field
          label="As of"
          type="date"
          max={today()}
          value={form.balanceAsOf}
          onChange={(e) => onChange({ ...form, balanceAsOf: e.target.value })}
        />
      </div>
      {isCard && (
        <Field
          label={`Credit limit (${currency})`}
          type="number"
          inputMode="decimal"
          step="0.01"
          min="0.01"
          value={form.creditLimit}
          onChange={(e) => onChange({ ...form, creditLimit: e.target.value })}
          placeholder="100000"
        />
      )}
      <p className="form-hint">
        {isCard
          ? 'With this we can show what you owe each month and how much of your limit is used. Leave it empty to skip.'
          : 'With this we can show what is left in the account, month by month. Leave it empty to skip.'}
        {editing ? ' Changing it re-counts from the date you pick.' : ''}
      </p>
    </fieldset>
  )
}
