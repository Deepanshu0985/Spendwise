import { useEffect } from 'react'

/** The address the site is published at: used for the canonical link, so a staging copy never competes with it in search. */
export const SITE_URL = 'https://spendwise-frontend-sand.vercel.app'

function setMeta(selector: string, create: () => HTMLElement, attribute: string, value: string) {
  let element = document.head.querySelector<HTMLElement>(selector)
  if (!element) {
    element = create()
    document.head.appendChild(element)
  }
  element.setAttribute(attribute, value)
}

/**
 * Gives a public page its own title, description and canonical address for search results and shared links. The page is a
 * single-page app, so these are set when it opens; the first set (the home page's) is also written into index.html so a
 * crawler that reads only the raw HTML still sees it.
 */
export function usePageMeta(title: string, description: string, path: string) {
  useEffect(() => {
    document.title = title
    const meta = (name: string, property = false) => {
      const key = property ? 'property' : 'name'
      return { selector: `meta[${key}="${name}"]`, create: () => { const m = document.createElement('meta'); m.setAttribute(key, name); return m } }
    }
    const description_ = meta('description')
    setMeta(description_.selector, description_.create, 'content', description)
    for (const [name, value] of [['og:title', title], ['og:description', description], ['og:url', SITE_URL + path]] as const) {
      const m = meta(name, true)
      setMeta(m.selector, m.create, 'content', value)
    }
    setMeta('link[rel="canonical"]', () => { const l = document.createElement('link'); l.setAttribute('rel', 'canonical'); return l }, 'href', SITE_URL + path)
  }, [title, description, path])
}
