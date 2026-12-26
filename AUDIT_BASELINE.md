# Project Audit Baseline (`translatorservice`)
- **Last Updated:** R-01–R-13 and Part 3 code fixes implemented; JaCoCo configured; R-14 and staging/deployment sign-off remain open
- **Stack Verified:** Java 25, Spring Boot 4.1.3, PostgreSQL + Flyway, Redis (`StringRedisTemplate` / Lettuce), Caffeine, Spring AI 2.0.0 (`Google GenAI`), JJWT 0.13.0, `JavaMailSender`
- **Audit Method:** Static code review against Project Knowledge snapshot (citations use `Class -> method`)

## 1. Audit Scorecard
| Audit Part | Status | Open Issues | Notes |
| :--- | :--- | :--- | :--- |
| Part 1: Startup & Functional Health | PASS | 0 | Boots cleanly; `utf8-validator` removed in `I-6`; Redis uses Lettuce (`StringRedisTemplate`), not Jedis. |
| Part 2: Server-Breaking & Runtime Issues | WARN | 0 HIGH, 1 MEDIUM | 0 CRITICAL; R-01–R-13 are fixed. R-14 requires confirmation of production proxy addresses. |
| Part 3: Performance & Concurrency (100 Users) | WARN | Staging load test; capacity tuning | Query/index/bulkhead improvements are implemented. The last recorded PostgreSQL migration run covered V1–V8; V9–V12 and 100-user capacity remain unverified. |
| Part 4: Automated Test Suite | WARN | Three focused race/MVC tests; verify current PostgreSQL migration chain | `mvn verify`: 232 tests, 0 failures, 0 errors, 2 locally skipped (recorded result). JaCoCo reporting and a 40% bundle line-coverage gate are configured; V9–V12 PostgreSQL execution remains unverified. |
| Part 5: CI/CD Pipeline | WARN | Confirm required branch checks in GitHub settings | CI runs Maven verify; separate workflows scan images and publish/deploy after successful main CI. Repository files cannot verify branch-protection settings. |

## 2. Verified Architecture & Accepted Tradeoffs
- **Accepted Tradeoffs (Do Not Re-Raise):**
  - `I-1`: Redis rate-limiter / cache operates fail-closed.
  - `I-4`: Virtual threads are disabled (`spring.threads.virtual.enabled=false`).
  - `I-7`: API uses custom `Response` envelope instead of RFC 9457 `ProblemDetail`.
- **Verified Runtime Guarantees (Part 2 PASS):**
  - **API Isolation & Leaks:** No HTML/Thymeleaf controllers; `/error` returns JSON; 500 errors return generic messages with no stack traces.
  - **JPA & Transactions:** No `@Entity` crosses controller boundaries; no `@Data` on entities; DTO mapping occurs inside transactions (`VocabularyServiceImpl`) or on scalar fields. `bcrypt` runs outside transactions (`Propagation.NOT_SUPPORTED`).
  - **External I/O:** `StringRedisTemplate` manages Lettuce connections automatically (1s timeouts, TTLs on all keys). Gemini (10s timeout, 1 retry, 255-char cap, control chars rejected, errors -> `502`) and TTS hold no DB connections. Mail sends `@Async` via bounded executor using `@TransactionalEventListener(AFTER_COMMIT)` with SMTP timeouts configured.
  - **Thread & Null Safety:** No `synchronized` blocks; no transactional self-invocation (`registerInTransaction` uses `TransactionTemplate`); no unguarded `Optional.get()` or unboxing NPEs.

## 3. Issue Tracker
### Fixed / Completed
- `[x]` `I-6` (`pom.xml`): Removed unused `utf8-validator` dependency.
- `[x]` **R-01 [HIGH]** (`GlobalExceptionsHandler`, `application-prod.properties`): Bounded pool acquisition and PostgreSQL connection establishment to 5s, socket reads and JPA queries to 10s; database availability/timeouts now return generic `503` with `Retry-After`, and database constraint violations return a generic `409`.
- `[x]` **R-02 [HIGH]** (`RefreshTokenServiceImpl.refreshToken`): A refresh request that loses the atomic rotation now reloads the token and honors the 10s concurrent-rotation grace window without revoking other sessions; stale replay still revokes all sessions.
- `[x]` **R-03 [HIGH]** (`AuthServiceImpl.login`, `UserServiceImpl`): Login state is written with a conditional atomic update, and session creation shares its transaction; admin activation/deactivation use conditional updates, with deactivation revoking refresh tokens in the same transaction.
- `[x]` **R-04 [MEDIUM]** (`GlobalExceptionsHandler.buildResponseEntity`, `TtsController`): Error responses explicitly use JSON content type, including when clients request `audio/mpeg`.
- `[x]` **R-05 [MEDIUM]** (`RedisRateLimiter.evaluate`): Malformed Redis responses fail closed as rate-limiter unavailability instead of surfacing as `500`.
- `[x]` **R-06 [MEDIUM]** (`GlobalExceptionsHandler.handleBadRequestException`): Generic illegal-argument failures no longer echo internal exception messages; password policy failures use an explicit client error.
- `[x]` **R-07 [MEDIUM]** (`RoleServiceImpl`, request DTOs): Role names are trimmed before checks and persistence; role length and NUL characters in relevant user text fields are validated.
- `[x]` **R-08 [MEDIUM]** (`RequestBodySizeLimitFilter`): POST/PUT/PATCH bodies are capped at 64 KiB before MVC/Jackson dispatch, including chunked requests.
- `[x]` **R-09 [MEDIUM]** (`SpringAiTranslationClient.translate`): Synchronized cache loading coalesces concurrent translation-cache misses.
- `[x]` **R-10 [MEDIUM]** (`TtsServiceImpl`): Removed synchronized Caffeine loading so blocking TTS HTTP calls do not execute inside cache computation; concurrent cold misses may duplicate provider calls.
- `[x]` **R-11 [MEDIUM]** (`Dockerfile` `ENTRYPOINT`): Added `-XX:+ExitOnOutOfMemoryError` and set `MaxRAMPercentage=70`.
- `[x]` **R-12 [MEDIUM]** (`RateLimitFilter` `/actuator/health/**`): Health checks are locally limited to 60 requests per minute per remote IP, without requiring Redis.
- `[x]` **R-13 [MEDIUM]** (Lettuce config): Disconnected commands are rejected rather than queued, so Redis outages fail promptly within configured timeouts.
- `[x]` **V5** (Tracked from Part 1): Concurrent refresh-token rotation is handled with a bounded grace window; stale replay continues to revoke sessions (R-02).
- `[x]` **Part 3 code-level fixes** (`TermRepository`, `VocabularyServiceImpl`, V8 migration, `ConcurrencyBulkheadFilter`): Vocabulary detail loads child collections in one graph query, owned deletes use one database delete with FK cascades, query indexes were added, and slow AI/password-hash work is concurrency-bounded.

### Open — High Priority (Fix Before Part 3 Sign-Off)
None.

### Open — Medium Priority
- `[ ]` **R-14 [MEDIUM - verify; OPEN / UNVERIFIED]** (`RateLimitFilter.getClientIpKey`): `application-prod.properties` enables `server.forward-headers-strategy=native` and names `X-Forwarded-For` / `X-Forwarded-Proto`; it does not configure `server.tomcat.remoteip.internal-proxies` or `server.tomcat.remoteip.trusted-proxies`. `RateLimitFilter` hashes `HttpServletRequest.getRemoteAddr()` and does not parse forwarded headers itself.
  - **Repository evidence:** the production profile has no explicit Tomcat trusted-proxy ranges. The Render deployment workflow obtains `RENDER_SERVICE_ID` and health-check URL from external GitHub settings; no Render service descriptor or deployed inbound-network rules are present in this repository.
  - **Platform evidence:** [Render Web Services](https://render.com/docs/web-services) documents that a web service's public HTTP port is not directly reachable from the public internet and that Render's load balancer terminates inbound TLS before forwarding HTTP to the service. This documents the ingress layer, but does not provide the service's connecting proxy CIDRs or specify whether/how `X-Forwarded-For` is overwritten or appended.
  - **Tomcat behavior:** the [Tomcat 11.0.29 `RemoteIpValve` documentation](https://tomcat.apache.org/tomcat-11.0-doc/api/org/apache/catalina/valves/RemoteIpValve.html) lists a broad default `internalProxies` set (`10/8`, `172.16/12`, `192.168/16`, link-local, `100.64/10`, loopback, and IPv6 local ranges). Forwarded client information is only used through the valve's trusted-proxy processing; an untrusted direct peer is not allowed to select `getRemoteAddr()` via a forged header. The deployed Render peer's membership and header handling are not established, so this default cannot be signed off as a Render-specific trust boundary.
  - **Behavior test:** added `RemoteIpRateLimitIntegrationTest` to exercise embedded Tomcat's `RemoteIpValve` and the real rate-limit filter for trusted forwarding and an untrusted direct peer, including exact Redis key assertions. The targeted `RateLimitFilterTest` and integration-test Maven run has not reached test compilation: `pom.xml` requires Java 25, but this environment only has Java 21 (`release version 25 not supported`). No controlled Render staging request was performed.
  - **Evidence required to close:** obtain the deployed Render service topology and authoritative ingress/proxy address and forwarded-header behavior from the Render service configuration/platform support; run the focused Maven tests on Java 25; and complete controlled staging checks for trusted forwarding and untrusted spoof resistance. Do not guess or broaden trust. Keep R-14 open until these checks pass.

### Open — Part 3 Sign-Off
- `[ ]` Run the documented k6 profile against staging with staging-only tokens and record p95/error results; no 100-VU capacity claim has been made.
- `[ ]` Tune Hikari/Tomcat/bulkhead limits only after measuring the Render instance size, Neon region/connection limit, and deployed replica count.
- `[ ]` Authentication lookup caching remains deferred because local cache invalidation would leave enabled/role state stale across Render replicas.