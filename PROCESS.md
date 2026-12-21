# Process — What's Done, What's Left

Live status tracker, updated as work happens. For the full plan with durations and dependencies, see `docs/09-project/phase-plan.md`. For why a choice was made, see `DECISIONS.md` (implementation-level) or `docs/02-architecture/architecture-decisions.md` (formal ADRs).

## Phase 0 — Foundation and First Deploy

**Done:**
- [x] Maven project scaffold (`backend/pom.xml`) — Spring Boot 3.3.5, Java 21
- [x] Spring configuration via `application.properties` + `dev`/`test`/`prod` profiles, no YAML/XML config
- [x] Module package skeleton under `com.finance.*` matching `docs/02-architecture/lld.md`
- [x] Common error-handling foundation: `ApiResponse`, `ApiError`, `GlobalExceptionHandler`, `ApiException` hierarchy, matching `docs/03-api/error-contract.md`
- [x] Health endpoint (`GET /api/v1/health`)
- [x] Flyway wired to boot against an empty migration set
- [x] Local dev database: file-based H2, no Docker (ADR-018)
- [x] JDK toolchain fixed: pinned to `openjdk@21`, IntelliJ Project SDK corrected (see `DECISIONS.md`)
- [x] Verified: `mvn compile`, `mvn test`, `mvn spring-boot:run` + health-check curl all pass

- [x] React/TypeScript frontend skeleton (Vite, strict mode) with routing for all `screen-specification.md` screens and a working API client layer — verified: `npm run build` (tsc strict + vite build) passes, dev server rendered in-browser, live health check through the Vite proxy confirmed "Backend connectivity: up"
- [x] `docker-compose.yml` + `backend/Dockerfile` + `frontend/Dockerfile` + root `Caddyfile` (staging/production shape from `deployment.md`) — verified with a local Colima Docker runtime: both images build clean, all four containers (caddy, backend, frontend, db) start and reach healthy, backend connects to real PostgreSQL and runs Flyway against it, backend and frontend both respond correctly over the compose network. Colima was removed after validation; local dev still doesn't use Docker (ADR-018)
- [x] `scripts/nightly-backup.sh` and `scripts/restore-drill.sh` authored per `deployment.md` (row-count check now; TODO to wire in the reconciliation-invariant test run once Phase 4 exists)
- [x] `.github/workflows/ci.yml` (backend `mvn verify`, frontend lint + build) — authored and YAML-valid; cannot be verified running until pushed to an actual GitHub repo (see below)
- [x] Pushed to [github.com/Deepanshu0985/Spendwise](https://github.com/Deepanshu0985/Spendwise), `main` branch. CI (`ci.yml`) confirmed green on GitHub Actions for both the initial push and a follow-up fix (bumped `actions/setup-java` from v4, flagged deprecated by CI's own first run, to v5)

**Decision (2026-09-23): deploy step deliberately deferred.** Per the user, the plan is to build the product locally first and only provision DigitalOcean + the domain at the end, rather than deploying continuously from Phase 0 onward. `docker-compose.yml`/`Caddyfile`/`Dockerfile`s/backup scripts are written and locally validated (see `DECISIONS.md`) but nothing is deployed yet, and `ci.yml` intentionally has no deploy step.

**Left — deferred until actual beta-readiness, needs your action then, not more code now:**
- [ ] Provision the DigitalOcean droplet + Spaces bucket (ADR-017) — requires your DigitalOcean account/payment method
- [ ] Register/point a real domain at the droplet — `APP_DOMAIN` is currently a placeholder (`example.com`); Caddy's automatic HTTPS is confirmed working correctly and will obtain a real cert the moment this points at a real, publicly-reachable domain
- [ ] Add deploy secrets to GitHub Actions (SSH key to the droplet, registry credentials) and add the actual deploy step to `ci.yml`
- [ ] First live deploy to production, completing the Phase 0 exit gate ("a push to main reaches production automatically")
- [ ] Nightly backup cron/systemd timer actually scheduled on the droplet (script is ready, not yet installed anywhere)

**Decision (interim, pre-beta), superseded same day: Railway → Render + Vercel.** Railway was connected and ready, but project creation failed with "Your trial has expired" (a billing block only the user can clear). The interim plan changed to **Render for the backend, Vercel for the frontend** — deploy itself deferred to the next day, but the code changes it needs were built and verified today:
- [x] `server.port=${PORT:8080}` so the backend binds to Render's assigned port
- [x] `security.cookie-samesite` (default `Lax`, unchanged) — both `SessionCookieFactory` and `CsrfTokenFilter` now read it; a split-origin deploy overrides it to `None` via `SECURITY_COOKIE_SAMESITE`
- [x] `app.cors.allowed-origin` + new `CorsConfig` (`infrastructure.web.common`) — empty/off by default, set to the Vercel frontend's exact origin for a split-origin deploy
- [x] `VITE_API_BASE_URL` build-time env var in `frontend/src/api/client.ts` — falls back to the existing relative `/api/v1` (dev proxy) unless set, in which case a split-origin build bakes in the backend's absolute Render URL
- [x] Verified: `mvn verify` (13 unit + 23 IT, unchanged and green), `npm run build`/`npm run lint` clean, and manually confirmed against the local dev server that defaults are unchanged (`SameSite=Lax`, no `Secure`, register still succeeds) and that a `SECURITY_COOKIE_SAMESITE=None` override correctly changes the cookie — see `DECISIONS.md` for the full writeup including the accepted CSRF-defense-layer tradeoff of `SameSite=None`

**Done — deployed live the same day, ahead of the original "tomorrow" plan:**
- [x] Render backend service (`spendwise-backend`, Docker runtime from `backend/Dockerfile`, `dockerContext: backend`) created and live at **https://spendwise-backend-6e3g.onrender.com** — env vars set: `SPRING_PROFILES_ACTIVE=prod`, `SESSION_TTL=30d`, `SESSION_IDLE_TIMEOUT=24h`, `SECURITY_COOKIE_SAMESITE=None`, `APP_CORS_ALLOWED_ORIGIN`/`APP_BASE_URL` (Vercel frontend URL), and `DATABASE_URL`/`DATABASE_USER`/`DATABASE_PASSWORD`/`FLYWAY_DATABASE_USER`/`FLYWAY_DATABASE_PASSWORD` (existing Neon dev branch — no new migration work, per the user's own instruction)
- [x] Vercel frontend project (`spendwise-frontend`, Vite framework, `rootDirectory: frontend`, git-linked to the repo for auto-deploy on push) live at **https://spendwise-frontend-sand.vercel.app** — deployment protection (on by default, would've blocked all access) disabled; `VITE_API_BASE_URL` set to the Render backend's `/api/v1`
- [x] Found and fixed two real bugs surfaced only by actually deploying (not caught by any local testing or curl reproduction) — see `DECISIONS.md`: (1) Vercel returned a raw 404 for `/login` and any other client-side route until a `frontend/vercel.json` SPA rewrite (`/(.*)` → `/index.html`) was added; (2) the CSRF double-submit design assumed `document.cookie` could read the CSRF cookie, which only ever holds same-origin — `document.cookie` on `vercel.app` can never read a cookie `onrender.com` set, regardless of `SameSite`/`Secure`. Fixed by having `CsrfTokenFilter` also echo the token as an `X-CSRF-Token` *response* header (exposed cross-origin via `CorsConfig`'s `exposedHeaders`), and having the frontend read that header instead of the cookie — works identically in both topologies now
- [x] Verified end to end against the live split-origin deployment, in a real browser: `/login` resolves correctly, login succeeds, session cookie (`Secure`, `HttpOnly`, `SameSite=None`) round-trips correctly, and the dashboard loads real data (confirmed with the user's own account, password reset directly in the dev database at the user's request during this session)
- [x] Test account (`render-deploy-check@example.com`) created during verification cleaned up from the dev database afterward

DigitalOcean remains the actual V1 production target once beta-ready — see `DECISIONS.md` and ADR-017's update note.

## Phase 1 — Authentication and Isolation

**Done:**
- [x] Local dev database switched from H2 to a dedicated Neon Postgres dev branch, separate from the Neon branch designated for prod (see `DECISIONS.md`) — needed since RLS, this phase's core feature, has no H2 equivalent
- [x] Dev branch cleaned of two rounds of leftover unrelated demo objects from prior experiments on the same Neon project (including a colliding `users` table); prod branch left baselined around its own demo tables since it isn't in active use yet
- [x] `V1__create_users_table.sql`, `V2__create_sessions_table.sql`, `V3__create_password_reset_tokens_table.sql` — Postgres-native (gen_random_uuid(), TIMESTAMPTZ); `test` profile now skips Flyway entirely and lets Hibernate generate H2 schema from entities instead, since these migrations don't parse on H2 at all (see `DECISIONS.md`)
- [x] **ADR-019**: RLS deliberately excluded from these 3 tables (auth-bootstrap chicken-and-egg problem); isolation enforced by explicit `user_id` filtering instead, verified with two real users (Bob never sees Alice's sessions or profile)
- [x] `TenantContext`/`MutableTenantContext` + `ThreadLocalTenantContext`, `TenantContextAspect` (`@Order(1)`, inside the `@Order(0)` transactional advisor) issuing `SELECT set_config('app.current_user_id', ?, true)` at the start of every `@Transactional` method — confirmed firing correctly in real Postgres logs
- [x] `SessionStore` + impl, `SecureTokenGenerator`/`TokenHasher` (SHA-256, not bcrypt — tokens are already high-entropy, need indexed lookup), `PasswordEncoder` (BCrypt) bean — no full Spring Security, since it would conflict with ADR-009's custom cookie-session design
- [x] `AuthService`/`AuthServiceImpl`: register, login, logout, list/revoke-all sessions, password-reset request+confirm (with the reset flow **never logging the raw token**, per security.md — `EmailSender` is stubbed via `LoggingEmailSender` until Resend gets a real API key, D-04)
- [x] `AuthController`, `UserController` (`GET /users/me`), `SessionAuthenticationFilter`, `CsrfTokenFilter` (double-submit cookie), `SessionCleanupJob`
- [x] Verified end-to-end via curl against the real Neon dev branch: register, duplicate-email rejection (409), wrong-password rejection (401), login sets a correct `HttpOnly; Secure; SameSite=Lax` cookie, `/users/me`, session listing, logout, revoke-all, full password-reset request→confirm→login-with-new-password cycle, weak-password rejection (400), CSRF rejection (403) and acceptance, two-user session/profile isolation
- [x] Found and fixed two real bugs along the way (see `DECISIONS.md`): blank `.env` values silently defeating Spring's `${VAR:default}` fallback, and filters not being reachable by `@RestControllerAdvice`

**Left:**
- [ ] Automated JUnit/integration test suite codifying the above (currently verified manually via curl, not yet in the repo as tests)
- [ ] CI: add a PostgreSQL service so the isolation and pooled-connection-leakage tests actually run in CI, not just locally (marked TODO in `ci.yml`)
- [ ] Real `ResendEmailSender` once a Resend API key exists (D-04) — `LoggingEmailSender` stands in for now
- [ ] Rate limiting on auth endpoints — deliberately deferred to Phase 15 per `development-roadmap.md`'s own sequencing, not forgotten
- [ ] Session-listing/revoke-all could use direct JUnit coverage of `AuthServiceImpl` beyond the manual curl pass
- [x] Google OAuth ("Sign in with Google") as an additional login method — built after Phase 14, before Phase 15 (D-19; see "Sign in with Google" below)

## Phase 2 — Accounts and Categories

**Done:**
- [x] Found and fixed a critical gap: the runtime app connection (`neondb_owner`) had `BYPASSRLS` all along, which would have made every Phase 2+ RLS policy silently ineffective for real traffic. Created a restricted `app_runtime` role (`NOBYPASSRLS`), split runtime vs. migration credentials via `spring.flyway.user`/`spring.flyway.password` (`DATABASE_USER` vs `FLYWAY_DATABASE_USER`). Same gap still exists in the self-hosted Postgres path (`docker-compose.yml`) — not fixed yet since deploy is deferred, tracked below.
- [x] `V4__create_accounts_table.sql`, `V5__create_categories_table.sql` (18 seeded system categories per ADR-015 — corrected from the originally-documented 19; "Uncategorized" isn't a real row), `V6__create_merchants_table.sql` — all with RLS enabled and forced from the start
- [x] Fixed a real gap in `categories`' RLS: the single-policy pattern originally documented in `database-design.md` protects `SELECT` but not `UPDATE`/`DELETE` on system rows. Split into 4 command-scoped policies (select/insert/update/delete) so system categories are readable by everyone but writable by no one
- [x] Found and fixed a second RLS edge case: `current_setting(..., true)` can return `''` instead of `NULL` on a reused pooled connection, and `''::uuid` throws a hard error rather than matching zero rows. Added `NULLIF(..., '')` guard to every policy via `V7__fix_rls_policy_empty_string_guard.sql`; reproduced the raw error via direct psql before and after to confirm the fix
- [x] `Account`/`AccountService`/`AccountController` (CRUD + soft-deactivate, matching the project's never-hard-delete-financial-records stance), `Category`/`CategoryService`/`CategoryController` (custom categories only — system rows are read-only to users), `Merchant`/`MerchantService`/`MerchantController` with a basic normalization stub (lowercase, strip punctuation/whitespace) and duplicate-name rejection (409)
- [x] Extracted `CurrentUserGuard` once the "throw if unauthenticated" pattern hit 5 controllers — refactored `AuthController`/`UserController` to use it too
- [x] Verified end to end against the real Neon dev branch, three independent ways: (1) via the API with two real users, confirming Bob never sees Alice's accounts/categories/merchants; (2) via direct psql as `app_runtime` with no tenant context, confirming RLS-protected tables return zero rows rather than leaking everything; (3) via direct psql as Bob's context, confirming he cannot read Alice's account, and cannot UPDATE or DELETE a system category (`UPDATE 0`/`DELETE 0`) even though he can SELECT it

- [x] Automated integration test suite added, covering both Phase 1 and Phase 2: `AuthFlowIT` (register/login/duplicate/wrong-password/sessions/logout/revoke-all/password-reset/CSRF), `ResourceIsolationIT` (two-user isolation across accounts/categories/merchants, 404-not-403 on cross-tenant access), `RowLevelSecurityIT` (raw JDBC — pooled-connection leakage, the `''::uuid` regression, system-category write protection). Runs via Maven's `verify` phase (failsafe plugin, `*IT.java`), separate from the fast H2 `test` phase (surefire), against a new `it` Spring profile
- [x] CI now runs a real `postgres:16` service container and bootstraps the same restricted `app_runtime` role via a new reusable script (`scripts/init-db-roles.sql`) before running `mvn verify` — RLS/isolation behavior is now actually checked on every push, not just locally
- [x] Found and fixed two more real bugs while building this, both caught by testing against a real server rather than reading the code: (1) psql's `:'var'` substitution silently does not apply inside dollar-quoted `DO $$ ... $$` blocks — the role-bootstrap script's first version passed the literal text `:'password'` through uncaught; rewritten using `\gexec` instead. (2) JDK's `java.net.CookieManager` correctly refuses to resend a `Secure`-flagged cookie over the plain `http://localhost` the test server uses (no TLS in tests) — every IT test initially failed CSRF for this reason; `TestHttpClient` now tracks cookies manually instead, matching how curl (which ignores `Secure`) was used to hand-verify this project's auth/RLS behavior in the first place

**Left:**
- [ ] The same `BYPASSRLS`-role gap exists in `docker-compose.yml`'s self-hosted Postgres (single `POSTGRES_USER` used for everything) — `scripts/init-db-roles.sql` is written and reusable for this, but not yet wired into the Docker init path since deploy is still deferred

## Phase 3 — Transactions

**Done:**
- [x] `V8__create_transactions_table.sql` (RLS enabled/forced from the start, `NULLIF(..., '')` guard built in from the start this time, not retrofitted), `V9__create_transaction_splits_table.sql`, `V10__create_transaction_category_allocations_view.sql` (`WITH (security_invoker = true)` — a Postgres view runs with its owner's, i.e. the privileged migration role's, permissions by default, which would otherwise bypass RLS entirely for anyone querying the view; verified via direct psql with two users before it was ever automated), `V11__create_idempotency_keys_table.sql`
- [x] `com.finance.transaction` package: `Transaction`/`TransactionSplit` entities, `TransactionType`/`TransactionSource`/`TransactionStatus`/`TransferKind` enums, `TransactionRepository`/`TransactionSplitRepository`, `TransactionSpecifications` (dynamic filtering via `JpaSpecificationExecutor` — date range, account, category, merchant, type, status, currency), `TransactionService`/`TransactionServiceImpl` (create/list/get/update/soft-delete, balanced-splits validation, currency-must-match-account validation), `TransferService`/`TransferServiceImpl` (atomic paired transactions for `CARD_PAYMENT`/other transfer kinds, direction validation), `TransactionController` (`POST/GET/PUT/DELETE /transactions`, `POST /transactions/transfer`)
- [x] Generic `IdempotencyService`/`IdempotencyServiceImpl` (interface + impl) backed by the RLS-protected `idempotency_keys` table — reusable across `POST /transactions`, `POST /transactions/transfer`, and Phase 6's future statement-confirm endpoint, not one-off per endpoint
- [x] Found and fixed two schema/entity mismatches while building this, both caught by actually running the test suite (see `DECISIONS.md`): the `key` column renamed to `idempotency_key` (H2 reserves `key`), and `@Lob` removed from `responseBody` in favor of an explicit `columnDefinition = "text"` (Hibernate schema validation failed — `@Lob` on a `String` defaults to Postgres's `oid` type, not the `TEXT` the migration creates)
- [x] Manually verified end to end via curl against scratch Postgres: create/list/update/soft-delete lifecycle, validation rejections (wrong transaction type on a plain create, currency mismatch, zero amount, unbalanced splits), balanced splits accepted, repeated `Idempotency-Key` returns the original response without duplicating, `CARD_PAYMENT` transfer creates an atomic paired `CARD_PAYMENT_OUT`/`CARD_PAYMENT_IN` with a shared `transferGroupId` and rejects the wrong direction
- [x] Automated `TransactionFlowIT` added (5 tests: CRUD lifecycle, validation rejections, balanced splits, idempotency replay, transfer atomicity + wrong-direction rejection) — required adding `TestHttpClient.postWithHeader(path, body, headerName, headerValue)` for the `Idempotency-Key` header
- [x] Automated the two Phase 3 findings that had only been manually verified: `ResourceIsolationIT` gained a two-user transaction isolation test (list/get/update/delete all correctly 404 cross-tenant), `RowLevelSecurityIT` gained a raw-JDBC regression test proving `transaction_category_allocations` applies RLS for the querying user rather than leaking via the view owner's bypass privileges
- [x] Verified: `mvn verify` — 16 IT tests (up from 14) + 1 unit test, all green against scratch Postgres (Colima + `postgres:16-alpine`, not Neon — IT tests insert/delete real rows and Neon dev is meant to be kept clean for manual poking)
- [x] Explicitly scoped **out**: one-sided-transfer review/flagging (matching an unpaired transfer leg) — documented in `TransferServiceImpl`'s javadoc and `DECISIONS.md` as a Phase 6 statement-import concern, since the manual transfer endpoint's request DTO always requires both account ids and therefore always creates an already-paired transaction

- [x] Committed and pushed (`3aa8d58`); CI green on both `backend` and `frontend` jobs (run `36175091663`)

**Left:**
- [ ] Clean up/decide fate of the scratch Postgres (Colima `scratch-pg` container, port 55433) now that Phase 3's IT suite passes against it — left running for now in case more Phase 3/4 local IT runs are needed soon

## Transactions — "Add several" (feature branch `feature/multi-transaction-entry`, from `main`)

**Done:**
- [x] "Add several" modal on the Transactions page: one date and account, many rows, blank rows ignored; frontend-only through the existing `POST /transactions`
- [x] Retry-safe partial failure: per-row `Idempotency-Key`, saved rows locked, failed rows show their own error, retry resubmits only unsaved rows
- [x] Verified in a real browser (golden path, partial failure plus retry, phone-width layout); frontend build clean

**Left:**
- [x] Merged to `main` and live (with a follow-up CORS fix for the `Idempotency-Key` header)

## Cross-cutting — Backend layering retrofit (domain/application/infrastructure)

**Done:**
- [x] Every feature (`account`, `category`, `merchant`, `user`, `auth`, `transaction`) restructured from a flat `com.finance.<feature>` package into `domain.<feature>` / `application.<feature>` / `infrastructure.persistence.<feature>` / `infrastructure.web.<feature>` — see `DECISIONS.md` and `docs/09-project/coding-standards.md`'s new "Layering" section for the full convention and rationale
- [x] Cross-cutting infra relocated: tenant context → `infrastructure.tenancy`, generic web plumbing (`ApiResponse`/`CurrentUserGuard`/`PageMeta`/`CsrfTokenFilter`/`GlobalExceptionHandler`) → `infrastructure.web.common`, the `ApiException` hierarchy + `ApiError`/`ErrorCode` → `application.exception`, idempotency → `infrastructure.idempotency`, the whole auth mechanism (sessions, password-reset tokens, token hashing/generation, cookies) → `infrastructure.security` as a single unit
- [x] Stale flat placeholder packages for not-yet-built phases (`ai`, `analytics`, `budget`, `goal`, `insight`, `recurring`, `statement`) deleted — they'll be created directly under the new convention when their phase starts
- [x] Done feature-by-feature (`category` piloted first) with a full `mvn compile` / `test-compile` / `verify` gate after every step — all 16 IT tests + 1 unit test green throughout and at the end, no SQL/schema/RLS changes

- [x] Committed and pushed (`78a19a5`); CI green on both `backend` and `frontend` jobs (run `36181375371`)

## Phase 4 — Analytics

**Done:**
- [x] Built directly under the new domain/application/infrastructure layering (the first feature to start there rather than being retrofitted into it): `domain.analytics` (`PeriodFigures`, `CurrencyExclusion`, `CategoryBreakdownEntry`, `MerchantBreakdownEntry`, `TrendPoint`, the framework-free `AnalyticsCalculator`, and the `AnalyticsRepository` port), `application.analytics` (`AnalyticsService`/`AnalyticsServiceImpl` - period validation, currency default/exclusion), `infrastructure.persistence.analytics` (`AnalyticsRepositoryImpl`, JdbcTemplate directly - no JPA entity, see `DECISIONS.md`), `infrastructure.web.analytics` (`AnalyticsController` + response DTOs)
- [x] `GET /analytics/monthly`, `/categories`, `/merchants`, `/trends` - all take required `from`/`to` (`LocalDate`) + optional `currency`, capped at 36 months apart (see `DECISIONS.md` for why no `month` param or default)
- [x] All formulas from `analytics-specification.md` implemented: expenses/income/savings/savings_rate, category breakdown (via split-aware allocation, refund nets against its own category), merchant breakdown, monthly trend series (zero-filled), currency scoping with `excludedCurrencies`/`excludedTransactionCount` never silently dropped
- [x] The six reconciliation invariants automated as pure unit tests (`AnalyticsCalculatorTest`, no database) against the required September worked-example fixture - all pass: category/merchant breakdown sum to expenses, trend series sums to the period total, split allocations sum to the transaction amount, income − expenses = savings, and a transfer group is equal in magnitude and contributes zero to both
- [x] Found and fixed a real bug while building the unit tests: `Map.of()`'s immutable maps throw `NullPointerException` on a null-key lookup (the "Uncategorized"/"Unknown merchant" bucket case) where `HashMap`/`LinkedHashMap` don't - fixed in `AnalyticsCalculator` by checking for the null id before touching the map, not by relying on a particular `Map` implementation
- [x] `AnalyticsServiceImplTest` (Mockito) covers period validation (>36 months, `to` before `from`) and currency resolution (default vs requested) without touching Postgres
- [x] `AnalyticsFlowIT` (6 tests) automates the worked example end to end through the real HTTP API against real Postgres - monthly summary, category/merchant breakdown, trend, currency exclusion, and the missing-period/over-36-months/backwards-range 400s
- [x] `ResourceIsolationIT` gained a two-user analytics isolation test (B's `/analytics/monthly` is unaffected by A's transactions)
- [x] `GlobalExceptionHandler` gained `MissingServletRequestParameterException`/`MethodArgumentTypeMismatchException` handlers - analytics is the first feature with required, typed query params, and both previously fell through to the generic 500 handler
- [x] Verified: `mvn compile`/`test-compile`/`verify` - 23 IT tests (up from 16) + unit tests all green against scratch Postgres

- [x] Committed and pushed (`ebfc987`); CI green on both `backend` and `frontend` jobs (run `36183995745`)

**Left:**
- [x] ~~Frontend dashboard wiring (S03)~~ — done; see the new "Frontend build" section below

## Phase 5 — Internal Dogfooding

**Done:**
- [x] Verified the backend boots cleanly against the real Neon dev branch (not scratch Postgres) and `/api/v1/health` responds - confirmed with a fresh `mvn spring-boot:run`, left running in the background on `localhost:8080` for daily use
- [x] Decided the dogfooding mechanism for this phase: direct API calls (curl), not a frontend - see `DECISIONS.md`
- [x] `scripts/spendwise-cli.sh` - a small curl wrapper handling the session cookie + CSRF header, so daily manual entry doesn't mean hand-crafting headers every call
- [x] Added Swagger UI (`/swagger-ui/index.html`) and OpenAPI JSON (`/v3/api-docs`) as a browser-based alternative to the CLI, with the CSRF header wired as an "Authorize" scheme - see `DECISIONS.md`. Disabled in prod. Verified: `mvn verify` green (23 IT tests), all 21 endpoints listed correctly
- [x] Found and fixed a real bug in `spendwise-cli.sh`: `csrf_token()`'s `grep ... >/dev/null | awk ...` silently returned empty under real bash (the script's own shebang), even though it looked fine when tested interactively in zsh - every mutating call was sending a blank CSRF header. See `DECISIONS.md` for the fix and the "verify the actual script file, not the line in whatever shell is open" lesson
- [x] `scripts/spendwise-demo.sh` - one-command end-to-end smoke flow (register/login → add account → log two transactions → check `/analytics/monthly` → list transactions), built on `spendwise-cli.sh`. Verified against real Neon dev with the CSRF fix in place; test data cleaned up afterward

**Left:**
- [ ] Track real personal spending via the API/frontend for ~1 week (manual entry only, no statement import)
- [ ] Fix whatever bugs surface from real use - this phase's only planned "work" per `phase-plan.md`
- [ ] Exit gate: the app is genuinely easier to reach for than whatever it replaces; if not, revisit the core loop before Phase 6

## Frontend build — real working UI for Phases 0-5

**Done:**
- [x] Built a real React 19 + Vite + React Router 7 + TypeScript (strict) frontend in `frontend/`, wired to the actual backend API (Vite dev proxy to `localhost:8080`, no CORS needed) — not a mockup; see `DECISIONS.md` for the shape decisions (single `apiClient` envelope/CSRF layer, `AuthContext`/`ReferenceDataContext`, register-then-login chaining)
- [x] Auth: login, register, logout, forgot-password (generic confirmation, no account enumeration), reset-password (`?token=` query param, invalid-link handling), route guards (`RequireAuth` redirects anonymous visits to `/login`; `RedirectIfAuthenticated` redirects an authenticated visit to `/login` or `/register` back to `/`)
- [x] Accounts: grid view, create/edit modal, deactivate (soft-delete, confirmed via `window.confirm`) — no "reactivate" UI, because the backend's `AccountController` has no reactivate endpoint (create/list/get/update/deactivate only); the frontend correctly reflects the API's actual capability, not a gap to fix
- [x] Transactions: filterable/paginated table (account/category/type/date-range filters), create/edit modal with inline merchant quick-create, delete (soft-delete, confirmed via `window.confirm`), and a separate transfer modal (`TRANSFER`/`CARD_PAYMENT` kinds) that creates the atomic paired transaction rows
- [x] Dashboard: period selector (this month / last month / last 3 months), summary cards (income/expenses/savings/savings rate), category breakdown bars, monthly trend chart, top merchants, recent transactions — all CSS-only (no charting library), all real computed figures from `/analytics/*`
- [x] Scoped out for time (see `DECISIONS.md`): transaction splits UI, free-text transaction search
- [x] Verified end to end in a real browser against the real Neon dev branch: register → auto-login → create accounts → create/edit a transaction with inline merchant quick-create → record a card-payment transfer (confirmed atomic pair in the transaction list) → dashboard figures update correctly → period selector refetches correctly → logout → both route guards redirect correctly → forgot/reset-password screens render and submit correctly. All UI-test users and their data deleted from the dev database afterward.
- [x] Verified: `npm run build` (tsc strict + vite build) and `npm run lint` (oxlint) both clean (lint has 3 pre-existing style warnings, no errors)
- [x] Found and fixed a real cross-browser bug surfaced by the user's own Safari testing: `SessionCookieFactory`/`CsrfTokenFilter` hardcoded `Secure` on their cookies, which Safari (unlike Chromium, which special-cases `localhost`) silently refuses to store over the Vite dev server's plain `http://localhost`, breaking login/CSRF entirely in that browser. Fixed via a new `security.cookie-secure` property (default `true`, overridden to `false` only in `application-dev.properties`) - see `DECISIONS.md`. Verified via curl (both cookies now lack `Secure` in dev, full register→login succeeds) and `mvn verify` (13 unit + 23 IT tests, unchanged and green, including `AuthFlowIT`'s `Secure`-cookie assertion for non-dev profiles)

## Phase 6 — Statement Import

**Standing workflow from here on (see `DECISIONS.md`):** built on a `staging` branch, not `main` — `main` is now a live deployment (Render + Vercel) the user actually uses, and only advances by merging `staging` in once a feature is verified complete. `staging` branched from `main` at `ea204db`.

**Done:**
- [x] `V12__create_statements_table.sql`, `V13__create_statement_transactions_table.sql` — RLS enabled/forced on both, matching every prior table's pattern; verified to apply cleanly against the real Neon dev branch, not just scratch Postgres
- [x] Full pipeline under the standard domain/application/infrastructure layering: `domain.statement` (`Statement`/`StatementTransaction` entities with explicit state-transition methods, `StatementStatus`/`ReviewStatus`/`DuplicateStatus` enums, `ParsedStatement`/`ParsedTransactionRow` value objects, repository ports), `application.statement` (`StatementService`/`StatementServiceImpl` — upload orchestration, review, confirm, retry), `infrastructure.pdf` (`PdfValidator`, `PdfTextExtractor`, `StatementFormatDetector`, `TransactionNormalizer`, and one `StatementParser` per bank/wallet — `HdfcBankStatementParser`, `SbiStatementParser`, `AxisBankStatementParser`, `BobStatementParser`, `UjjivanStatementParser`, `PaytmWalletStatementParser`, the last four sharing row-parsing logic via `StatementParsingSupport.parseSixColumnRows()`), `infrastructure.storage` (`StorageService` port + `LocalFilesystemStorageService`), `infrastructure.persistence.statement`, `infrastructure.web.statement` (`StatementController`, the 7 endpoints from `api-specification.md`)
- [x] Frontend: real `StatementsPage.tsx` (list, upload modal, a review screen with per-row inline-edit and confirm/retry actions) replacing the "Coming Soon" placeholder, added to sidebar nav — built after the user pointed out the original plan only covered the backend
- [x] ADR-014 corrected: the original three banks (HDFC, SBI, Axis) were a speculative guess made before real accounts existed; the user's actual accounts are Paytm Wallet, BOB, Ujjivan and Axis, so those three were added (HDFC/SBI kept, not removed) — now six supported banks/wallets total, matching the ADR's own "banks the builder actually holds accounts with" rationale
- [x] Scoped out for this pass, both confirmed with the user beforehand: OCR (native extraction only; a scanned PDF fails clean into `FAILED`; a cloud OCR API is the natural future path, not a local Tesseract install) and the DigitalOcean Spaces client (local filesystem storage only, matching `environments.md`'s documented dev setup; S3-compatible storage added once DO is actually provisioned)
- [x] `POST /statements/{id}/confirm` is idempotent two ways: the existing `IdempotencyService`/`Idempotency-Key` header (same mechanism as `POST /transactions/transfer`), and state-based — a repeat call against an already-`IMPORTED` statement returns the original result without re-importing, per `api-specification.md`'s explicit requirement
- [x] Found and fixed three real bugs, none caught by just reading the code (see `DECISIONS.md` for the full writeup): a classification-order bug in `TransactionNormalizer` where prefix-stripping ran before keyword matching, stripping the very keyword being matched on; missing `@Transactional` on `StatementServiceImpl`'s read methods (RLS silently zeroed every list/get); and a `createdAt: null` in the upload response caused by reading an entity before Hibernate's `@CreationTimestamp` flush had populated it
- [x] `TestHttpClient` gained multipart/form-data upload support (`postMultipart`) for the IT tests; new `PdfFixtures` test helper generates synthetic statement PDFs in-memory via PDFBox at test-run time (never committed binary files, never real financial data)
- [x] Verified: `mvn verify` — 47 unit tests (up from 13) + 30 IT tests (up from 23), all green. Full manual smoke tests via curl against the real Neon dev branch: the original HDFC-format flow (register → login → create account → upload → review → confirm), and separately Paytm Wallet/BOB/Ujjivan statements uploaded to the user's real accounts of those types, all parsing and classifying correctly. `npm run build`/`lint` clean. All test data cleaned up from the dev database and local filesystem storage afterward
- [x] **Verified**: the frontend's actual review UI in a live browser, using the real Paytm upload below — the Statements list, the per-row review table, dates/descriptions/amounts/expense-vs-income classification all rendering correctly against real data. The file-picker step itself was still done via a direct API upload (multipart curl), not a literal drag-and-drop through the browser — the built-in browser pane can't set a file input's value and Claude in Chrome wasn't connected this session — but every other part of the page, including the one that matters most (does it show the real parsed data correctly), is now verified in a live browser, not just via API responses
- [x] `PaytmWalletStatementParser` validated and fixed against the user's real Paytm UPI statement PDF, not just synthetic fixtures — found and fixed a real bug (a short, non-wrapping account name like "UPI Lite" shares its line with the amount instead of getting its own line, which the parser's amount-matching didn't account for and which silently misattributed amounts to the wrong transaction); see `DECISIONS.md` for the full root-cause writeup. Fixed parser's row/debit/credit totals now match the real statement's own printed summary exactly. `PaytmWalletStatementParserTest` rewritten to cover the real shapes this uncovered, using synthetic data only. Real statement file and its extracted text never committed or retained.
- [x] Found and fixed a **second** real bug the same file uncovered, one level up from the parser itself: `StatementFormatDetector` picked `BobStatementParser`/`UjjivanStatementParser` instead of Paytm's own parser, because Paytm's passbook labels a transaction's *linked* account "Bank Of Baroda"/"Ujjivan Small Finance Bank" and those parsers' `matches()` only checked for the bank's name as a substring, not whether the text actually had their six-column row shape. Fixed by adding `StatementParsingSupport.hasMatchingRow()` and requiring both signals. This bug only appears when going through the real detection pipeline (not when unit-testing or jshell-testing a parser in isolation) — see `DECISIONS.md` for the general lesson. Regression tests added to both parsers' test classes.
- [x] Ran the real app end to end for this: started the backend against the real Neon dev branch and the frontend dev server, uploaded the user's real Paytm PDF through the actual running `POST /statements/upload` endpoint (not just automated tests), and visually confirmed via the Statements review UI in a live browser that all 97 rows parsed correctly — 93 expenses (Rs.76,761.23) + 4 income rows (Rs.4,706), matching the statement's own printed totals exactly. Left as `READY_FOR_REVIEW`, not confirmed into real transactions — that's the user's call, not something to do unprompted mid-verification.

- [x] Description cleanup layer: `DescriptionCleaner` interface + `DescriptionCleanerRegistry` + `BobDescriptionCleaner` wired into staging (172/186 real BOB rows cleaned); BOB parser now joins wrapped narration without splitting handles. Cleaners for the other banks are added as their real statements arrive.

**Left:**
- [ ] Real-world parser accuracy for HDFC/SBI/Axis/BOB/Ujjivan against the user's actual bank statements — explicitly a Phase 8 ("Dogfood Statements") concern per `phase-plan.md`'s own framing; only Paytm Wallet has been validated against a real statement so far (see Done above), the rest are still only tested against synthetic fixtures. Worth specifically re-checking BOB/Ujjivan once real statements for those exist too, given the format-detection false-positive just found — their own real statements need to actually contain rows matching the six-column pattern `hasMatchingRow()` now requires, which hasn't been confirmed against real files for either
- [ ] Merchant/category auto-suggestion on staged rows (`suggestedMerchantId`/`suggestedCategoryId` are always null for now) — left to manual assignment during review; a reasonable candidate for Phase 11 (AI Categorization) rather than duplicating that effort here
- [ ] Rate limiting on the upload endpoint (`security.md` calls for it) — auth endpoints don't have it yet either (Phase 1's own "Left" list), so this isn't a new gap specific to Phase 6, just not yet addressed project-wide
- [ ] Real transfer-pairing for statement-imported `TRANSFER_OUT`/`TRANSFER_IN`/`CARD_PAYMENT_OUT`/`CARD_PAYMENT_IN` rows (matching/creating the counterpart transaction) — classified from narration keywords only for now; full pairing across accounts is a larger piece of work noted but not built in this pass
- [ ] Full duplicate-detection scoring (`duplicate_status` defaults to `UNKNOWN` for every staged row) — explicitly Phase 7 ("Normalization and Duplicates") scope, not Phase 6's
- [ ] Not yet merged to `main` — stays on `staging` until the user reviews and confirms it's ready

## Phase 7 — Normalization and Duplicates

**Done:**
- [x] Duplicate scoring (`DuplicateScorer` + `DuplicateDetectionService`): exact reference across all accounts, same-day amount+description, nearby-date similarity; one-to-one matching against imported transactions
- [x] `V14` migration; staged rows keep their payment reference; confirm stores raw narration + reference on the imported transaction
- [x] Duplicates skipped on confirm unless the user chooses "Import anyway" (audit timestamp stored); `POSSIBLE_DUPLICATE` flagged but imported; confirm reports how many were skipped
- [x] Re-scoring when the review screen opens (`/duplicates/recheck`) and again at confirm, so statements staged before an overlapping one was confirmed are still caught
- [x] Frontend: duplicate / possible-duplicate badges, "Import anyway", kept-anyway label, skipped-count message
- [x] BOB parser extracts the UPI reference; verified on real data (24/97 Paytm rows matched against the real BOB statement, equal to Paytm's own count)
- [x] "Remember my edits": merchant/category choices stored per payee (`payee_rules`, V15) and applied to sibling rows and later statements; staged rows now keep a stable order
- [x] Tests: 74 unit + 33 integration green

**Left:**
- [ ] Wider merchant-normalization rules (the free keyword dictionary covers well-known brands only)
- [ ] Transfer pairing / one-sided transfer review (still Phase 6 "Left")
- [x] Merged to `main` (live) together with the rest of the statement module, at the user's request


## Phase 8 — Dogfood Statements

**Status: complete** except a real-statement check for Axis, which the user deferred until they have such a statement (Ujjivan was done later, see "Ujjivan statement reader").

**Done:**
- [x] Real Paytm statements (two) and a real Bank of Baroda statement imported and working live; they exposed and fixed about six real bugs (Paytm layout and amount lines, BOB layout, bank-name detection collisions in both directions, wrapped narration, a stuck failed upload)
- [x] Bank support made pluggable by contract: displayName/identityPosition on the interface, order-independent detector that refuses true ties, `StatementParserContractTest` over every parser with per-bank synthetic samples, and `docs/05-statement-processing/adding-a-bank.md`
- [x] Credit card bill payments are plain expenses (user's rule)
- [x] Password-protected PDFs: optional in-memory password on upload and retry, prompt on the failed statement, verified in a browser; also stopped rejecting PDFs that merely restrict printing/copying
- [x] The supported-banks list shown in the upload dialog now comes from the backend
- [x] Paytm rows are assigned to the account they were paid from: printed label kept per row, "Paid from" mapping on the review screen, remembered per user (`source_account_rules`, V17), used by duplicate detection and confirm; verified with the real 3-5 Oct statement in a browser

**Left:**
- [ ] A real statement for Axis (and HDFC/SBI if they are ever needed): deferred by the user until such statements exist; until verified on a real file, each parser is synthetic-only (tracked in `adding-a-bank.md`)


## Phase 9 — Recurring Detection

**Done:**
- [x] Deterministic detector (grouping, frequency inference, amount tolerance, confidence, next expected date, monthly/yearly estimate, stopped detection) with 12 unit tests
- [x] `recurring_expenses` table (V18, RLS), `GET /recurring-expenses`, `POST /recurring-expenses/detect`, `PUT /recurring-expenses/{id}`, `POST /recurring-expenses/{id}/dismiss`; user choices survive re-detection; per-user lock against overlapping detections
- [x] Recurring page: summary, active and stopped lists, confirm, rename, "Not recurring"; verified in a browser on seeded data (opened by URL - the sidebar link was added afterwards, once it was reported missing)

**Left:**
- [ ] Recurring total on the dashboard (optional); category picker on the page; detection after a statement import rather than only on page open

## Phase 10 — Budgets and Goals

**Done:**
- [x] Budgets (monthly or custom dates) with a total limit and optional category limits; progress computed from the dashboard's own category spending; ON_TRACK / CLOSE_TO_LIMIT / OVER_BUDGET
- [x] Savings goals with a hand-entered saved amount, % complete, amount needed per month, achieved/overdue
- [x] Tables V19/V20 with RLS, full CRUD endpoints, Budgets and Goals pages with sidebar links; 13 unit + 10 integration tests; verified by clicking through in a browser

**Left:**
- [ ] Budget/goal summaries on the dashboard; alerts when a budget nears its limit; copying a budget to the next period; linking goals to accounts or transactions

## Phase 11 — AI Categorization

**Done:**
- [x] `AiModelClient` gateway with a Mistral implementation (timeout, one retry, key never logged), `AI_ENABLED` kill switch (off by default and when the key is empty)
- [x] Free layers first: remembered edits, then a built-in brand-to-category list; only the leftovers go to the model
- [x] Redaction before anything is sent, a random-delimiter prompt, strict validation (types, the user's own categories, direction), 0.75 confidence threshold, review-queue fallback
- [x] D-09 decided: 100 rows per user per day, 20,000 rows per month, atomically reserved; V21 (AI flags on staged rows, usage counters)
- [x] "Suggest categories" button and "AI suggested" badge on the review screen; 23 unit + 9 integration tests; verified in a browser against a local stand-in for the Mistral API

**Left:**
- [ ] Put `MISTRAL_API_KEY` in `.env` and in Render's environment (and set `AI_ENABLED=true`), then run the golden-dataset evaluation against the real model and look at accuracy and cost per row (`docs/04-ai/ai-evaluation.md`)
- [ ] Optional: run automatically at import, merchant suggestions, assistant-style 429 for caps

## Phase 12 — AI Assistant

**Done:**
- [x] Tool-calling added to the single `AiModelClient` gateway; seven read-only tools over the existing services; session-derived identity (no tool takes a user id); validated, bounded arguments
- [x] Grounding gate: every figure in an answer must have been returned by a tool, one rewrite attempt, then a plain listing of the figures; data delimited and instruction-like names hidden
- [x] Usage caps per kind (V22): 30 chat messages per user per day, 5,000 per month; 429 / 503 with clear messages; D-08 decided (stateless chat)
- [x] Assistant chat as a panel docked on the right of every screen (opened from a round button, conversation kept across tabs, suggestions follow the page, "based on" context, daily allowance); verified on the real Mistral model with made-up data, which found and fixed five issues; 36 new unit + 14 new integration tests

**Left:**
- [ ] Scored golden-dataset evaluation (accuracy, hallucination rate, latency and cost per answer) per `docs/04-ai/ai-evaluation.md`
- [ ] Optional streaming and saved history (would need D-07 retention decisions)

## Phase 13a — Assistant Search Tools

**Done:**
- [x] `search_transactions`, `aggregate` and `compare_periods`: read-only, computed in code, per-currency, live data (a just-added payment is found at once), typo-tolerant fallback done in the application
- [x] "Transactions looked at" list under each answer; record ids stay server-side
- [x] Grounding gate extended (quoted description digits, numbers the user typed) and a tidy fallback listing
- [x] Verified on the real Mistral model, which found and fixed four prompt and tool-choice issues; 8 new unit + 15 new integration tests

**Left:**
- [ ] Link a listed transaction to its row on the Transactions page; scored golden-dataset evaluation; Phase 13b (embeddings) only if real use shows search is not enough

## Phase 13b — Semantic Search (embeddings)
Planned for later, only if real use of 13a shows structured search is not enough; needs decisions D-20 to D-23 and is best done after Phase 15.

## Phase 14 — AI Insights

**Done:**
- [x] Dashboard Insight card for This month / Last month, drawn as animated charts (savings ring, this month vs last, categories, budgets, flagged items) with the checked words underneath; looked up on open, written on the user's click, reused until the figures change
- [x] Rotating daily tip or app fact under the Dashboard header (original text, hideable)
- [x] Figures and unusual-spending findings computed in code (category spike, large non-recurring payment); the model only writes the wording and every figure it uses is checked; a fixed template covers AI off, over cap, outage and unverifiable wording
- [x] `ai_insights` (V23, RLS) with figures, model name and prompt version; third usage kind with its own daily and monthly caps
- [x] Verified on the real Mistral model (18 of 18 written by the model after fixing JSON-mode failures and rent/groceries noise); 20 new unit + 12 new integration tests

**Left:**
- [ ] Weekly or yearly insights; a scored golden-dataset evaluation of insight quality

## Sign in with Google (D-19)

**Done:**
- [x] "Continue with Google" button on the login and sign-up pages (Google's own button, script loaded only on those pages); the page asks `GET /auth/google/config` whether to draw it, so the client id lives in one place (`GOOGLE_CLIENT_ID` on the backend) and nothing is shown when it is not set
- [x] `POST /auth/google`: the backend verifies the ID token itself (RS256 signature against Google's published keys, issuer, audience = this app's client id, expiry, verified email), then signs the person in or creates the account and sets the same session cookie as email login
- [x] `V24`: `users.password_hash` optional, `users.google_subject` (unique) - Google accounts are matched on Google's stable account id, not the email
- [x] A first Google sign-in on an existing email account links it, drops its password and ends its earlier sessions (see DECISIONS.md for why); a Google-only account cannot use password login but can set a password through "Forgot password"
- [x] Fixed on the way: the login/sign-up form was wider than a phone screen (right edge cut off)
- [x] 13 verifier + 4 key-source unit tests, 8 integration tests (new account, return visit, linking, takeover refused, forged token, not configured, Google-only account and password reset, config endpoint); full suite 123 integration tests green

**Left:**
- [ ] You: add the staging and production site addresses (and `http://localhost:5173`) as "Authorized JavaScript origins" on the Google client, and set `GOOGLE_CLIENT_ID` on both Render services
- [ ] Real Google sign-in round trip in a browser (needs those origins); the token check itself is covered by tests with generated keys
- [ ] Two simultaneous first-time sign-ins for one new Google account could hit the unique index and return a 500 for one of them (rare; the retry works)
- [ ] Rate limiting for the new endpoint comes with Phase 15

## Loading states (after Google sign-in)

**Done:**
- [x] Signing in (email, Google or sign-up) and signing out now show a full-screen branded splash (the Spendwise bars rising like a chart, the wordmark, a short message) instead of a frozen page; it appears the moment the button is pressed, stays at least a moment on success so it never flashes, fades out, and clears at once on a failed login so the error shows. After a few seconds it explains that the free server may be waking up
- [x] The first-load screen uses the same loader
- [x] Every page's spinner is replaced by a shimmering skeleton in the shape of the real page: dashboard (figures, charts, lists), transactions and statements (table rows), accounts (cards), budgets, goals and recurring (stacked cards); the assistant's "looking at your data" uses bobbing dots
- [x] Motion is switched off for people who ask their system for less motion; skeletons carry a hidden "Loading ..." label for screen readers

## Phase 15 — Beta Readiness

Built in slices, each committed on its own. Checklist (from `development-roadmap.md`): rate limiting, quota enforcement, observability and alerting, privacy policy, export and deletion, breach response plan, restore drill, uptime monitoring.

**Slice 1 - rate limiting and constant-time login: done**
- [x] Per address: a general ceiling (300/min), a tighter one for sign-in, Google sign-in and password reset (20 per 5 min), and one for registration (10/hour)
- [x] Per signed-in user: statement uploads (10/hour), the assistant (20/min), insight writing and category suggestions (10/min), on top of the existing daily and monthly AI caps
- [x] Failed password guesses: 5 per 15 minutes per address and account, and 25 per hour per account across all addresses; the lockout applies to unknown emails exactly as to known ones, and a successful login clears it
- [x] A login always runs one password check (against a decoy hash when the account is unknown or Google-only), so an unknown email no longer answers faster than a known one
- [x] 429 responses carry `Retry-After`, a readable message, and the CORS headers (so the browser can show the message); only the rule name is logged, never an address or account
- [x] Caller address read from `X-Forwarded-For` by counting trusted proxy hops from the right (`RATE_LIMIT_PROXY_HOPS`), so a forged header cannot pick its own address
- [x] 9 unit + 10 integration tests (lockout, unknown email, owner not locked out by a stranger, spoofed header, per-user upload limit, CORS on a refusal); full suite 210 unit + 133 integration green

**Left in this slice:**
- [x] `RATE_LIMIT_PROXY_HOPS=1` on both Render services (Render adds one entry, confirmed from the one-time log line on staging and production and proven on staging with forged headers; 2 would have made every visitor share one address)
- [ ] The counters are in memory per instance and reset on restart (fine for one free-tier instance)

**Slice 2 - data export and account deletion, with a Settings page: done**
- [x] `GET /users/me/export`: one JSON file with the profile (sign-in methods, never the password hash) and every table of the person's data; internal ids and storage paths left out; rate limited
- [x] `POST /users/me/delete`: needs the word DELETE plus proof it is them (their password, or for a Google-only account a fresh Google credential for the same Google account); erases every row in foreign-key order, the account last, in one transaction, then removes the uploaded statement files; ends the session; rate limited
- [x] Deletion is checked by the database itself: the user row cannot be deleted while any row still points at it, so a table added later and forgotten here fails `UserDataIT` (confirmed by removing one table on purpose and watching the test fail)
- [x] Settings page (replaces the "coming soon" placeholder, sidebar link added): account facts, Download my data, Sign out everywhere, and a Delete account dialog; a wrong password leaves everything untouched
- [x] 7 new integration tests (export content and exclusions, bystander untouched, files removed, email reusable, wrong proof deletes nothing, CSRF and session required, Google-only proof); full suite 210 unit + 140 integration green

**Left in this slice:**
- [ ] Export is JSON only (no CSV), built in memory (fine for personal volumes, not for hundreds of thousands of rows)
- [ ] Statement files on the free host live on its temporary disk; erasure removes what is there

**Slice 3 - monitoring, retention, privacy and the written plans: done**
- [x] Request metrics in memory (requests, server errors, rate-limit refusals, failed sign-ins, latency histogram) and an `ops-metrics` log line every five minutes with traffic
- [x] Alerts to a webhook of your choice (`ALERT_WEBHOOK_URL`; ntfy.sh needs no account; Slack and Discord supported): sustained server errors, a burst of rate-limit refusals, and AI use at 50%, 80% and 100% of each monthly cap; deduplicated, never carrying personal data; log-only when no URL is set
- [x] Liveness (`/health`, no database) and readiness (`/health/ready`, checks the database) are separate; AI is in neither
- [x] D-06 decided and built: the uploaded PDF is deleted as soon as its import commits (kept while awaiting review, since a failed statement is re-read from it); account deletion removes any file still held
- [x] Found while writing the policy: transaction descriptions returned by the assistant's search tools went to the model unredacted (only categorisation redacted). Now every name and description the assistant or the insights send passes through `PiiRedactor` (long digit runs and the bank part of UPI ids removed) inside `UntrustedText`; test added
- [x] Public privacy policy page (`/privacy`, linked from sign-in, sign-up and Settings), written to match what the code does and marked as a draft pending legal review; contact address in `lib/legal.ts` still to be set
- [x] `docs/07-quality/incident-response.md` (breach plan) and `docs/08-devops/backup-and-restore.md` for the real Neon setup, plus `scripts/restore-drill-neon.sh`, which checks row counts and that RLS policies, forced RLS and foreign keys survive a restore; run once on local test data (passed)
- [x] Full suite 226 unit + 142 integration green

**Left before the beta opens (these need you):**
- [x] `RATE_LIMIT_PROXY_HOPS` set to 1 and confirmed (see above)
- [x] Alert channel: ntfy topic set as `ALERT_WEBHOOK_URL` on both Render services and as a GitHub secret; a test message was sent (13 October 2026) - confirm it reached your phone
- [ ] Uptime monitoring: `.github/workflows/uptime.yml` checks `/api/v1/health` every five minutes once merged into `main` (not `/health/ready`); add the `ALERT_WEBHOOK_URL` repository secret to be pushed a message
- [x] Restore drill against Neon ran through GitHub Actions and passed (recorded in `backup-and-restore.md`); the monthly schedule is live on `main`
- [ ] Still to do by hand: one rehearsal from a Neon branch made from a past point in time, and fill in Neon's restore window
- [x] `PRIVACY_CONTACT_EMAIL` set (Deepanshu.dev.ai098@gmail.com); policy re-read against the code on 13 October 2026 and four inaccuracies fixed. Still open: the other contacts in `incident-response.md`, and a review by someone qualified of the privacy policy, the deletion path and the breach notification steps (the plan names this explicitly)
- [ ] Walk the first-hour steps of the incident plan once on staging

**Phase 15 exit gate:** the internal-to-beta checklist above is complete.

## Progress while saving (after Phase 15)

**Done:**
- [x] A thin progress bar across the top of the page whenever any call to the server is in flight (saving, deleting, loading), so every action shows it is working with no per-button code; it appears only if the call takes more than a moment
- [x] Every button whose label says it is working ("Saving…", "Uploading…", "Confirming…") now shows a spinner and cannot be clicked twice
- [x] A dimmed overlay with a message for the slow actions that change things: reading an uploaded statement, suggesting categories, importing, retrying a failed statement
- [x] Per-row feedback on the review screen ("Import anyway", "Skip this row", "Undo") and a spinner beside the "Paid from" choice while it saves
- [x] Verified in a browser with the network slowed on purpose; motion is off for people who ask for less

## Phase 16a — Bulk Categorization

**Done:**
- [x] Tick rows on the statement review screen and on the Transactions page (a header box selects all; on Transactions "Select all N matching" selects every transaction matching the filters, up to 500), then a bar at the bottom sets a category and/or merchant on all of them
- [x] "Remember these payees" (on by default on the review screen) stores the choice per payee and fills the other untouched rows of the same payees, as editing a single row already did
- [x] One server operation (`BulkCategorizationService`) for both screens: every row must be the person's own (and the statement still awaiting review) or nothing changes; one database transaction; at most 500 rows
- [x] Undo for the last bulk change: the response carries what was replaced and sending it back restores the rows, and forgets or restores any payee rules the change touched; a skipped row stays skipped
- [x] On Transactions, transactions divided across categories are left alone and counted in the message (their category lives on the splits)
- [x] 12 new integration tests (own rows only, whole batch refused for a stranger's row, another statement's row, deleted transactions, imported statements, undo exactness, remembering and un-remembering a payee, splits); full suite 226 unit + 154 integration green; used in a browser end to end

**Left:**
- [ ] A bulk change is not recorded anywhere beyond the undo notice (no history list)
- [ ] The category list in the bar is one flat alphabetical list

## Phase 16b — Assistant Proposals

**Done:**
- [x] Ask in the assistant panel ("put my Uber rides in Travel", "everything under 100 is Food", on the statement review screen "these rows") and it answers with a card listing the exact rows and the category; **nothing is changed until you press Apply**, which is your own request, not something the assistant can do
- [x] One new assistant tool, `propose_category_change`, that only prepares: it resolves the filters to concrete rows from your own records, freezes them as a proposal (`assistant_proposals`, V25, row-level security, 15 minutes, applied once) and returns the card; there is no tool that applies, confirms or cancels
- [x] Apply runs the same operation as manual bulk edit (all rows must still be yours and eligible, or nothing changes) and offers Undo on the card; Cancel is there too; an expired or already-used card says so; a newer proposal replaces an older waiting one
- [x] Limits on what it will prepare: at least one filter (no "change everything"), at most 200 rows, exact matches only (never a spelling guess), only an existing category or merchant, transactions divided across categories left out, one card per message; names that read like instructions are hidden from the model as before
- [x] The assistant knows which statement is open for review (the screen tells it; the server checks it is yours and still awaiting review); approved changes redraw the Transactions list and the review screen
- [x] 17 integration tests with a scripted model (card without change, apply once, undo, cancel, replacement, someone else's card, no apply tool, a hostile description, refusals, 200-row cap, splits, statement scope, deleting an account with a pending card) and 5 unit tests on expiry; full suite 242 unit + 174 integration green; the card checked in a browser (apply and undo)
- [x] Caught by the full suite, not by the new tests: a first design passed the screen context through a default method on the tool interface, which silently ran every tool outside its transaction so every search returned nothing (row-level security hides everything without the tenant); now a separate interface, with the reason written on it

**Left:**
- [ ] Not tried against the real Mistral model (the scripted model proves the wiring and the refusals, not how well the model chooses filters); worth a few real requests on staging with the AI key
- [ ] Only categories and existing merchants can be set; no creating merchants, renaming or deleting from chat
- [ ] The assistant cannot propose a change to several groups in one message

## Phase 17 — Balances

**Done:**
- [x] Adding or editing an account asks, optionally, for what it holds now (for a credit card: what you owe right now) and the date that is true for, plus a credit limit on cards; skipping is fine and it can be added later from the account's card
- [x] The balance is entered once and then follows your confirmed transactions (`opening_balance` and `balance_as_of`, V26): nothing is stored per day, so correcting or deleting a transaction, or re-entering the balance, corrects every month at once; an account that was never given a balance says so instead of showing zero
- [x] A new Balances tab with a month picker (back five years, never forward past this month): per currency, what is in your accounts, what is owed on cards (and how much of the limits that is), net position and spending; an account card each with the figure now or at month end, start to end of the month, spent, money in and out, a card's limit used and available credit, and six months of spending; a "where the spending came from" split; a short "worth a look" list (card over or near its limit, card spending up, balance falling fast, overdrawn, one account behind most of the spending, an account with no balance) worded on the screen from figures the server computes by fixed rules, no model
- [x] Accounts show the same figures on their cards; the assistant has an `account_balances` tool over the same service, so all three agree
- [x] "Spent" means what the dashboard means by it (expenses, fees and interest, less refunds); transfers, card payments, cash withdrawals and income move money and are not spending
- [x] 10 unit tests on the arithmetic (every direction, the anchor day, going backwards, months either side of the anchor), 11 integration tests (balances follow transactions, card owed and limit used, card payment lowers the debt, a transfer moves both, deleted transactions and inactive accounts, another person's accounts never visible, validation of dates and limits, a month in the past, an account with no balance) and one assistant test; full suite 252 unit + 186 integration green; the new tab, the account form and the phone layout checked in a browser
- [x] Caught while testing: a card payment dated a few days back could fall in the previous month and make a month-based test fail; the test now dates things today

**Left:**
- [ ] No payment due date or minimum due for cards, and no reminder before one
- [ ] No low-balance threshold the person can set (only "overdrawn" and "fell by a fifth")
- [ ] The wording of "worth a look" is fixed text, not written by the assistant
- [ ] The balance is taken to already include every transaction dated on or before its date, so an "as of" date earlier than the day the figure was really true counts the transactions in between twice (the form defaults to today to avoid it)
- [ ] Spending is not yet split by category on this tab (the Dashboard does that)

## Public landing page and search basics

**Done:**
- [x] `/` is now a public landing page (what Spendwise does, the six things it does, three steps, Create account and Log in); the dashboard moved to `/dashboard`, and signed-in visitors to `/` are sent there. The page draws at once for everyone, without waiting on the sign-in check, so a crawler or a cold server never sees a spinner instead of text
- [x] The copy names only what is built today: the six statement formats (HDFC, SBI, Axis, Bank of Baroda, Ujjivan, Paytm), balances, budgets, goals, recurring payments, the assistant, export and delete. No claim of "all Indian banks", no pricing claim
- [x] Title, description, canonical link, social preview tags and a `WebApplication` structured-data block in `index.html` (so a crawler that reads only the raw HTML sees them); each public page (home, login, register, privacy) sets its own title, description and canonical address when it opens
- [x] `public/robots.txt` allows `/`, `/privacy`, `/login`, `/register` and blocks every signed-in page and `/api/`; `public/sitemap.xml` lists only the home page and the privacy policy; the canonical address is the production site, so the staging copy never competes with it
- [x] Checked in a browser: the landing page on desktop and a 375px phone with no sideways scroll, `robots.txt` and `sitemap.xml` served as files, a signed-out visit to `/dashboard` going to the login page

**Left:**
- [ ] The production address is still a `vercel.app` one; Google will list it for the exact name "Spendwise" but a custom domain is what lets it rank for general searches (the canonical and sitemap addresses are in `index.html`, `robots.txt`, `sitemap.xml` and `lib/pageMeta.ts` and must change with it)
- [ ] After deploying, register the production address in Google Search Console, submit the sitemap and request indexing (done by the owner, not by the app)
- [ ] No preview image for shared links (the social card is text only)
- [ ] The page text is drawn by the browser, which Google runs, but it is slower to index than server-written HTML; pre-rendering the landing page is the next step if it is slow to appear

## Public bank pages and FAQ

**Done:**
- [x] One public page per supported statement format at `/import/<name>` (HDFC Bank, State Bank of India, Axis Bank, Bank of Baroda covering both the net-banking export and the bob World app, Ujjivan Small Finance Bank, Paytm UPI history): what is read (the columns from each reader), how to import, what to know, and links to the others; each sets its own title, description and canonical address, and an unknown name goes to the home page
- [x] A "statements you can import" list linking to those pages, and a ten-question FAQ, on the landing page; all the wording lives in `frontend/src/lib/publicContent.ts`, written from what each reader and the upload code really do (a text PDF up to 10 MB, a password used once and never kept, the PDF deleted on confirm, no bank login)
- [x] The six pages are in `sitemap.xml` and allowed in `robots.txt`; the home page and the bank pages share one header and footer (`LandingShell`) so they link to each other
- [x] A wrong claim caught and removed while writing it: the landing page said Spendwise turns "your bank and credit card statements" into a picture of your money, but credit card statement import does not exist (only bank account PDFs and Paytm's UPI history); the text now says bank statements and card spending, and the FAQ says plainly that card statements cannot be imported yet
- [x] Two details checked against the readers before publishing: Paytm payments with no +/- sign are skipped as transfers between your own accounts (not held for review), and the Bank of Baroda net-banking layout works out money in or out from the running balance

**Left:**
- [ ] When a statement reader is added or changed, `publicContent.ts` and `public/sitemap.xml` must be updated by hand; nothing checks that the pages still match the readers
- [ ] The pages are drawn by the browser, so Google reads them after running the app; pre-rendering them is the step if they are slow to appear
- [ ] No page yet for a credit card statement, because there is no importer for one

## Page-load speed

**Found:** two separate causes. (1) Every page fetched its data in an effect and threw it away when you left, so going back to a page showed an empty skeleton and reloaded everything. (2) The free Render backend sleeps after a quiet spell; on 2026-12-20 a cold start took 164 seconds (a 502 after 120 s, then 64 s more), while a warm call to the cheapest endpoint takes about 0.4 s. The GitHub uptime workflow meant to keep it awake only actually runs every few hours (GitHub throttles scheduled runs), so it does not.

**Done:**
- [x] A small in-memory page cache (`lib/queryCache.ts`) and one hook (`lib/useCachedQuery.ts`): a page shows what it showed last time at once and refreshes behind it; data loaded in the last 30 s with nothing changed since is not fetched again. Used by Dashboard, Transactions (one entry per filter and page), Balances (per month), Statements list, Budgets, Goals, Recurring and the dashboard insight card
- [x] Every call that changes data (any non-GET except the read-only POSTs for the assistant chat, monthly insight and recurring detection) marks the whole cache stale, so the next visit refetches; a request that was already in flight when a change happened is also treated as stale
- [x] The cache is emptied whenever the signed-in person changes or signs out, so one person never sees another's data on the same tab
- [x] The signed-in pages are loaded only when first opened (main script 436 kB to 333 kB, 126 kB to 103 kB compressed) and fetched quietly in the background once the app shell is up; the built files in `/assets` are cached for a year (`vercel.json`), they were being revalidated on every load
- [x] Any page opened by anyone sends the cheapest possible request to the backend (`lib/warmBackend.ts`) so a sleeping backend starts waking before they reach Log in
- [x] Checked against a stub API with a 1.5 s delay: a first visit waits, a revisit appears in about 12 ms with no request, a change or 30 s makes the next visit show the old data at once and refresh it, signing out empties the cache, and all nine signed-in pages open without errors

**Left:**
- [ ] The cold start itself is not fixed by any of this: it needs the backend to stay awake (a paid Render instance, or an outside pinger that really runs every 5 minutes) and, with more CPU, would also start faster
- [ ] Render's free plan gives a shared 750 instance-hours a month across the free services in the workspace; keeping production awake around the clock uses about 744, so staging cannot also stay awake
- [ ] The assistant panel, Accounts page (reads the shared reference data) and the statement review screen are not cached
- [ ] Pages still fetch on the server side as before: the dashboard makes five calls at once, which on the free instance's small CPU is slow when warm too; measuring real endpoint times on staging is the next step if it still feels slow

## Ujjivan statement reader

**Found:** the first real Ujjivan statement (a savings account PDF, about three weeks, 15 rows) showed the earlier reader, written from a guess, could not read it at all: the bank's name is not in the extracted text (logo and footer are images), every row has two dates and a narration that wraps over up to three lines, there is a single amount column with no debit/credit marker, and amounts use Indian digit grouping (lakhs, e.g. 1,07,250.00).

**Done:**
- [x] `UjjivanStatementParser` rewritten against the real layout: recognised by Ujjivan's column header, a two-date row and the bank's IFSC (`UJVN0…`) or name; reads wrapped narrations, joining the pieces with or without a space by how full the wrapped line was; works out debit or credit from the running balance starting at the opening balance in the statement's own summary, with the narration's `UPI/DR`, `UPI/CR`, `NACH_DR` marker as the backup; takes the period from the statement header; keeps the UPI reference so the same payment matches a Paytm or other bank statement
- [x] `UjjivanDescriptionCleaner`: UPI rows show the payee name the bank prints (a known brand by its proper name), auto-debits show the payee without the date
- [x] Checked on the real file: 15 rows with the debit count, credit count, both totals and the closing balance all equal to the statement's own printed summary, and the period equal to the one in its header; detected as Ujjivan in either parser order
- [x] The committed sample (`samples/UJJIVAN.txt`) and unit tests use invented names, numbers and amounts in the real layout; the real PDF is never committed
- [x] The public Ujjivan page and `adding-a-bank.md` now describe the real layout and mark Ujjivan as verified on a real statement

**Left:**
- [ ] Only one real Ujjivan statement (savings account, one month, no multi-page narration split across a page break): a statement where a single transaction runs over a page break has not been seen
- [ ] The reader skips a row whose amounts it cannot find rather than guessing; nothing yet compares the parsed totals with the statement's own summary and warns if they differ
- [ ] Truncated payee names (the bank cuts them short) are shown as printed

## Transfers between your own accounts

**Found:** the first real imports showed income inflated by money that only moved between the user's own accounts. Two causes: (1) a UPI Lite load from the bank (`.../UPILITE/LOAD/LITE`) was classified as a plain expense; (2) a payment that appears in two statements (money out of BOB, the same money into Ujjivan, one UPI reference and amount) was treated as a duplicate whatever its direction, so whichever statement was imported second lost its leg and the other leg stood alone as income or spending.

**Done:**
- [x] UPI Lite loads are classified as transfers (out for a debit, in for a credit)
- [x] An exact-reference match is a duplicate only when both rows are on the same side; opposite sides in different accounts are the two halves of a transfer
- [x] On confirm, a row whose same-reference, same-amount counterpart is already imported in another account on the opposite side is imported as one half of a linked transfer and the counterpart is converted to the other half (`TransferPairing`, `Transaction.becomeTransferLeg`); works whichever statement is imported first; transfer and card-payment types are kept
- [x] Repair for data imported before this: `POST /transactions/pair-transfers` (button "Find transfers between my accounts" on the Transactions page) links stored pairs and re-adds legs that were skipped as "duplicates"; safe to run again
- [x] Unit tests for each rule and the repair service, and integration tests that import a money-out and a money-in statement into two accounts in both orders; `mvn verify` green (279 unit, 189 integration)

**Left:**
- [ ] A transfer with no UPI reference in either statement (NEFT, IMPS between own accounts) is still not recognised unless its narration says self/own account
- [ ] A payment to the user's own phone number or name is not recognised as a transfer unless the other statement is imported too
- [ ] The repair cannot restore a leg whose statement was imported but whose rows were rejected by hand

