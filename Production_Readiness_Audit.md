# Production Readiness Audit: `translatorservice`

**Date:** 2026-12-14
**Stack:** Java 25, Spring Boot 4.1.2, PostgreSQL (Neon) + Flyway, Redis (Lettuce), Caffeine, Spring AI (Google GenAI), ElevenLabs

**Scope notes**
- `AUDIT_BASELINE.md` was read first. R-01 to R-13 were not re-audited.
- Accepted tradeoffs I-1 (Redis fail-closed), I-4 (virtual threads off) and I-7 (custom `Response` envelope) are not reopened.
- R-14 (proxy trust) is mentioned only where it changes a finding.
- No IDOR (one user reading another user's data) was found in vocabulary or profile routes.
- This document has no code. Fixes are described as concepts and tasks.

---

## 1. Executive Scorecard

| Pillar | Weight | Score | Main reason |
|---|---|---|---|
| Security & Compliance | 35% | **6.5 / 10** | No password recovery. Proxy/IP trust is unverified. No audit trail. |
| Performance, Scalability & Reliability | 35% | **5.5 / 10** | DB pool of 5. No circuit breaker. Monitoring is blind. No staging load-test result. |
| Business Logic & Domain Integrity | 30% | **6.0 / 10** | Atomic updates are used well. Race and rule gaps remain in registration, resend and admin actions. |
| **Overall Readiness** | | **6.0 / 10** | |

- **Tier 1, Real-World Production Ready?** **Conditional Pass.** Acceptable for a small launch after blockers B1 to B4 are fixed.
- **Tier 2, Enterprise Grade Ready?** **Fail.**

### What could not be verified
- **Proxy and edge setup:** production proxy IP ranges (R-14). Whether Render or a CDN filters abusive traffic.
- **Capacity and database:** Render plan, replica count, Neon connection limits. Whether backups exist and have been restore-tested.
- **Gemini retry:** whether `AiConfig -> googleGenAiRetryTemplate` is actually used by the Gemini chat model. `AiConfigTest` tests the bean alone.
- **Jackson mappers:** the code uses a Jackson 2 `ObjectMapper`, while `pom.xml` also sets a Jackson 3 BOM. It is unclear which mapper Spring MVC uses. Two mappers could behave differently.
- **Email and Redis:** SMTP domain setup (SPF, DKIM, DMARC). Whether production Redis has a password and TLS.
- **Logs and alerts:** where logs go and who receives alerts.
- **Readiness probe:** Redis is intentionally excluded from the readiness group so Redis outages do not mark routes that do not use Redis as unavailable. Rate-limited AI/auth routes still fail closed when Redis is unavailable.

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

### B2. No limits on database routes, and a connection pool of 5 — partially fixed
- **Location:** `RateLimitFilter -> resolveLimit` (no limit for `/vocabulary`, `/users`, `/admin`, `/roles`). Also `AuthFilter -> doFilterInternal` (one DB read per request), `VocabularyServiceImpl -> confirmTermSave`, `application-prod.properties -> spring.datasource.hikari.maximum-pool-size`.
- **The problem:** Only auth, translate and TTS have limits. Any verified user can call `POST /vocabulary` in a fast loop. Each save is up to about 13 inserts, because IDENTITY keys disable batching. Every request from every user also needs a DB connection for the login check, and the pool has only 5. There is no cap on terms per user.
- **Real-world impact:** One free account can slow or stop the service for everyone. Other requests wait up to 5 seconds, then fail with 503. Storage on Neon grows without limit.
- **How to fix (concept):** Add per-user write limits and a maximum number of terms per user. Add an "abusive user" case to the k6 staging test. Size the pool only after measuring.

**Tasks**
- [x] Add per-user rate limits for data reads and writes across vocabulary, users, admin, and roles routes.
- [x] Add a maximum of 5,000 terms per user, enforced while holding a lock on that user's database row.
- [x] Add an abusive-user scenario to `load-test.js` (45 writes/minute from one account, with cleanup).
- [ ] Run the k6 profile on staging and record p95 and error rates.
- [ ] After measuring, size Hikari against Neon limits and replica count.

The code-side protections are implemented and covered by tests. Staging k6 execution and Hikari sizing still require the staging endpoint and Render/Neon plan limits.

### B3. No password recovery, and a weak admin seed — partially fixed
- **Location:** `AuthController`, `UserController` (no reset, change-password or self-delete). Also `AdminSeeder -> run` and `.env.example` (`ADMIN_PASSWORD=change_me`).
- **The problem:** A user who forgets a password loses the account forever. A user with a stolen password cannot rotate it. The seeder creates a verified ADMIN with whatever password is in the environment and skips the strength rules. If `.env.example` values reach production, the admin password is public and no API can change it.
- **Real-world impact:** Permanent account loss and support load. A possible admin takeover. A privacy-law risk, because users cannot erase their own data.
- **How to fix (concept):** Add reset by emailed one-time code, using the same "hash plus attempt limit" design as email verification. Revoke all sessions after a reset. Add change-password and self-delete. Make the seeder refuse placeholder or weak passwords in prod.

**Tasks**
- [ ] Design password reset: request step (generic answer), verify step (hashed code, attempt limit, short expiry).
- [ ] Revoke all refresh tokens after a reset or password change.
- [ ] Add authenticated change-password (require current password).
- [ ] Add authenticated self-delete (with confirmation and password check).
- [x] Make `AdminSeeder` fail startup in prod if the password is a placeholder or fails the strength rules.
- [ ] Add a "must change password on first admin login" flag.
- [ ] Add tests for each new flow, including rate limits and generic answers.

### B4. Per-IP limits will block real users behind shared IPs
- **Location:** `RateLimitFilter -> resolveLimit`, `consumeDaily`, `getClientIpKey`.
- **The problem:** Auth routes are limited to 10 per minute per IP per path, and registration to 20 per day per IP. Mobile carriers and shared Wi-Fi put many people behind one public IP (CGNAT, carrier-grade network address translation). Access tokens last 15 minutes, so refresh traffic is steady. 100 users on one IP will pass 10 refreshes per minute. A classroom cannot register more than 20 people per day.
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
- **Real-world impact:** A short Gemini or ElevenLabs slowdown stops the whole feature, including cached words. Users also burn daily quota on errors.
- **How to fix (concept):** Apply the concurrency cap at the provider call, after the cache lookup. Add a circuit breaker with fast failure. Refund quota on 502.

**Tasks**
- [ ] Move the concurrency cap from the filter to the provider call (after cache lookup).
- [ ] Add a circuit breaker for Gemini and one for ElevenLabs.
- [ ] Confirm the retry bean is really used by the Gemini client; add a test that proves it.
- [ ] Add a TTS cold-miss duplicate-call test or accept it in the baseline.
- [ ] Return fast, clear errors when a circuit is open.

### B6. The last admin can deactivate themselves — partially fixed
- **Location:** `UserServiceImpl -> deActivateUserByID`, `deActivateUserByEmail`. Compare with `deleteAccount` and `preventDeletingLastEnabledAdmin`.
- **The problem:** Delete blocks "self" and "last admin". Deactivate has neither check. No API assigns the admin role, so the single seeded admin can disable themselves. `AdminSeeder` then does nothing, because the email already exists.
- **Real-world impact:** All admin functions are dead until someone edits the database by hand.
- **How to fix (concept):** Apply the same rules to deactivate, under the same lock. Add a safe way to assign roles, or a written break-glass procedure.

**Tasks**
- [x] Block self-deactivation.
- [x] Block deactivating the last enabled admin, using the same admin-role lock as delete.
- [ ] Add a safe admin-role assignment path, or write a break-glass runbook.
- [x] Add unit tests for both rules; PostgreSQL concurrency verification remains outstanding.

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
- The mail queue is in memory (`MailAsyncConfig`). A crash loses queued emails. There is no outbox (a database table of messages to send). Failure counters in `VerificationEmailListener` cannot be read, because only `health` is exposed.
- `TokenCleanupService` and `AdminSeeder` run on every replica, with no leader lock.
- No load-test result exists.

### To pass a SOC2 or ISO27001 audit
- **Audit trail:** no audit log for admin actions or auth events (failed logins, lockouts, deactivations, deletions).
- **Observability:** no metrics, alerts, correlation IDs or structured logs.
- **Keys and authentication:** one static JWT key with no rotation and no key ID. No MFA for admin. Old-style password rules with no breached-password check.
- **Privacy:** no self-service deletion or export, and no retention policy. User text goes to Google and ElevenLabs, so a privacy notice and processor agreements are needed (not verifiable here).
- **Supply chain:** No image signing or SBOM. The `.trivyignore` exceptions expire on 2027-01-11, and the publish pipeline will start failing then unless the base image is fixed. GitHub reports `main` as protected, but the required status-check list needs authenticated settings access to verify.
- **Deploys:** the workflow requires Render settings, scans before publishing, deploys the commit-tagged image, and checks deploy status plus readiness. A manual rollback procedure is documented; database migrations still run at startup and require backward compatibility.

### For a larger engineering team
- No OpenAPI contract. The Flutter client depends on an informal envelope.
- Business code reads the web security context directly (`UserServiceImpl -> getCurrentUser`, used by `VocabularyServiceImpl`). This is a hidden link to the web layer.
- PostgreSQL-specific behavior is not fully tested (the `findAdminRolesForUpdate` lock, the V5 partial index race); the compatibility test checks migration/schema behavior but does not replace running the migrations against PostgreSQL.
- JaCoCo now generates a report and enforces a 40% bundle line-coverage minimum during `verify`.

---

## 5. Top 5 Prioritized Action Items

1. **Add credential recovery (B3).** Implement reset, change-password, self-delete and forced first-admin password change.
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
- [x] Exclude `redis` from readiness so its outage does not mark unrelated routes unavailable.

### Phase 1: Launch blockers (B1 to B4, B6)
- [x] B1 tasks (quota order, refunds, anonymous bucket, tests).
- [ ] B2 staging k6 run and measured Hikari sizing (code-side limits and cap are implemented).
- [ ] B3 tasks (reset, change-password, self-delete, admin seed guard).
- [ ] B4 tasks (account plus IP keys, refresh limit, IPv6 prefix, bot challenge).
- [ ] B6 role-assignment path or break-glass runbook and PostgreSQL concurrency verification (deactivation safeguards are implemented).
- [ ] F1 (pending account takeover) and F2 (generic answer race).

### Phase 2: Reliability and visibility
- [ ] B5 tasks (cap behind cache, circuit breakers, fast failure).
- [ ] Expose a protected metrics endpoint (mail counters, cache hit rates, bulkhead rejections, rate-limit rejections).
- [ ] Add alerts: 5xx rate, 503 rate, DB pool wait, provider error rate, mail failure rate.
- [ ] Add correlation IDs and structured logs.
- [ ] F3, F4, F5, F6, F7, F8 tasks.
- [ ] Batch the token cleanup and cap tokens per user.
- [ ] Add an outbox for verification emails.

### Phase 3: Compliance and scale
- [ ] Add an audit log for admin and auth events.
- [ ] Add JWT key rotation with a key ID.
- [ ] Add MFA for admin accounts.
- [ ] Add a breached-password check and modernize password rules.
- [ ] Add data export and retention policy; publish a privacy notice; review processor agreements.
- [ ] Pin GitHub Actions by commit hash; add SBOM and image signing.
- [ ] Re-check the `.trivyignore` exceptions before 2027-01-11.
- [x] Deploy the scanned commit-tagged image and document a Render rollback procedure.
- [ ] Run migrations as a separate deploy step.
- [ ] Add leader locking for scheduled jobs and the admin seeder.
- [ ] Move to shared caching for translations and TTS.
- [ ] Cache auth state in a way that works across replicas.
- [ ] Publish an OpenAPI contract.
- [ ] Remove the direct security-context read from business services.
- [ ] Add PostgreSQL tests for the admin lock and V5 race.
- [x] Add JaCoCo coverage reporting and a 40% line-coverage threshold.
- [ ] Verify which required checks `main` enforces in GitHub settings.

### Current item-by-item status

| Item | Status | Remaining work |
|---|---|---|
| B1 | **Fixed in code** | Production Redis connectivity is still a platform check. |
| B2 | **Partially fixed** | Run the staging k6 abuse scenario; size Hikari using Render/Neon limits. |
| B3 | **Partially fixed** | Admin seed rejects weak/placeholder passwords. Reset, password change, self-delete, forced first-admin password change, and their tests remain. |
| B4 | **Not fixed; human verification required first** | Confirm R-14 proxy trust, then address account/IP limits, refresh limits, IPv6 grouping, and registration bot protection. |
| B5 | **Not fixed** | Provider-level bulkheads/circuit breakers and retry-wiring verification remain. |
| B6 | **Partially fixed** | Self/last-admin deactivation is guarded and unit-tested; role assignment/break-glass and PostgreSQL concurrency verification remain. |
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
