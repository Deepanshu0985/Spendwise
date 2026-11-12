import { useEffect, useState } from 'react'
import { ApiRequestError } from '../api/client'
import { assistantApi } from '../api/assistant'
import { statementsApi } from '../api/statements'
import { transactionsApi } from '../api/transactions'
import type { ChatProposal, ProposalApplyResult } from '../api/types'
import { notifyDataChanged } from '../lib/dataEvents'
import { formatCurrency, formatDate } from '../lib/format'
import { Button } from './ui/Button'

type Phase = 'pending' | 'applying' | 'applied' | 'undoing' | 'undone' | 'cancelled' | 'failed'

/**
 * A change the assistant prepared, for the person to review. It lists the exact rows; nothing has changed until Apply is
 * pressed, which is the person's own request to the server (the assistant has no way to press it). After applying, Undo puts
 * the rows back exactly.
 */
export function ProposalCard({ proposal }: { proposal: ChatProposal }) {
  const [phase, setPhase] = useState<Phase>('pending')
  const [result, setResult] = useState<ProposalApplyResult | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [expired, setExpired] = useState(() => new Date(proposal.expiresAt).getTime() <= Date.now())

  // The card stops offering Apply the moment it expires (the server refuses an expired one regardless).
  useEffect(() => {
    if (expired) return
    const timer = window.setTimeout(() => setExpired(true), Math.max(0, new Date(proposal.expiresAt).getTime() - Date.now()))
    return () => window.clearTimeout(timer)
  }, [expired, proposal.expiresAt])

  const what = [
    proposal.categoryName ? `Category: ${proposal.categoryName}` : null,
    proposal.merchantName ? `Merchant: ${proposal.merchantName}` : null,
  ]
    .filter(Boolean)
    .join(' · ')

  async function apply() {
    setError(null)
    setPhase('applying')
    try {
      setResult(await assistantApi.applyProposal(proposal.id))
      setPhase('applied')
      notifyDataChanged()
    } catch (err) {
      setError(err instanceof ApiRequestError ? err.message : 'Something went wrong. Nothing was changed.')
      setPhase('failed')
    }
  }

  async function cancel() {
    setError(null)
    try {
      await assistantApi.cancelProposal(proposal.id)
      setPhase('cancelled')
    } catch (err) {
      setError(err instanceof ApiRequestError ? err.message : 'Something went wrong. Please try again.')
    }
  }

  async function undo() {
    if (!result) return
    setError(null)
    setPhase('undoing')
    try {
      if (result.kind === 'STATEMENT' && result.stagedUndo && result.statementId) {
        await statementsApi.bulkRestore(result.statementId, result.stagedUndo)
      } else if (result.ledgerUndo) {
        await transactionsApi.bulkRestore(result.ledgerUndo)
      }
      setPhase('undone')
      notifyDataChanged()
    } catch (err) {
      setError(err instanceof ApiRequestError ? err.message : 'Could not undo - please try again.')
      setPhase('applied')
    }
  }

  const resolved = phase === 'applied' || phase === 'undoing' || phase === 'undone' || phase === 'cancelled'

  return (
    <div className="proposal-card" aria-label="Proposed change">
      <div className="proposal-head">
        <div className="proposal-title">Proposed change - not applied yet</div>
        <div className="proposal-what">{what}</div>
        <div className="proposal-scope">
          {proposal.rowCount} row{proposal.rowCount === 1 ? '' : 's'} in {proposal.scope}
          {proposal.rememberPayee ? ' · payees remembered for next time' : ''}
        </div>
      </div>

      <ul className="proposal-rows">
        {proposal.rows.map((row, i) => (
          <li key={i}>
            <span className="proposal-row-main">{row.description || 'No description'}</span>
            <span className="proposal-row-meta">
              {formatDate(row.date)} · {formatCurrency(row.amount, row.currency)} · now {row.currentCategory ?? 'no category'}
            </span>
          </li>
        ))}
        {proposal.moreRows > 0 && <li className="proposal-more">…and {proposal.moreRows} more</li>}
      </ul>
      {proposal.skippedWithSplits > 0 && (
        <div className="proposal-note">
          {proposal.skippedWithSplits} split across several categories {proposal.skippedWithSplits === 1 ? 'was' : 'were'} left out.
        </div>
      )}

      {error && <div className="form-error-banner">{error}</div>}

      {!resolved && phase !== 'applying' && expired && <div className="proposal-note">This change expired. Ask again to get a fresh one.</div>}
      {(phase === 'pending' || phase === 'applying' || phase === 'failed') && (
        <div className="proposal-actions">
          <Button small loading={phase === 'applying'} disabled={expired || phase === 'applying'} onClick={() => void apply()}>
            Apply to {proposal.rowCount} row{proposal.rowCount === 1 ? '' : 's'}
          </Button>
          <Button small variant="secondary" disabled={phase === 'applying'} onClick={() => void cancel()}>
            Cancel
          </Button>
        </div>
      )}
      {(phase === 'applied' || phase === 'undoing') && result && (
        <div className="proposal-actions">
          <span className="proposal-done">Applied to {result.changedCount} row{result.changedCount === 1 ? '' : 's'}.</span>
          <Button small variant="secondary" loading={phase === 'undoing'} disabled={phase === 'undoing'} onClick={() => void undo()}>
            Undo
          </Button>
        </div>
      )}
      {phase === 'undone' && <div className="proposal-done">Undone - the rows are back as they were.</div>}
      {phase === 'cancelled' && <div className="proposal-note">Cancelled. Nothing was changed.</div>}
    </div>
  )
}
