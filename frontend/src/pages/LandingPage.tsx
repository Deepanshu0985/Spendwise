import { Link, Navigate } from 'react-router-dom'
import { useAuth } from '../auth/AuthContext'
import { LandingShell } from '../components/LandingShell'
import { BANKS, FAQ } from '../lib/publicContent'
import { usePageMeta } from '../lib/pageMeta'

// Everything written here describes what the product does today. Keep it that way: a landing page that promises a bank or a
// feature that is not built is worse than none. The page shows at once for everyone (a crawler or a first visit must not wait
// on the sign-in check); a person who is already signed in is sent on to the dashboard.

const TITLE = 'Spendwise - Track spending, balances and budgets from your bank statements'
const DESCRIPTION =
  'Spendwise is a personal finance app for India. Import HDFC, SBI, Axis, Bank of Baroda, Ujjivan and Paytm statements, see what is left in each account and what you owe on credit cards, set budgets and goals, and ask an assistant about your own money.'

const FEATURES = [
  {
    title: 'Import your bank statements',
    text: 'Upload a PDF statement from HDFC Bank, State Bank of India, Axis Bank, Bank of Baroda, Ujjivan or Paytm. Spendwise reads the transactions, you review them, and only then are they added. Password-protected statements work too. You can also add transactions by hand.',
  },
  {
    title: 'See what is left in every account',
    text: 'Enter a balance once and Spendwise keeps it current from your transactions. The Balances tab shows, month by month, what each account holds, what you owe on each credit card, how much of the limit is used and which account the spending came from.',
  },
  {
    title: 'Know where the money goes',
    text: 'Spending by category and merchant, month against month, with transfers and credit card payments kept out so they never count as spending. Select several rows and categorise them in one go.',
  },
  {
    title: 'Budgets, goals and recurring payments',
    text: 'Set a monthly budget and see how close you are to it. Save towards a goal. Spendwise spots the payments that repeat, like subscriptions and rent, so nothing surprises you.',
  },
  {
    title: 'Ask the assistant about your own money',
    text: 'Ask "how much did I spend on food last month?" or "how much do I owe on my card?" Every figure comes from your own records, not from a guess. It can prepare category changes for you, but nothing changes until you press Apply.',
  },
  {
    title: 'Your data stays yours',
    text: 'Each person sees only their own records, enforced in the database. Export everything you have stored, or delete your account and all of it, whenever you like. Read the privacy policy for exactly what is kept.',
  },
] as const

const STEPS = [
  ['Add your accounts', 'Bank accounts, credit cards, cash and wallets, each with the balance you have today.'],
  ['Import or add transactions', 'Upload a statement and review what was found, or type a transaction in.'],
  ['Watch it add up', 'Balances, spending, budgets and goals update as you go.'],
] as const

export function LandingPage() {
  const { status } = useAuth()
  usePageMeta(TITLE, DESCRIPTION, '/')

  if (status === 'authenticated') {
    return <Navigate to="/dashboard" replace />
  }

  return (
    <LandingShell>
      <section className="landing-hero">
        <h1>Know where every rupee goes, and what is left in each account.</h1>
        <p className="landing-lead">
          Spendwise turns your bank statements, and the spending on your cards, into a clear picture of your spending, balances,
          budgets and goals. Built for India: rupees, Indian bank statement formats, and a private place for your own numbers.
        </p>
        <div className="landing-cta">
          <Link to="/register" className="landing-button">
            Create an account
          </Link>
          <Link to="/login" className="landing-button landing-button-quiet">
            Log in
          </Link>
        </div>
      </section>

      <section className="landing-section" aria-labelledby="features-title">
        <h2 id="features-title">What you can do with Spendwise</h2>
        <div className="landing-grid">
          {FEATURES.map((feature) => (
            <article className="landing-card" key={feature.title}>
              <h3>{feature.title}</h3>
              <p>{feature.text}</p>
            </article>
          ))}
        </div>
      </section>

      <section className="landing-section" aria-labelledby="steps-title">
        <h2 id="steps-title">Up and running in three steps</h2>
        <ol className="landing-steps">
          {STEPS.map(([title, text]) => (
            <li key={title}>
              <strong>{title}</strong>
              <span>{text}</span>
            </li>
          ))}
        </ol>
      </section>

      <section className="landing-section" aria-labelledby="banks-title">
        <h2 id="banks-title">Statements you can import</h2>
        <ul className="landing-banks">
          {BANKS.map((bank) => (
            <li key={bank.slug}>
              <Link to={`/import/${bank.slug}`}>{bank.name}</Link>
            </li>
          ))}
        </ul>
        <p className="landing-banks-note">Bank account statements as PDFs. Every bank has its own page showing what is read.</p>
      </section>

      <section className="landing-section" aria-labelledby="faq-title">
        <h2 id="faq-title">Questions people ask</h2>
        <div className="landing-faq">
          {FAQ.map((item) => (
            <details key={item.question}>
              <summary>{item.question}</summary>
              <p>{item.answer}</p>
            </details>
          ))}
        </div>
      </section>

      <section className="landing-section landing-final">
        <h2>Start with one account</h2>
        <p>It takes a couple of minutes to add an account and see your first month.</p>
        <Link to="/register" className="landing-button">
          Create an account
        </Link>
      </section>
    </LandingShell>
  )
}
