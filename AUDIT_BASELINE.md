# Project Audit Baseline (`translatorservice`)
- **Last Updated:** I-9 admin and role-deletion safeguards implemented; focused tests pass
- **Stack Declared:** Java 25, Spring Boot 4.1.2, PostgreSQL + Flyway, Spring Data Redis (Lettuce), Caffeine, Spring AI (Google GenAI), JJWT 0.13.0, JavaMailSender

**Usage rule:** Items marked PASS have verified evidence below. Keep environment-gated checks explicitly marked pending; re-audit when a relevant source file, dependency, or runtime configuration changes.

## 1. Audit Scorecard
| Audit Part | Status (PASS/WARN/FAIL) | Open Critical Issues | Notes |
| :--- | :--- | :--- | :--- |
| Part 1: Startup & Functional Health | PASS | None | Startup and prompt fixes are implemented; CI tests pass. The remaining failed gate is Trivy; its glibc/Guava remediations are applied, with rescan confirmation pending. |
| Part 2: Error handling, input validation, resilience | PASS (with accepted tradeoffs) | None | Error envelope retained for compatibility; Redis stays fail-closed to preserve distributed quotas. |
| Part 3: Test coverage & CI/CD | NOT STARTED | n/a | |

## 2. Verified Architecture & Security Rules
- **Bean wiring:** No circular dependencies (`SecurityConfig` → `AuthFilter`/`RateLimitFilter`/handlers; `AuthServiceImpl` and `AdminSeeder` → `PasswordEncoder`). Constructor injection is used except `@Value` fields in `EmailService`, `AdminSeeder`, `TtsServiceImpl`, `SpringAiTranslationClient`.
- **Profiles:** `spring.profiles.active` defaults to `prod`. `show-sql` and web DEBUG logging exist only in `application-dev.properties`. `spring.docker.compose.enabled=false`. CORS origins are env-driven (`CORS_ALLOWED_ORIGINS`), no credentials.
- **Fail-fast config (intended):** `DB_*`, `JWT_SECRET`, `VERIFICATION_HMAC_SECRET`, `GEMINI_API_KEY` have no defaults. `JwtService` (`Keys.hmacShaKeyFor`) and `VerificationCodeHasher` (>= 32 bytes) reject weak secrets at construction.
- **Flyway/JPA:** `ddl-auto=validate`. V1–V6 verified against entities (types, names, FKs, NOT NULL, indexes); V7 changes `user_roles.role_id` to `ON DELETE RESTRICT` (CI migration validation pending). Flyway uses `DB_*` by default and supports optional `FLYWAY_DB_*` direct connection settings. V5 partial unique index can race to a 409 on concurrent code issue (low).
- **Security chain:** One `SecurityFilterChain`, no HTML controllers (Thymeleaf is email-only). Stateless sessions, CSRF disabled (bearer API, no cookies). `AuthFilter` runs before `UsernamePasswordAuthenticationFilter`, `RateLimitFilter` after `AuthFilter`; both auto-registrations disabled. `AuthFilter.shouldNotFilter` skips public POST paths. Malformed token → 401, DB failure → 503 + `Retry-After`.
- **CORS/rate limits:** Rate-limit responses set `Retry-After`; successful limited responses set `X-Rate-Limit-Remaining`. Both headers are exposed to allowed browser origins.
- **JJWT 0.13:** Non-deprecated `Jwts.parser().verifyWith().requireIssuer().build().parseSignedClaims()`. Separate issuers for access (`translator-service`) and refresh (`translator-service-refresh`). Refresh tokens stored as SHA-256, rotation via `revokeIfActive`, reuse revokes all sessions.
- **Redis/Spring Data Redis:** Boot-managed Lettuce connection factory configured with `spring.data.redis.url`, 1 s connect/command timeouts, and actuator health integration. `RedisRateLimiter` uses `StringRedisTemplate` to execute atomic Lua scripts; keys have bounded TTLs (`PEXPIRE`/`PX`). Outage → `RateLimitUnavailableException` → **503, never 500**; login/register fail closed by design (tested).
- **Caffeine:** `translations` (max 1000, 24h TTL), `tts` (byte-weighted `app.cache.tts-max-mb`=64, 24h TTL). Both bounded.
- **Spring AI:** `Client` bean timeout 10 s, `attempts(1)`, `RetryTemplate` 1 retry; failures wrapped to `TranslationAiException` (502) with no provider detail leaked. Missing API key fails at boot (fail-fast).
- **Mail:** `@Async("mailExecutor")` + `@TransactionalEventListener(AFTER_COMMIT)`, bounded executor (4 threads, queue 500, drop+count on overflow), SMTP timeouts set, retry/backoff in `VerificationEmailListener`, `test-connection` not set. OTP stored as HMAC-SHA256; `VerificationEmailEvent.toString()` masks code.
- **Actuator:** Only `health` exposed, `show-details=never`, probes enabled in prod, readiness checks `readinessState`, DB, and Redis; `GET /actuator/health/**` permitted.
- **Contracts:** No endpoint accepts or returns a raw `@Entity`. Every `@RequestBody` has `@Valid`. No conflicting mappings.
- **Error format:** `GlobalExceptionsHandler` retains the custom `Response` envelope for compatibility; access-denied details are generic and unexpected errors are logged without leaking details.
- **Translation input:** Terms are bounded to 255 characters and reject control/line-separator characters. The prompt marks term text untrusted, does not embed it in its JSON example, and instructs the model to ignore embedded instructions.
- **Registration races:** Duplicate `uc_users_email` failures from concurrent registration requests return the same generic accepted response; unrelated integrity failures still propagate as errors.

## 3. Confirmed Endpoint Inventory
| Method | Path | Auth | Request / Response DTO |
| :--- | :--- | :--- | :--- |
| POST | `/api/v1/auth/login` | Public, 10/min/IP | `LoginRequest` / `Response<LoginResponse>` |
| POST | `/api/v1/auth/register` | Public, 10/min + 20/day IP | `RegisterRequest` / `Response<Void>` (202) |
| POST | `/api/v1/auth/refresh` | Public | `RefreshTokenRequest` / `Response<LoginResponse>` |
| POST | `/api/v1/auth/logout` | Public (token in body) | `RefreshTokenRequest` / `Response<Void>` |
| POST | `/api/v1/auth/verify-email` | Public | `VerifyEmailRequest` / `Response<Void>` |
| POST | `/api/v1/auth/resend-verification` | Public | `ResendVerificationRequest` / `Response<Void>` |
| GET, PUT | `/api/v1/users/me` | Auth | `UpdateUserProfile` (PUT) / `Response<UserDTO>` |
| POST | `/api/v1/vocabulary` | Auth | `SaveTermRequest` / `Response<TermDTO>` (200, not 201) |
| GET | `/api/v1/vocabulary` | Auth | `Pageable` / `Response<Page<TermDTO>>` |
| GET, DELETE | `/api/v1/vocabulary/{id}` | Auth | path `Long` / `Response<TermDTO>` or `Void` |
| POST | `/api/v1/translate` | Auth, 20/min, 300/day user, 5000/day global | `TranslateRequest` / `Response<AiResponse>` |
| POST | `/api/v1/tts/synthesize`, `/api/v1/tts/stream` | Auth, 10/min, 100/day user, 2000/day global | `TtsRequest` / `audio/mpeg` `byte[]` |
| GET | `/api/v1/admin/all`, `/{id}`, `?email=` | ADMIN | `Pageable`, path, query / `Response<Page<UserDTO>>`, `Response<UserDTO>` |
| DELETE | `/api/v1/admin/{id}`, `?email=` | ADMIN | path, query / `Response<Void>` (no self/last-admin guard) |
| PATCH | `/api/v1/admin/{id}/activate`, `/{id}/deactivate`, `/deactivate?email=` | ADMIN | path, query / `Response<Void>` |
| POST | `/api/v1/roles` | ADMIN | `RoleDTO` / `Response<RoleDTO>` (201) |
| PUT, DELETE, GET | `/api/v1/roles/{id}` | ADMIN | `RoleDTO` (PUT) / `Response<RoleDTO>` or `Void` |
| GET | `/api/v1/roles`, `/api/v1/roles/name/{name}` | ADMIN | none / `Response<List<RoleDTO>>`, `Response<RoleDTO>` |
| GET | `/actuator/health`, `/health/liveness`, `/health/readiness` | Public | none / health JSON |

Page responses use Spring Data's stable `PagedModel` format (`content` with pagination metadata under `page`).

## 4. Issue Tracker
### `[x]` Fixed (applied and confirmed)
- [x] **F-01** Redis service and app dependency wiring added to both Compose files.
- [x] **F-02** Translation prompt and Spring AI template delimiter changed; prompt rendering test passes.
- [x] **F-04** Example environment file now contains CORS and mail settings with secret placeholders left empty.
- [x] **F-03** AI property names verified against Spring AI 2.0 metadata; Gemini 3.1 Flash-Lite and Eleven v4 model IDs confirmed in provider docs.
- [x] **F-05** Jedis replaced by Spring Data Redis/Lettuce; Boot-managed URL configuration uses `REDIS_URL`, required in production.
- [x] **F-06** Production mail settings and CI mail variables added.
- [x] **F-07** Application entry-point `main` method made public.
- [x] **F-08** Jackson 2 databind added explicitly with BOM management.
- [x] **F-09** Password encoder bean made static.
- [x] **F-10** `/error` permitted in Spring Security.
- [x] **F-11** Unused Thymeleaf Spring Security extras dependency removed.
- [x] **F-16** Vocabulary sorting whitelist added for `id` and `termWord`.
- [x] **F-17** Duplicate TTS cache annotation removed.
- [x] **I-5** Spring Boot Actuator Redis health integration is available through the Redis starter.
- [x] **F-12** Flyway uses the application DB settings by default, with optional direct `FLYWAY_DB_*` overrides.
- [x] **F-13** Docker and Compose health checks use readiness; production readiness checks DB and Redis.
- [x] **F-14** Real `ModelMapper` mapping tests added, including the nested term-definition field mapping.
- [x] **F-15** Stable Spring Data page serialization enabled and covered by a JSON-shape test. **Client change:** pagination metadata is now nested under `page` for vocabulary and admin page responses.
- [x] **I-2** CORS exposes `Retry-After` and `X-Rate-Limit-Remaining`.
- [x] **I-6** Translation term control characters are rejected; unused direct UTF-8-validator and Guava dependencies were removed. The transitive Guava dependency from Google GenAI is pinned to the Trivy-fixed `33.7.2-android`, verified in the resolved dependency tree and packaged JAR.
- [x] **I-8** Concurrent duplicate-email registration race no longer reveals a 409; unrelated data-integrity failures still surface.
- [x] **I-9 (partial)** Admin accounts cannot delete themselves or the last enabled administrator; custom roles assigned to users cannot be deleted.

### Reviewed Part 2 tradeoffs
- [x] **I-1** Redis outage remains fail-closed (503); no per-instance fallback was added because it would bypass distributed quotas across replicas.
- [x] **I-4** Virtual threads remain disabled; the current small Hikari pool is the limiting resource, not servlet thread creation.
- [x] **I-7** RFC 9457 `ProblemDetail` migration deferred to preserve the established response envelope and client contract.

### `[ ]` Open: fix drafted in Part 1, pending apply and confirmation
None.

### `[ ]` Pending validation
- [ ] **Trivy follow-up** The runtime image upgrades `libc-bin`/`libc6`; both CI image builds use a per-run cache-buster. Docker could not run locally, so confirm the next CI image scan reports no HIGH/CRITICAL findings before marking this complete.
- [ ] **V7 migration** Confirm the role-FK restriction migration applies successfully against PostgreSQL in CI.

### `[ ]` Open follow-ups (out of scope of Parts 1–2)
- [ ] **I-9 (remaining)** Minor contract nits: `UserController`/`AdminController` messages say "by id"; `@Valid` on `@PathVariable` is a no-op; `/tts/stream` is not streaming.
