import { apiClient } from './client'
import type { BalanceOverview } from './types'

export const balancesApi = {
  /** month is yyyy-MM; leave it out for the current month. */
  overview: (month?: string) => apiClient.get<BalanceOverview>(month ? `/balances?month=${month}` : '/balances'),
}
