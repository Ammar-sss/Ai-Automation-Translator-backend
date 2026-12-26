# Production Readiness Audit: `translatorservice`

**Documentation reconciliation:** 2026-12-26 (the scorecard below retains the earlier static assessment; scores were not recalculated in this pass)
**Stack:** Java 25, Spring Boot 4.1.3, PostgreSQL (Neon) + Flyway, Redis (Lettuce), Caffeine, Spring AI (Google GenAI), ElevenLabs

**Scope notes**
- `AUDIT_BASELINE.md` was read first. R-01 to R-13 were not re-audited.
- This update reconciles audit claims with the current source/configuration; it is not a fresh full security or deployment assessment.
- Accepted tradeoffs I-1 (Redis fail-closed), I-4 (virtual threads off) and I-7 (custom `Response` envelope) are not reopened.
- R-14 (proxy trust) is mentioned only where it changes a finding.
- No IDOR (one user reading another user's data) was found in vocabulary or profile routes.
- This document has no code. Fixes are described as concepts and tasks.

---

## 1. Executive Scorecard

| Pillar | Weight | Score | Main reason |
|---|---|---|---|
| Security & Compliance | 35% | **6.5 / 10** | Proxy/IP trust is unverified; no audit trail or admin MFA. |
| Performance, Scalability & Reliability | 35% | **5.5 / 10** | DB pool of 5. No circuit breaker. Monitoring is blind. No staging load-test result. |
| Business Logic & Domain Integrity | 30% | **6.0 / 10** | Atomic updates are used well. Race and rule gaps remain in registration, resend and admin actions. |
| **Overall Readiness** | | **6.0 / 10** | |

- **Tier 1, Real-World Production Ready?** **Conditional Pass, not sign-off.** Code-side protections are implemented for several findings, but open application tasks and deployment evidence listed below remain.
- **Tier 2, Enterprise Grade Ready?** **Fail.**

### What could not be verified
- **Proxy and edge setup:** production proxy IP ranges (R-14). Whether Render or a CDN filters abusive traffic.
- **Capacity and database:** Render plan, replica count, Neon connection limits. Whether backups exist and have been restore-tested.
- **Gemini retry:** whether `AiConfig -> googleGenAiRetryTemplate` is actually used by the Gemini chat model. `AiConfigTest` tests the bean alone.
- **Jackson mappers:** the code uses a Jackson 2 `ObjectMapper`, while `pom.xml` also sets a Jackson 3 BOM. It is unclear which mapper Spring MVC uses. Two mappers could behave differently.
- **Email and Redis:** SMTP domain setup (SPF, DKIM, DMARC). Whether production Redis has a password and TLS.
- **Logs and alerts:** where logs go and who receives alerts.
- **Readiness probe:** Production readiness includes both `db` and `redis` (`application-prod.properties`). Redis-dependent routes fail closed when Redis is unavailable; Redis therefore also affects the shared readiness result.

---

## 2. Critical Blockers

### B1. Anonymous requests drain the shared daily quotas — fixed in code
- **Location:** `RateLimitFilter -> doFilterInternal`, `consumeDaily`, `getRateLimitUserKey`. Also `SecurityConfig -> defaultSecurityFilterChain` (filter order).
- **The problem:** The rate-limit filter runs before the "must be logged in" check. A call with no token has no user, so the filter uses the caller's IP as the "user". It still counts the call against the global daily counters (5000 translate, 2000 TTS). Each IP can pass 300 translate and 100 TTS calls per day, and each one uses a global slot. About 17 IPs empty the translate pool and about 20 IPs empty the TTS pool. Quota is also charged for cache hits, failed provider calls, and calls the bulkhead later rejects. It is never given back.
- **Real-world impact:** A cheap denial of service (an attack that makes a feature unavailable). Every real user gets "Daily limit reached". The attack can repeat daily. Many IPs are easy to get, and IPv6 makes it easier.
- **How to fix (concept):** Reject unauthenticated calls to protected routes before any shared counter is touched. Give anonymous traffic only a small per-IP bucket. Charge the global quota only after authentication and after the cache check. Refund it when the provider fails.

**Tasks**
- [x] Keep unauthenticated requests out of daily provider quotas; anonymous requests use only a 5/minute IP bucket.
- [x] Add a small per-IP bucket for anonymous traffic only.
- [x] Move global-quota charging to the authenticated AI client cache-miss body.
- [x] Refund user and global quota when the provider call fails.
- [x] Do not charge quota for requests rejected by the bulkhead (quota reservation occurs after the filter).
- [x] Add tests: anonymous flood does not reduce daily quota; cache hit does not charge; provider failure refunds.

Verification: targeted unit and API lifecycle tests pass. The quota implementation uses Redis atomic scripts; production Redis behavior still depends on the platform connectivity check below.

### B2. Database capacity and sustained traffic — code controls added; capacity sign-off open
- **Location:** `RateLimitFilter`, `VocabularyServiceImpl -> confirmTermSave`, `AuthFilter -> doFilterInternal`, and `application-prod.properties -> spring.datasource.hikari.maximum-pool-size`.
- **Implemented:** Per-user read/write rate limits cover data routes, and vocabulary writes enforce a 5,000-term per-user cap while holding the user's database row lock.
- **Remaining risk:** Every authenticated request still requires a database-backed user lookup, the Hikari pool remains five connections, and no staging result establishes safe sustained throughput against the deployed Neon/Render limits.
- **How to finish:** Run the abusive-user and normal-traffic k6 scenarios on staging, record latency/error rates and database pool behavior, then size Hikari only after confirming Neon limits and replica count.

**Tasks**
- [x] Add per-user rate limits for data reads and writes across vocabulary, users, admin, and roles routes.
- [x] Add a maximum of 5,000 terms per user, enforced while holding a lock on that user's database row.
- [x] Add an abusive-user scenario to `load-test.js` (45 writes/minute from one account, with cleanup).
- [ ] Run the k6 profile on staging and record p95 and error rates.
- [ ] After measuring, size Hikari against Neon limits and replica count.

The code-side protections are implemented and covered by tests. Staging k6 execution and Hikari sizing still require the staging endpoint and Render/Neon plan limits.

### B3. First-admin password rotation policy — partially fixed
- **Location:** `AuthController`, `UserController`, `PasswordManagementService`, and `AdminSeeder`.
- **Implemented:** Password recovery by emailed one-time code, authenticated password change, self-service account deletion, session revocation after password changes, and production rejection of weak/placeholder admin seed passwords.
- **Remaining risk:** There is no forced-password-change state or first-login flow for the seeded administrator. The production seed guard prevents a known weak password but does not ensure the administrator rotates the configured credential after initial access.
- **How to finish:** Add a persisted first-admin password-change requirement and enforce it in authentication/authorization until the administrator changes the password; cover the flow with tests.

**Tasks**
- [x] Implement password reset with a generic request response, hashed single-use code, attempt cap, expiry, and tests.
- [x] Revoke refresh sessions after reset or password change.
- [x] Add authenticated change-password requiring the current password.
- [x] Add authenticated self-delete with password confirmation.
- [x] Make `AdminSeeder` reject placeholder or weak production passwords.
- [ ] Add and enforce a first-admin password-change requirement.
- [x] Add tests for the implemented recovery, password-change, and account-deletion flows.

### B4. Shared-IP throttles may block legitimate users
- **Location:** `RateLimitFilter -> resolveLimit`, `consumeDaily`, `getClientIpKey`.
- **The risk:** Auth routes are limited to 10 per minute per IP per path, and registration to 20 per day per IP. Mobile carriers and shared Wi-Fi put many people behind one public IP (CGNAT, carrier-grade network address translation). Access tokens last 15 minutes, so refresh traffic is steady. Shared-IP traffic could cause legitimate 429 responses; actual impact has not been measured.
- **Real-world impact:** Real users get 429 on login, refresh and sign-up. Attackers with many IPs, or an IPv6 range where each address counts separately, bypass the limit. If R-14 is wrong, all users share one proxy IP, which is worse.
- **How to fix (concept):** Key limits by account and IP together. Use a separate, higher limit for refresh, keyed by token owner. Group IPv6 by /64 prefix. Add a bot challenge on registration.

**Tasks**
- [ ] Add a per-account key (normalized email) in addition to the per-IP key on login.
- [ ] Give `/auth/refresh` its own limit, keyed by token owner.
- [ ] Group IPv6 addresses by /64 prefix when building the IP key.
- [ ] Raise or reshape the daily registration limit, and add a bot challenge.
- [ ] Confirm trusted proxy ranges (R-14) before relying on any IP-based key.

### B5. Provider failures become full feature outages
- **Location:** `ConcurrencyBulkheadFilter -> doFilterInternal`, `permitsFor`. Also `SpringAiTranslationClient -> translate`, `ElevenLabsClient -> synthesize`, `AiConfig`.
- **The problem:** There is no circuit breaker (a switch that stops calling a failing service for a short time). When Gemini is slow, up to 40 translate requests wait about 10 seconds each. The bulkhead (a cap on how many requests of one type run at once) sits at the filter level, before the cache. Once the 40 permits are stuck, cached answers also get 503, even though they need no provider.
- **Real-world impact:** A short Gemini or ElevenLabs slowdown can stop the whole feature, including cached words, because the filter-level bulkhead runs before the cache lookup.
- **How to fix (concept):** Add provider circuit breakers with fast failure and evaluate moving the concurrency cap behind cache hits. Provider failures already refund the associated user/global quota.

**Tasks**
- [ ] Move the concurrency cap from the filter to the provider call (after cache lookup).
- [ ] Add a circuit breaker for Gemini and one for ElevenLabs.
- [ ] Confirm the retry bean is really used by the Gemini client; add a test that proves it.
- [ ] Add a TTS cold-miss duplicate-call test or accept it in the baseline.
- [ ] Return fast, clear errors when a circuit is open.

### B6. Last-admin deactivation and recovery — code protections implemented; database concurrency verification open
- **Location:** `UserServiceImpl` deactivation and role-management operations.
- **Implemented:** Self-deactivation and deactivation of the last enabled administrator are blocked; administrator-only role assignment/removal is available and protects the last enabled administrator.
- **Remaining risk:** The safeguards and role changes have unit/service coverage, but PostgreSQL concurrency behavior has not been verified in the database.

**Tasks**
- [x] Block self-deactivation.
- [x] Block deactivating the last enabled admin under the administrator-role lock.
- [x] Provide an administrator-only role assignment/removal path.
- [x] Add unit tests for the safeguards; PostgreSQL concurrency verification remains outstanding.

---

## 3. Other Confirmed Findings

| # | Finding | Location | Task |
|---|---|---|---|
| F1 | **Pending account takeover.** Re-registering an unverified email used to overwrite its password. | `AuthServiceImpl -> registerInTransaction` | - [x] Preserve the original credentials for unverified accounts; duplicate registration only reissues verification. |
| F2 | **Race breaks the "generic answer" rule.** Two parallel resend or register calls can fail on the V5 unique index and return 409. That answer exists only when an unverified account exists, so it reveals the email. | `EmailVerificationServiceImpl -> issueVerificationCode`, `GlobalExceptionsHandler -> handleDataIntegrity` | - [ ] Catch the V5 conflict in the verification flow and return the same generic answer. - [ ] Add a concurrent test on PostgreSQL. |
| F3 | **Lockout abuse.** Five wrong passwords lock an account for 15 minutes from any IP. An attacker can keep a victim locked out. | `AuthServiceImpl -> login` | - [ ] Add per-IP plus per-account throttling before the account lock. - [ ] Consider notifying the user by email on lockout. |
| F4 | **Gap inside R-07.** `UpdateUserProfileRequest` lacked a null-character check. | `UpdateUserProfileRequest` | - [x] Add the same NUL pattern used in `RegisterRequest`. - [x] Add a validation test. |
| F5 | **Misleading name in security code.** The helper's result described the opposite of its name. Reuse of a logout-revoked token intentionally ends all of that user's sessions. | `RefreshTokenServiceImpl -> shouldRevokeAllSessionsForReusedToken` | - [x] Rename the method to match its meaning. - [x] Document and test logout-token replay behavior. |
| F6 | **PII in logs.** Duplicate-key details can include an email or a vocabulary word. Role handlers log raw admin input. | `GlobalExceptionsHandler -> handleDataIntegrity`, `RoleServiceImpl` | - [x] Log only the constraint name, not the full exception message. - [x] Drop raw role input from logs. |
| F7 | **Session table growth.** No limit on refresh tokens per user. Cleanup deletes in one statement under the 10 s query timeout, so a large backlog may never finish. | `TokenCleanupService -> deleteExpiredTokens` | - [ ] Cap active refresh tokens per user. - [ ] Delete in small batches. |
| F8 | **Dev config exposure.** `compose.yaml` published Redis and Postgres on all interfaces. `.env.example` had a weak DB password. | `compose.yaml`, `.env.example`, `AdminSeeder` | - [x] Bind dev ports to localhost only. - [x] Use clearly fake placeholders. - [x] Reject placeholder/weak production admin passwords at startup. Production DB-secret validation remains unimplemented. |

---

## 4. Enterprise Gap Analysis

### To handle 100x more traffic
- Every authenticated request reads the DB. At 100x you need cached auth state that works across replicas.
- Caffeine caches live inside each instance. More replicas mean more cold caches, more provider calls and more cost, while the quota stays global. A shared cache is needed.
- Verification and password-reset mail use the transactional database outbox introduced in V11, with persisted retry/backoff and at-least-once delivery. A crash after SMTP accepts a message but before the outbox marks it sent can cause a duplicate. Mail metrics are not exposed through the currently enabled Actuator endpoints.
- `TokenCleanupService` and `AdminSeeder` run on every replica, with no leader lock.
- No load-test result exists.

### To pass a SOC2 or ISO27001 audit
- **Audit trail:** no audit log for admin actions or auth events (failed logins, lockouts, deactivations, deletions).
- **Observability:** application counters exist, but metrics are not exposed through Actuator; alerts, correlation IDs, and structured logs are not established.
- **Keys and authentication:** one static JWT key with no rotation and no key ID. No MFA for admin. Old-style password rules with no breached-password check.
- **Privacy:** self-service account deletion is available, but data export and a complete retention policy are not documented. User text goes to Google and ElevenLabs, so a privacy notice and processor agreements are needed (not verifiable here).
- **Supply chain:** No image signing or SBOM. The `.trivyignore` exceptions expire on 2027-01-11, and the publish pipeline will start failing then unless the base image is fixed. GitHub reports `main` as protected, but the required status-check list needs authenticated settings access to verify.
- **Deploys:** the workflow requires Render settings, scans before publishing, deploys the commit-tagged image, and checks deploy status plus readiness. A manual rollback procedure is documented; database migrations still run at startup and require backward compatibility.

### For a larger engineering team
- No OpenAPI contract. The Flutter client depends on an informal envelope.
- Business code reads the web security context directly (`UserServiceImpl -> getCurrentUser`, used by `VocabularyServiceImpl`). This is a hidden link to the web layer.
- PostgreSQL-specific behavior remains incompletely verified: the admin-role lock and V5 partial-index race need concurrency tests, and the last recorded migration run covered only V1–V8. The current compatibility test expects V12 and must be run against disposable PostgreSQL to establish V9–V12 compatibility.
- JaCoCo now generates a report and enforces a 40% bundle line-coverage minimum during `verify`.

---

## 5. Top 5 Prioritized Action Items

1. **Finish administrator credential lifecycle (B3).** Add and test the forced first-admin password-change flow.
2. **Validate database protection (B2).** Run the staging k6 abuse scenario and size Hikari against measured limits.
3. **Verify and reshape shared-IP limits (B4).** Confirm R-14, then combine account and IP keys and address registration abuse.
4. **Contain provider failures (B5).** Move concurrency control behind cache misses and add circuit breakers.
5. **Improve visibility.** Expose protected metrics and alerts, including mail counters and cache hit rates.

---

## 6. Full Task Backlog

### Phase 0: Verify unknowns (before any fix)
- [ ] Confirm production proxy IP ranges and trusted-proxy config (R-14).
- [ ] Record the Render plan, replica count and Neon connection limit.
- [ ] Confirm backups exist, and run one restore test.
- [ ] Confirm which Jackson mapper Spring MVC uses, and align the dependencies.
- [ ] Confirm the Gemini retry bean is wired into the chat model.
- [ ] Confirm Redis has a password and TLS in production.
- [ ] Check SPF, DKIM and DMARC for the sending domain.
- [x] Include `redis` in production readiness; Redis is required by rate limits and quotas.

### Phase 1: Launch blockers (B1 to B4, B6)
- [x] B1 tasks (quota order, refunds, anonymous bucket, tests).
- [ ] B2 staging k6 run and measured Hikari sizing (code-side limits and cap are implemented).
- [ ] B3 first-admin forced password-change flow (password reset/change, self-delete, and production seed guard are implemented).
- [ ] B4 tasks (account plus IP keys, refresh limit, IPv6 prefix, bot challenge).
- [ ] B6 PostgreSQL concurrency verification for the implemented deactivation and role-assignment safeguards.
- [x] F1 (pending account takeover protection).
- [ ] F2 (generic answer race).

### Phase 2: Reliability and visibility
- [ ] B5 tasks (cap behind cache, circuit breakers, fast failure).
- [ ] Expose a protected metrics endpoint (mail counters, cache hit rates, bulkhead rejections, rate-limit rejections).
- [ ] Add alerts: 5xx rate, 503 rate, DB pool wait, provider error rate, mail failure rate.
- [ ] Add correlation IDs and structured logs.
- [ ] F3 lockout throttling, F7 refresh-token retention, and F8 production database-secret validation.
- [x] F4 NUL validation, F5 replay-helper naming/behavior, and F6 PII-safe integrity/role logging.
- [ ] Batch the token cleanup and cap tokens per user.
- [x] Add a durable notification-email outbox (V11); validate production delivery/operations separately.

### Phase 3: Compliance and scale
- [ ] Add an audit log for admin and auth events.
- [ ] Add JWT key rotation with a key ID.
- [ ] Add MFA for admin accounts.
- [ ] Add a breached-password check and modernize password rules.
- [ ] Add data export and retention policy; publish a privacy notice; review processor agreements.
- [x] Pin GitHub Actions by commit hash.
- [ ] Add an SBOM and image signing.
- [ ] Re-check the `.trivyignore` exceptions before 2027-01-11.
- [x] Deploy the scanned commit-tagged image and document a Render rollback procedure.
- [ ] Run migrations as a separate deploy step.
- [ ] Add leader locking for scheduled jobs and the admin seeder.
- [ ] Move to shared caching for translations and TTS.
- [ ] Cache auth state in a way that works across replicas.
- [ ] Publish an OpenAPI contract.
- [ ] Remove the direct security-context read from business services.
- [ ] Add PostgreSQL concurrency tests for the admin lock and V5 race; run the current V1–V12 migration compatibility test.
- [x] Add JaCoCo coverage reporting and a 40% line-coverage threshold.
- [ ] Verify which required checks `main` enforces in GitHub settings.

### Current item-by-item status

| Item | Status | Remaining work |
|---|---|---|
| B1 | **Fixed in code** | Production Redis connectivity is still a platform check. |
| B2 | **Partially fixed** | Run the staging k6 abuse scenario; size Hikari using Render/Neon limits. |
| B3 | **Partially fixed** | Password recovery/change, self-delete, session revocation, and weak/placeholder seed rejection are implemented and covered. Forced first-admin password change remains. |
| B4 | **Not fixed; human verification required first** | Confirm R-14 proxy trust, then address account/IP limits, refresh limits, IPv6 grouping, and registration bot protection. |
| B5 | **Not fixed** | Provider-level bulkheads/circuit breakers and retry-wiring verification remain. |
| B6 | **Partially fixed** | Self/last-admin deactivation is guarded and role assignment exists; PostgreSQL concurrency verification remains. |
| F1 | **Fixed in code** | Duplicate registration no longer replaces an unverified user's credentials. |
| F2 | **Not fixed** | Handle verification uniqueness races generically; run a PostgreSQL concurrency test. |
| F3 | **Not fixed** | Add account/IP login throttling; decide on lockout notification. |
| F4 | **Fixed in code** | NUL validation and an HTTP validation test added. |
| F5 | **Fixed in code** | Helper renamed; logout-token replay behavior is documented and tested. |
| F6 | **Fixed in code** | Integrity logs contain constraint names only; role input is not logged. |
| F7 | **Not fixed** | Cap active refresh tokens and batch cleanup. |
| F8 | **Partially fixed** | Compose ports are loopback-only, examples are fake, and production admin passwords are validated. Production DB-secret validation remains. |

Human/platform checks still open: R-14 proxy trust, Render/Neon plans and connection limits, backups/restore, production Redis TLS/password and connectivity, SMTP SPF/DKIM/DMARC, Gemini retry wiring, staging k6 results, PostgreSQL concurrency checks, and operational alert/log verification.

### Sign-off checklist
- [ ] k6 staging run recorded (p95 and error rate within thresholds).
- [ ] No open HIGH findings.
- [ ] R-14 confirmed.
- [ ] Restore test passed.
- [ ] Alerts tested by a real failure drill.
