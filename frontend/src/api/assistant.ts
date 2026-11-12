import { apiClient } from './client'
import type { AiStatus, AssistantReply, AssistantTurn, ProposalApplyResult } from './types'

export const assistantApi = {
  status: () => apiClient.get<AiStatus>('/ai/status'),
  // The server stores nothing: the whole conversation (at most ten turns) is sent each time. statementId tells the assistant which
  // statement is open for review, so "these rows" can mean it; the server checks it belongs to the person.
  chat: (messages: AssistantTurn[], statementId?: string | null) =>
    apiClient.post<AssistantReply>('/ai/chat', { messages, ...(statementId ? { context: { statementId } } : {}) }),
  // The person's own decision about a change the assistant prepared; the assistant itself cannot make these calls.
  applyProposal: (id: string) => apiClient.post<ProposalApplyResult>(`/ai/proposals/${id}/apply`, {}),
  cancelProposal: (id: string) => apiClient.post<void>(`/ai/proposals/${id}/cancel`, {}),
}
