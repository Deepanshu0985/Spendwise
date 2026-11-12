import { useEffect, useRef } from 'react'

const EVENT = 'spendwise-data-changed'

/** Something outside a page's own controls changed the person's data (for example an approved assistant change): pages refetch. */
export function notifyDataChanged(): void {
  window.dispatchEvent(new Event(EVENT))
}

export function useDataChanged(callback: () => void): void {
  const latest = useRef(callback)
  useEffect(() => {
    latest.current = callback
  }, [callback])
  useEffect(() => {
    const handler = () => latest.current()
    window.addEventListener(EVENT, handler)
    return () => window.removeEventListener(EVENT, handler)
  }, [])
}
