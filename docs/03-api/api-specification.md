# API Specification

Base path: `/api/v1`

## Auth
`POST /auth/register`, `POST /auth/login`, `GET /auth/google/config` (public; `{enabled, clientId}` so the login page knows whether to draw the Google button), `POST /auth/google` (body `{credential}`, the ID token from the Sign in with Google button; signs in or creates the account, 401 for an invalid token, 503 `FEATURE_UNAVAILABLE` when not configured), `POST /auth/logout`, `GET /auth/sessions`, `DELETE /auth/sessions`, `POST /auth/password-reset`, `POST /auth/password-reset/confirm`, `POST /statements/{id}/transactions/bulk` (body `{rowIds (1-500), categoryId?, merchantId?, rememberPayee}`, at least one of category or merchant; sets it on the chosen rows of a statement awaiting review, all or nothing: a row that is not the person's or not in this statement is a 404 and nothing changes; returns every row of the statement, the number changed and an `undo` snapshot), `POST /statements/{id}/transactions/bulk-restore` (body: that `undo`, sent back unchanged; also forgets payee rules the change created and restores ones it updated), `POST /transactions/bulk` (body `{transactionIds (1-500), categoryId?, merchantId?}`; transactions divided across categories are skipped and counted as `skippedWithSplits`; a transaction that is not the person's or is deleted is a 404 and nothing changes) and `POST /transactions/bulk-restore`, `GET /users/me` (also `hasPassword` and `googleLinked`), `GET /users/me/export` (the person's data as one downloadable JSON file; never the password hash, internal user id or storage paths; 5 an hour), `POST /users/me/delete` (body `{confirmation: "DELETE", password}` or, for a Google-only account, `{confirmation, googleCredential}` from a fresh Google sign-in; erases the account and every row and stored file immediately, ends the session, 204; 400 and nothing deleted when the proof is wrong; 5 an hour)

See `authentication-api.md`.

## Accounts
`GET/POST /accounts`, `GET/PUT/DELETE /accounts/{id}`

## Transactions
`GET/POST /transactions`, `GET/PUT/DELETE /transactions/{id}`

`DELETE` is a soft delete: it sets `status = DELETED` and retains the row. Financial records are never physically removed.

Filters: `from`, `to`, `accountId`, `categoryId`, `merchantId`, `type`, `status`, `currency`, `page`, `size`, `sort`.

`size` is capped at 200. Requests above the cap are clamped and the applied value is reported in `meta`.

Example request:
```json
{
  "accountId": "uuid",
  "categoryId": "uuid",
  "transactionDate": "2026-09-18",
  "amount": 350.0000,
  "currency": "INR",
  "description": "Lunch",
  "transactionType": "EXPENSE"
}
```

### Transfers and Card Payments
`POST /transactions/transfer`
```json
{
  "fromAccountId": "uuid",
  "toAccountId": "uuid",
  "transactionDate": "2026-09-20",
  "amount": 2500.0000,
  "currency": "INR",
  "kind": "TRANSFER"
}
```

Creates both halves atomically with a shared `transfer_group_id`. `kind` is `TRANSFER` or `CARD_PAYMENT`. When only one account is tracked, the created row is one-sided and flagged for review.

## Categories
`GET/POST /categories`, `PUT/DELETE /categories/{id}`

## Merchants
`GET/POST /merchants`, `PUT /merchants/{id}`

## Analytics
`GET /analytics/monthly`
`GET /analytics/categories`
`GET /analytics/merchants`
`GET /analytics/trends`

All analytics endpoints accept `currency`, defaulting to the user's default currency, and a period bounded to a maximum of 36 months. Figures follow `analytics-specification.md` exactly.

## Statements
`POST /statements/upload`
`GET /statements`
`GET /statements/{id}`
`GET /statements/{id}/transactions`
`PUT /statements/{id}/transactions/{stagingId}`
`POST /statements/{id}/confirm`
`POST /statements/{id}/retry`

`confirm` is idempotent: it is valid only from `READY_FOR_REVIEW`, and a repeat call against an already-`IMPORTED` statement returns the original result rather than importing twice.

## Budgets
`GET/POST /budgets`, `GET/PUT/DELETE /budgets/{id}` - each budget is returned with its current-window `progress` (total and per-category spent, remaining, percent used, status)

## Goals
`GET/POST /goals`, `PUT/DELETE /goals/{id}` - each goal is returned with `remaining`, `percentComplete`, `requiredPerMonth` and `overdue`

## Recurring
`GET /recurring-expenses?activeOnly=`, `POST /recurring-expenses/detect` (re-runs detection, returns the refreshed list), `PUT /recurring-expenses/{id}` (name, categoryId, confirmed - all optional), `POST /recurring-expenses/{id}/dismiss` (idempotent, 204)

## AI
`POST /ai/proposals/{id}/apply` (the person's approval of a change the assistant prepared: carries out exactly the frozen rows, once; 404 for anyone else's, 409 if already applied, cancelled or expired (15 minutes), 400 if a row is no longer eligible and then nothing changes; returns the count and an undo snapshot) and `POST /ai/proposals/{id}/cancel`; `POST /ai/chat` (body: the conversation so far, optionally `context: {statementId}` naming the statement open for review, at most ten turns, oldest first, ending with the user's question; stateless - nothing is stored; returns the answer, what it was based on, the transactions it looked at (no ids) and the remaining daily messages; 429 `AI_QUOTA_EXCEEDED` / 503 `AI_UNAVAILABLE`), `GET /ai/status`, `POST /statements/{id}/suggest-categories` (replaces `/ai/categorize`), `GET /ai/insights/monthly?month=yyyy-mm` (the stored insight or null; never calls a model) and `POST /ai/insights/monthly` (body `{month, refresh?}`; returns the stored insight while the figures are unchanged, otherwise writes a new one - the model's wording when it passes the figure check, a fixed template otherwise; 400 for a future or too-old month)

Subject to per-user and global quotas; `AI_QUOTA_EXCEEDED` is returned when a cap is reached.

## Export
`POST /export`, `GET /export/{id}`

## Response Envelope
```json
{"data": {}, "meta": {}}
```

`meta` carries pagination, applied page size, and for analytics the `excludedCurrencies` and `excludedTransactionCount` described in `analytics-specification.md`.

## Authorization
Every resource access is scoped to the authenticated user in the application layer and enforced independently by Row-Level Security. Identifiers supplied by the client are never trusted as proof of ownership. Cross-tenant requests return 404.

## Idempotency
`POST /transactions`, `POST /transactions/transfer` and `POST /statements/{id}/confirm` accept an `Idempotency-Key` header. A repeated key returns the original response rather than creating a second record.
