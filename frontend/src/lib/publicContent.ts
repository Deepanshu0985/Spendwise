// Words for the public pages (the landing page's questions and one page per supported statement format). Everything here must
// stay true to what the importers actually do: each bank's columns come from its reader in backend/.../infrastructure/pdf, and
// the limits (a text PDF, up to 10 MB, a password that is never kept) from the upload code. When a reader changes or a new bank
// is added, change this file with it, and add the page to public/sitemap.xml.

export interface BankGuide {
  slug: string
  name: string
  /** What the page is called in search results and as its heading. */
  pageTitle: string
  summary: string
  /** The columns the reader looks for, in the order the bank prints them. */
  columns: string[]
  layoutNote: string
  goodToKnow: string[]
}

export const BANKS: BankGuide[] = [
  {
    slug: 'hdfc-bank-statement',
    name: 'HDFC Bank',
    pageTitle: 'Import an HDFC Bank statement',
    summary:
      'Upload your HDFC Bank account statement as a PDF and Spendwise reads each row, so you can review it and add it to your spending, balances and budgets without typing anything in.',
    columns: ['Date', 'Narration', 'Chq/Ref No', 'Value Date', 'Withdrawal Amt', 'Deposit Amt', 'Closing Balance'],
    layoutNote:
      'Spendwise recognises HDFC Bank\u2019s account statement by this layout, where each transaction is one line with the date written day/month/year in two digits (for example 05/10/26).',
    goodToKnow: [
      'Money in the Withdrawal column is read as going out of the account, and money in the Deposit column as coming in.',
      'You see every row before anything is added, and can change a category, skip a row or correct a mistake first.',
    ],
  },
  {
    slug: 'sbi-statement',
    name: 'State Bank of India',
    pageTitle: 'Import a State Bank of India (SBI) statement',
    summary:
      'Upload your SBI account statement as a PDF. Spendwise reads each transaction, shows you the rows to check, and then adds them to your accounts and reports.',
    columns: ['Txn Date', 'Value Date', 'Description', 'Ref No./Cheque No.', 'Debit', 'Credit', 'Balance'],
    layoutNote:
      'SBI prints both a transaction date and a value date on every line. Spendwise uses the transaction date, written day-month-year (for example 05-10-2026).',
    goodToKnow: [
      'Debits are read as money out and credits as money in.',
      'Every row is shown to you to check before anything is added.',
    ],
  },
  {
    slug: 'axis-bank-statement',
    name: 'Axis Bank',
    pageTitle: 'Import an Axis Bank statement',
    summary:
      'Upload your Axis Bank account statement as a PDF and Spendwise turns its rows into transactions you can review, categorise and add in one go.',
    columns: ['Tran Date', 'Chq No', 'Particulars', 'Debit', 'Credit', 'Balance'],
    layoutNote: 'Axis Bank statements put one transaction on each line, with the date written day-month-year (for example 05-10-2026).',
    goodToKnow: [
      'Debits are read as money out and credits as money in.',
      'Rows are held for your review first. Nothing reaches your accounts until you confirm.',
    ],
  },
  {
    slug: 'bank-of-baroda-statement',
    name: 'Bank of Baroda',
    pageTitle: 'Import a Bank of Baroda statement (net banking or bob World app)',
    summary:
      'Spendwise reads both kinds of Bank of Baroda statement: the one you download from net banking and the one the bob World mobile app produces. They are different documents, and each has its own reader.',
    columns: ['Date', 'Narration', 'Amount', 'Running balance with Cr/Dr'],
    layoutNote:
      'The net banking statement shows each transaction as a date, narration lines that wrap, and one amount followed by the running balance. The bob World app statement has the columns Sr.No, transaction date, value date, description, cheque number, debit, credit and balance, with every heading also printed in Hindi.',
    goodToKnow: [
      'In the net banking statement there is only one amount per row, so Spendwise works out whether it was money in or out by comparing the running balance with the one before it, starting from the opening balance. Check the rows on the review screen.',
      'The bob World statement says plainly whether each amount is a debit or a credit, so nothing needs to be worked out.',
      'A bob World PDF that is marked as not allowing text to be copied still imports. Spendwise does not refuse a file for that.',
    ],
  },
  {
    slug: 'ujjivan-bank-statement',
    name: 'Ujjivan Small Finance Bank',
    pageTitle: 'Import an Ujjivan Small Finance Bank statement',
    summary:
      'Upload your Ujjivan Small Finance Bank account statement as a PDF. Spendwise reads the rows, you check them, and they are added to your accounts.',
    columns: ['Transaction date', 'Value date', 'Particular', 'Debit', 'Credit', 'Balance'],
    layoutNote:
      'Ujjivan statements show two dates for each transaction (transaction and value date, written day-month-year, for example 05-10-2026), then a narration that often wraps over two or three lines, then the amount and the running balance. The column headings repeat on every page.',
    goodToKnow: [
      'The PDF prints only one amount per row, so Spendwise works out whether it was money in or out by comparing the running balance with the one before it, starting from the opening balance in the statement\u2019s own summary. Check the rows on the review screen.',
      'The Ujjivan name does not appear as text in the PDF (the logo is a picture), so Spendwise recognises the statement by its layout and the bank\u2019s IFSC code.',
      'UPI narrations are shown by the payee name the bank prints, which the bank sometimes cuts short. The UPI reference is kept, so the same payment is spotted if it also appears in a Paytm or other bank statement.',
      'Nothing is added until you review the rows and confirm.',
    ],
  },
  {
    slug: 'paytm-upi-statement',
    name: 'Paytm',
    pageTitle: 'Import a Paytm UPI payment history',
    summary:
      'Upload the Passbook Payments History you export from Paytm. Spendwise reads each UPI payment, so Paytm spending sits next to your bank accounts in one place.',
    columns: ['Date and time', 'Paid to / received from', 'UPI ID', 'UPI Ref No', 'Tag', 'Bank and account used', 'Amount with a + or \u2212 sign'],
    layoutNote:
      'This is Paytm\u2019s UPI payments history, not a bank statement. Each payment takes several lines in the PDF. The dates have no year, so Spendwise takes the year from the date range printed at the top of the statement.',
    goodToKnow: [
      'The + or \u2212 in front of each amount tells Spendwise whether money came in or went out.',
      'A payment with no sign on its amount is a move between your own accounts, such as adding money to UPI Lite. Paytm leaves these out of its own totals, and so does Spendwise.',
      'Each payment names the bank account behind it. On the review screen you tell Spendwise which of your accounts each one belongs to.',
      'If you also import the bank statement of an account Paytm paid from, the same payment can appear in both. Import one of them for any period, not both.',
    ],
  },
]

export interface FaqItem {
  question: string
  answer: string
}

export const FAQ: FaqItem[] = [
  {
    question: 'Which banks can I import statements from?',
    answer:
      'HDFC Bank, State Bank of India, Axis Bank, Bank of Baroda (net banking and the bob World app), Ujjivan Small Finance Bank, and Paytm\u2019s UPI payment history. Spendwise recognises the bank from the layout of the PDF, so you do not have to say which it is.',
  },
  {
    question: 'Can I import credit card statements?',
    answer:
      'Not yet. Statement import reads bank account PDFs and Paytm\u2019s UPI history. You can still add a credit card, enter what you owe and its limit, and record its spending by hand. The Balances tab then shows what you owe each month and how much of the limit is used.',
  },
  {
    question: 'Does Spendwise connect to my bank account?',
    answer:
      'No. It never logs in to your bank. You upload a statement you downloaded yourself, or type transactions in, so you stay in control of what it sees.',
  },
  {
    question: 'What happens to the statement I upload?',
    answer:
      'The PDF is read to pull out its transactions, and the file is deleted as soon as you confirm the import. Before you confirm, you review every row. The privacy policy lists exactly what is kept and for how long.',
  },
  {
    question: 'My statement has a password. Will it work?',
    answer:
      'Yes. Type the password when you upload. It is used once to open the file, and it is never saved or shown again.',
  },
  {
    question: 'Can I upload a scanned or photographed statement?',
    answer:
      'No. The PDF must contain real text, which is what you get when you download it from your bank. A photo or a scan of a printout cannot be read. Files can be up to 10 MB.',
  },
  {
    question: 'How does it know what is left in each account?',
    answer:
      'You enter one balance and the date it was true for. After that, Spendwise moves it with each transaction you confirm, so correcting or deleting a transaction corrects every month. An account with no balance entered is shown as having none, never as zero.',
  },
  {
    question: 'Can the assistant change my data?',
    answer:
      'It can prepare a change, such as putting several payments in one category, and show you exactly which rows it would touch. Nothing changes until you press Apply yourself.',
  },
  {
    question: 'Can I take my data out or delete it?',
    answer:
      'Yes. From Settings you can export everything stored about you, or delete your account and all of it.',
  },
  {
    question: 'My bank is not on the list. What can I do?',
    answer:
      'Add transactions by hand, or several at a time. Statement readers are written one layout at a time, so a bank that is missing today needs its own.',
  },
]
