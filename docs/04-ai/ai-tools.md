# AI Tool Specification

All tools are allowlisted backend functions. The model selects among them; it never reaches the database.

## monthly_summary
Input: period start and end. Output: income, expenses, savings, savings rate, currency.

## category_spending
Input: category and period. Output: verified amount and transaction count.

## top_merchants
Input: period and limit. Output: verified merchant totals.

## spending_trend
Input: period and grouping. Output: verified time series.

## recurring_expenses
Input: `activeOnly`. Output: detected recurring records.

## budget_status
Input: budget identifier. Output: limit, spent, remaining, percentage.

## goal_status
Input: goal identifier. Output: target, current, remaining, target date.

## propose_category_change
Input: the category (and/or an existing merchant) to set, and filters that choose the rows (words, merchant, current category, type, amount range, date range; or, for the statement open on screen, words, amounts, dates or `onlyUncategorized`). Output: a *prepared* change - the number of rows, the category, a few sample rows - and nothing else. **It changes nothing.** The server freezes the exact rows as a short-lived proposal and the screen shows them on a card; only the person's own Apply request (made with their session, which no tool can make) carries it out, once, through the same operation as a manual bulk edit. Limits: at least one filter, at most 200 rows, exact matches only, transactions divided across categories left out, one proposal per message, expires after 15 minutes.

## account_balances
Input: optional `month` (yyyy-mm, not later than this month) and optional `account` (name contains). Output: per account its balance today (`balanceToday`, or `owedToday` for a credit card), the figures at the start and end of the month, the credit limit, available credit and percent used, what was spent, the money in and out, and per-currency totals. An account whose balance was never entered says `balanceKnown: false`. Read-only; the same figures as the Balances tab and the Accounts list, from the same service.

## Tool Rules
- **User identity comes from the authenticated session, never from a tool argument.** No tool accepts a user identifier as a parameter. This is the primary control against prompt injection reaching another tenant's data.
- All arguments are schema-validated and range-checked before execution.
- Tools are read-only, with one exception that is not really an exception: `propose_category_change` writes only a *proposal* (which rows, which category), never the person's data. Approval is a separate request that needs the person's session and that the assistant has no tool for (D-24).
- Tools return typed deterministic values produced by the analytics services, computed per `analytics-specification.md`.
- No arbitrary SQL, ever.
- Period arguments are bounded; an unbounded range is rejected rather than clamped silently.
- Every invocation is counted against the caller's AI quota.
- Tool execution is logged with the tool name and argument shape, never with raw financial values.
