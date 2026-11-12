import { useSyncExternalStore } from 'react'

// What the screen has open that the assistant may need to know about. Only the statement open for review today: it is what
// "these rows" or "this statement" refers to. It is a hint, not trusted: the server checks it belongs to the person.
let openStatementId: string | null = null
const listeners = new Set<() => void>()

export function setOpenStatement(id: string | null): void {
  if (openStatementId === id) return
  openStatementId = id
  listeners.forEach((listener) => listener())
}

export function getOpenStatement(): string | null {
  return openStatementId
}

export function useOpenStatement(): string | null {
  return useSyncExternalStore(
    (listener) => {
      listeners.add(listener)
      return () => listeners.delete(listener)
    },
    getOpenStatement,
    () => null,
  )
}
