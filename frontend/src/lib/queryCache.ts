// What each page last fetched, kept in memory for the life of the tab, so going back to a page shows its last data at once while
// a fresh copy loads behind it (stale-while-revalidate) instead of starting from an empty skeleton every time.
//
// Correctness rules:
//  - Nothing survives a change of person: the cache is emptied whenever the signed-in user changes or signs out (AuthContext).
//  - Any change the app makes to the person's data (every call except a few read-like POSTs, see api/client.ts) marks everything
//    stale, so the next visit refetches even if it was loaded a moment ago.
//  - Shown data is never trusted past FRESH_MS: after that the page refetches on its next visit, still showing the old data
//    meanwhile.

interface Entry {
  value: unknown
  at: number
}

const FRESH_MS = 30_000
const MAX_ENTRIES = 80

const entries = new Map<string, Entry>()
let invalidatedAt = 0

export function peekCached<T>(key: string): T | undefined {
  return entries.get(key)?.value as T | undefined
}

/** Loaded recently and nothing has changed since: no need to ask the server again on this visit. */
export function isFresh(key: string): boolean {
  const entry = entries.get(key)
  return !!entry && entry.at > invalidatedAt && Date.now() - entry.at < FRESH_MS
}

/** `at` is when the request that produced the value was sent: a change made while it was in flight must still make it stale. */
export function putCached(key: string, value: unknown, at: number = Date.now()): void {
  entries.delete(key)
  entries.set(key, { value, at })
  if (entries.size > MAX_ENTRIES) {
    const oldest = entries.keys().next().value
    if (oldest !== undefined) entries.delete(oldest)
  }
}

/** The person's data changed: keep what is cached for an instant display, but refetch it on the next visit. */
export function invalidateCache(): void {
  invalidatedAt = Date.now()
}

/** A different person (or nobody) is using the app: forget everything. */
export function clearCache(): void {
  entries.clear()
  invalidatedAt = Date.now()
}
