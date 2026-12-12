import { apiClient } from './client'
import type { Account, AccountType } from './types'

export interface CreateAccountRequest {
  name: string
  accountType: AccountType
  institutionName?: string
  last4?: string
  currency: string
  /** What is in the account now (for a credit card: what is owed). Optional: it can be added later. */
  currentBalance?: number
  /** The date the balance is true for; the server uses today when it is left out. */
  balanceAsOf?: string
  /** Credit cards only. */
  creditLimit?: number
}

export interface UpdateAccountRequest {
  name: string
  institutionName?: string
  last4?: string
  currentBalance?: number
  balanceAsOf?: string
  creditLimit?: number
  removeCreditLimit?: boolean
}

export const accountsApi = {
  list: () => apiClient.get<Account[]>('/accounts'),
  create: (body: CreateAccountRequest) => apiClient.post<Account>('/accounts', body),
  update: (id: string, body: UpdateAccountRequest) => apiClient.put<Account>(`/accounts/${id}`, body),
  deactivate: (id: string) => apiClient.delete<void>(`/accounts/${id}`),
}
