import { useCallback, useEffect, useRef, useState } from 'react'
import { isFresh, peekCached, putCached } from './queryCache'
import { useDataChanged } from './dataEvents'

export interface CachedQuery<T> {
  /** The latest data for this key, from the cache at once if the page was visited before. Undefined only until the first load. */
  data: T | undefined
  /** `data` is for this exact key (not left over from a previous month or filter): safe to show without a skeleton. */
  ready: boolean
  /** Changes what is shown (an edit made on the page); the change is also written to the cache. */
  setData: (next: T | undefined | ((current: T | undefined) => T | undefined)) => void
  /** A request is in flight. With data already showing this is a quiet refresh, not an empty page. */
  loading: boolean
  error: string | null
  /** Loads again now, whatever the cache says. */
  reload: () => void
}

/**
 * Loads data for a page and keeps it in the cache under `key`. Returning to a page shows what it showed last time immediately and
 * refreshes it behind (unless it was loaded in the last few seconds and nothing has changed). A changed key (a different month or
 * filter) shows that key's cached data if there is any, otherwise keeps the previous data on screen while the new one loads.
 */
export function useCachedQuery<T>(key: string, fetcher: () => Promise<T>, errorMessage: string): CachedQuery<T> {
  const [data, setDataState] = useState<T | undefined>(() => peekCached<T>(key))
  const [loading, setLoading] = useState(() => !isFresh(key))
  const [error, setError] = useState<string | null>(null)
  const [refetchTick, setRefetchTick] = useState(0)
  const forceRef = useRef(false)
  const fetcherRef = useRef(fetcher)
  const keyRef = useRef(key)

  useEffect(() => {
    fetcherRef.current = fetcher
    keyRef.current = key
  })

  useEffect(() => {
    let cancelled = false
    const cached = peekCached<T>(key)
    if (cached !== undefined) setDataState(cached)
    const force = forceRef.current
    forceRef.current = false
    if (!force && cached !== undefined && isFresh(key)) {
      setLoading(false)
      setError(null)
      return
    }
    setLoading(true)
    setError(null)
    const startedAt = Date.now()
    fetcherRef.current()
      .then((value) => {
        if (cancelled) return
        putCached(key, value, startedAt)
        setDataState(value)
      })
      .catch(() => {
        if (!cancelled) setError(errorMessage)
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })
    return () => {
      cancelled = true
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, refetchTick])

  const reload = useCallback(() => {
    forceRef.current = true
    setRefetchTick((tick) => tick + 1)
  }, [])

  // Something outside the page changed the person's data (an approved assistant change): load again.
  useDataChanged(reload)

  const setData = useCallback((next: T | undefined | ((current: T | undefined) => T | undefined)) => {
    setDataState((current) => {
      const value = typeof next === 'function' ? (next as (c: T | undefined) => T | undefined)(current) : next
      if (value !== undefined) putCached(keyRef.current, value)
      return value
    })
  }, [])

  const cachedNow = peekCached<T>(key)
  return { data: cachedNow ?? data, ready: cachedNow !== undefined, setData, loading, error, reload }
}

