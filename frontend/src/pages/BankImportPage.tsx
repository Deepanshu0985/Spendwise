import { Link, Navigate, useParams } from 'react-router-dom'
import { LandingShell } from '../components/LandingShell'
import { BANKS } from '../lib/publicContent'
import { usePageMeta } from '../lib/pageMeta'

const STEPS = [
  ['Download the statement', 'Get the account statement as a PDF from your bank\u2019s net banking or app. It needs to be the PDF itself, not a photo or a scan of a printout.'],
  ['Upload it in Spendwise', 'On the Statements page choose the account it belongs to and pick the file. If the PDF has a password, type it there. It is used once to open the file and never saved.'],
  ['Review, then confirm', 'Every row is listed first. Fix a category, skip a row or set several at once, then confirm. The PDF is deleted when you do, and your balances, spending and budgets update.'],
] as const

/** One public page per supported statement format: what is read, how to import it, what to know. Written to be found by search. */
export function BankImportPage() {
  const { slug } = useParams()
  const bank = BANKS.find((b) => b.slug === slug)
  usePageMeta(
    bank ? `${bank.pageTitle} - Spendwise` : 'Spendwise',
    bank ? bank.summary : 'Spendwise is a personal finance app for India.',
    bank ? `/import/${bank.slug}` : '/',
  )

  if (!bank) {
    return <Navigate to="/" replace />
  }

  return (
    <LandingShell>
      <article className="bank-page">
        <nav className="bank-crumbs" aria-label="Breadcrumb">
          <Link to="/" className="landing-link">
            Spendwise
          </Link>{' '}
          / Import statements
        </nav>
        <h1>{bank.pageTitle} into Spendwise</h1>
        <p className="landing-lead bank-lead">{bank.summary}</p>
        <div className="landing-cta bank-cta">
          <Link to="/register" className="landing-button">
            Create an account
          </Link>
          <Link to="/login" className="landing-button landing-button-quiet">
            Log in
          </Link>
        </div>

        <section>
          <h2>What Spendwise reads in {bank.name} statements</h2>
          <p>{bank.layoutNote}</p>
          <ul className="bank-columns" aria-label="Columns read">
            {bank.columns.map((column) => (
              <li key={column}>{column}</li>
            ))}
          </ul>
        </section>

        <section>
          <h2>How to import it</h2>
          <ol className="landing-steps bank-steps">
            {STEPS.map(([title, text]) => (
              <li key={title}>
                <strong>{title}</strong>
                <span>{text}</span>
              </li>
            ))}
          </ol>
        </section>

        <section>
          <h2>Good to know</h2>
          <ul className="bank-notes">
            {bank.goodToKnow.map((note) => (
              <li key={note}>{note}</li>
            ))}
            <li>The PDF can be up to 10 MB and must contain real text, which is what your bank&rsquo;s own download gives you.</li>
            <li>
              Spendwise never logs in to your bank. You upload the file yourself, and the <Link to="/privacy">privacy policy</Link> says
              what is kept.
            </li>
          </ul>
        </section>

        <section>
          <h2>Other statements you can import</h2>
          <ul className="bank-others">
            {BANKS.filter((b) => b.slug !== bank.slug).map((other) => (
              <li key={other.slug}>
                <Link to={`/import/${other.slug}`}>{other.name}</Link>
              </li>
            ))}
          </ul>
        </section>
      </article>
    </LandingShell>
  )
}
