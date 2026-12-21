# PDF Statement Processing

```mermaid
flowchart LR
    A[Upload] --> B[Validate]
    B --> C[Secure Storage]
    C --> D[Extract Text]
    D -->|Text| F[Parse]
    D -->|Poor/None| E[OCR]
    E --> F
    F --> G[Detect Format]
    G --> H[Normalize]
    H --> I[Classify]
    I --> J[Duplicate Detection]
    J --> K[Confidence]
    K --> L[Review]
    L --> M[Confirm]
    M --> N[Canonical Transactions]
```

## Validation
Check MIME/signature, size, page limits, readability, encryption and malware scanning where available.

## Extraction
Use native text extraction first and OCR fallback for scanned documents.

## Parsing
Support configurable bank/format parsers and debit/credit conventions such as `₹1,200 DR`, `1,200 Debit`, negative values, UPI/POS/NEFT references.

Parsers are pluggable: each bank is one class implementing `StatementParser` (see `adding-a-bank.md`), discovered automatically and checked by a shared contract test. Currently implemented: HDFC Bank, SBI, Axis Bank, Bank of Baroda (two layouts: the net-banking export and the bob World mobile app), Ujjivan Small Finance Bank and Paytm Wallet; only Paytm Wallet, Bank of Baroda and Ujjivan have been verified against real statements. A PDF that is password-protected and forbids copying text is read normally once opened with its password. An unrecognized format returns `UNSUPPORTED_FILE` rather than attempting a best-effort parse. Additional formats are added post-MVP as real dogfood statements (Phase 8) prove out the format-detection approach.

## State Machine
`UPLOADED → PROCESSING → READY_FOR_REVIEW → IMPORTED`
Failure: `PROCESSING → FAILED`

Low-confidence rows are never silently imported.
