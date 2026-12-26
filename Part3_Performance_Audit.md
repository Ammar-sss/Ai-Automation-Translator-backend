# Part 3: Performance & Concurrency Audit (100 Concurrent Users)

Project: `translatorservice` · Stack: Java 25, Spring Boot 4.1.3, PostgreSQL (Neon) + Flyway, Redis (Lettuce), Caffeine, Spring AI (Google GenAI)

> This is a static audit, not a completed load test. Capacity estimates below are hypotheses until measured on staging. Part 1–2 fixes already applied are reflected in the implementation status; the appendix retains some initial proposal snippets that were intentionally not adopted.

## 1. Capacity verdict

| Subsystem | Status | Bottleneck limit | Location and root cause |
|---|---|---|---|
| Tomcat threads and blocking I/O | **WARN — benchmark pending** | Tomcat defaults to 200 request threads; active translate/TTS requests are now capped at 40/20 per instance. | `ConcurrencyBulkheadFilter` rejects excess slow work with 503. Actual safe concurrency depends on the Render instance size and upstream latency. |
| HikariCP and PostgreSQL | **WARN — benchmark pending** | Pool 5; acquisition wait is capped at 5 s, and PostgreSQL socket reads at 10 s. | `application-prod.properties`. Cross-region Neon may saturate this pool; increasing it without knowing Neon connection limits and replica count is unsafe. |
| JPA, pagination, indexes | **IMPROVED — verify under load** | Vocabulary detail uses one query joining its child sets; delete uses one owner-scoped `DELETE`. | Verified by the PostgreSQL integration test. V8 adds the vocabulary ordering and verification-token lookup indexes. |
| Caching and rate limiter | **PASS**, with known tradeoffs | Up to 3 Redis round trips per AI request. Translations use synchronized cache loading; TTS cold misses can duplicate provider calls. | Translation stampedes are coalesced. TTS deliberately avoids blocking inside Caffeine's synchronized computation. |
| CPU and memory | **WARN — instance size unknown** | bcrypt cost 12; 64 MB TTS cache; JVM heap capped at 70% of container memory. | Auth hashing is concurrency-bounded. Render plan and actual native-memory use still need measurement. |

**Capacity verdict:** Not yet measured. These changes reduce known contention and query costs, but no claim that 100 concurrent users meet the latency/error thresholds is made until the staging k6 run is completed.

## 2. Thread, connection and memory math

**Tomcat.** The server defaults to 200 request threads. The new per-instance bulkheads allow up to 40 translation calls and 20 TTS calls concurrently; excess calls are rejected immediately with 503. This bounds slow upstream work, but does not establish a 100-user capacity result. AI calls hold no DB connection (`open-in-view=false`, no transaction in the AI path), so their primary resource cost is request threads and memory.

**Hikari.** Needed connections ≈ requests per second × connection hold time.

- Same-region Neon (~3 ms RTT): hold ≈ 25 ms, ~1 busy connection. Pool 5 is fine.
- Cross-region (~30 ms RTT): if a request holds a connection for ~180 ms, 35 DB requests/s imply ~6 busy connections; a pool of 5 could saturate. These are assumptions, not measurements. Current Hikari acquisition wait is 5 s (not 30 s), after which database failures map to 503.

Do not raise the pool to 10 based only on this estimate: pool size must fit the Neon connection limit multiplied across Render replicas. Measure first. `minimum-idle=0` avoids idle connections but may add connection-creation latency after idle periods.

Database connection failures and query timeouts now map to 503 with `Retry-After` (`R-01`). The request acquisition timeout is bounded at 5 s.

**CPU.** bcrypt cost 12 is still CPU-intensive. Login/register hashing is now limited to two concurrent operations by default, with a bounded 3 s wait; staging measurements should determine whether these defaults fit the Render plan.

**Memory (container size unknown):**

- The Docker entrypoint caps heap at 70% and exits on OOM. The TTS cache is separately capped at 64 MB on heap.
- The Render service's memory plan is not recorded here; heap/native-memory safety cannot be signed off until it is known and measured under load.

## 3. JPA, pagination and indexes

| Path | Current query shape |
|---|---|---|
| `GET /vocabulary/{id}` | Auth lookup plus one entity-graph query joining the term and its three child sets; integration test confirms all children load in that query. |
| `GET /vocabulary` (page of 20) | Auth lookup, page query, count query, and batched child collection loads (`default_batch_fetch_size=100`). |
| `DELETE /vocabulary/{id}` | Auth lookup plus one owner-scoped bulk `DELETE`; PostgreSQL cascades child rows via V1 foreign keys. |
| `POST /vocabulary` | Up to ~13 single-row inserts; `IDENTITY` disables JDBC batching. Low priority until measured. |
| Login / refresh | Short transactions; login includes password hashing outside DB transaction; refresh does not hash passwords. |

- **`TermDTO` mapping:** Integration test confirms the detail query loads definitions, examples, and example definitions; `Term.user` is not mapped into `TermDTO`.
- **Unbounded queries:** `RoleServiceImpl -> getAllRoles` calls `findAll()` unpaged (WARN-low: tiny, admin-only table). `UserServiceImpl -> getAllUsers` is capped at 100 and sorted.
- **Index gaps (fixed in V8):** `terms (user_id, id DESC)` supports the default vocabulary list ordering. `verification_tokens (user_id, created_at DESC)` supports user-scoped recent-token queries and replaces the redundant V4/V6 indexes.
- **Refresh-token retention:** The daily cleanup deletes expired rows. Revoked tokens remain until their original expiry so stale-token replay detection is preserved; do not purge them after an arbitrary shorter interval.

### Part 3 implementation status

- **Implemented:** 3-set entity graph for term detail; owner-scoped bulk delete with database cascades; V8 indexes; AI/auth hashing concurrency bulkheads. Existing R-01 work already bounds database waits and maps database failures to 503; R-09 already coalesces translation cache misses.
- **Verification:** `mvn verify` passed with 232 tests, 0 failures, 0 errors, and 2 skipped locally (recorded result). The last recorded `FlywayPostgresCompatibilityTest` run applied V1–V8 and validated the Hibernate schema against disposable PostgreSQL 17. The current test expects V12, but no evidence confirms PostgreSQL execution of V9–V12; the compatibility test remains gated by `POSTGRES_MIGRATION_TEST=true`.
- **Deferred pending measurements/design:** Hikari pool expansion, role-list API contract changes, and authentication lookup caching. A local Caffeine auth cache can serve stale enabled/role state and does not invalidate across Render replicas, so the proposed 10-second cache is not applied.
- **Not run:** No 100-VU k6 load test has been run. Requires a staging URL and staging-only tokens; static estimates must not be reported as measured capacity.

## 4. Caching and Redis round trips

| Route | Redis round trips |
|---|---|
| Vocabulary, `/users`, `/admin`, `/roles` | 0 |
| `/auth/login`, `refresh`, `logout`, `verify-email`, `resend-verification` | 1 |
| `/auth/register` | 2 (minute bucket + daily IP) |
| `/translate`, `/tts/*` | 3 (minute bucket + user daily + global daily); 1 if the minute bucket rejects, 2 if the user daily rejects |

All scripts are single `EVALSHA` calls on one shared, multiplexed Lettuce connection, so there is no pool to exhaust. Merging the three AI-route calls into one Lua script would save ~2 round trips, which is negligible next to a 1–20 s upstream call. Only worth doing if Redis RTT is above ~5 ms.

**Cache behaviour:**

- `translations`: key is `term:source:target`, case-sensitive. `sync=true` coalesces concurrent misses. Failed lookups such as `UNRECOGNIZED` aren't cached, so repeated unknown terms can re-hit Gemini, bounded by quotas.
- `tts`: key is the requested voice marker plus trimmed, case-preserved text; language is excluded because it is not sent to ElevenLabs. Synchronized loading is intentionally disabled so blocking provider I/O does not run inside Caffeine's cache computation. Simultaneous cold misses may duplicate provider calls. The cache is capped at 64 MB.
- Metrics: `recordStats()` is on, but Actuator exposes only `health`, so hit rates are invisible. Expose `metrics` internally before tuning TTLs.

## 5. Runtime limits and tuning decisions

- Hikari remains at `maximum-pool-size=5`, `minimum-idle=0`, and `connection-timeout=5000`; PgJDBC connect/socket timeouts are 5/10 seconds. These were deliberately bounded in R-01. Do not copy the initial proposal to raise the pool to 10 until Neon limits, Render replicas, and measured connection hold times are known.
- Lettuce connect/command timeouts remain 1 second and disconnected commands are rejected (R-13).
- `ConcurrencyBulkheadFilter` defaults to 40 concurrent translations, 20 TTS requests, and one login/register password hash per JVM-visible processor. Override with `app.bulkhead.translate-max`, `app.bulkhead.tts-max`, `app.bulkhead.auth-hash-max`, and `app.bulkhead.auth-hash-wait-ms` after observing staging metrics.
- The Docker entrypoint currently uses `-XX:MaxRAMPercentage=70.0` and `-XX:+ExitOnOutOfMemoryError`; no Render memory plan is recorded, so this audit does not claim that 70% is optimal.
- Tomcat thread and connection defaults have not been changed. Tune them only with the Render instance size and load-test results.

## 6. k6 test notes (`load-test.js`)

The reference mix is about 70% reads (39% list, 16% get-by-id, 15% `/users/me`), 20% create-then-delete, and 10% translate/TTS. With `AI_MODE=off`, the AI share becomes reads. Run only against staging. The root-level `load-test.js` is mirrored in the appendix and has not been run from this workspace.

- **Refresh runs separately.** `RateLimitFilter -> resolveLimit` caps all auth routes at 10/min/IP, so a 5% share can't pass from one IP. Refresh runs as a paced single token chain at 8/min.
- **Tokens:** pass one per VU via `AUTH_TOKENS`, or have the script mint them with `MINT_JWT_SECRET` + `TEST_EMAILS` (staging secret only). Email verification is mandatory, so users can't be registered from k6.
- **Run length:** access tokens last 15 minutes; keep the run under ~14 minutes.
- **AI modes:** `AI_MODE=off|cached|live`. `cached` sends fixed payloads that Caffeine serves after the first call (no provider cost). `live` hits Gemini and ElevenLabs and can exhaust the 5000 and 2000 daily global quotas. 429 and 422 are expected on AI routes; 502 counts as a failure.
- **Thresholds:** `http_req_duration{type:db}` p95 < 500 ms, `http_req_failed` < 1%, and the `Response` envelope is checked. These are acceptance targets, not results.
- **Cleanup:** The script prints a unique run id. If failed requests leave rows behind, remove only that run's terms with `DELETE FROM terms WHERE term_word LIKE 'lt-<run-id>-%';`; do not delete all rows beginning with `lt-`.

Set credentials through a secret manager or your terminal's protected environment configuration; don't put tokens/passwords directly in shell history. Then run:

```bash
k6 run -e BASE_URL=https://staging.example.com -e AI_MODE=off -e RUN_ID=perf-20261212-01 load-test.js
```

## Priority order

1. **Implemented:** bounded DB waits/503 mapping, vocabulary detail/query and delete improvements, V8 indexes, translation miss coalescing, and per-instance bulkheads.
2. **Measure before tuning:** Hikari/Tomcat sizing, bulkhead limits, memory headroom, cache hit rates, and the 100-VU latency/error thresholds.
3. **Deferred by design:** local auth lookup caching (stale authorization across replicas), early refresh-token purging (replay detection), role-list truncation (API semantics), and merging Redis calls (small benefit relative to upstream latency).
4. **Still needed for sign-off:** run the supplied k6 profile against staging with valid, staging-only credentials and record the actual p95/error results.

---

# Appendix: initial proposal/reference snippets

The appendix below preserves the initial design material. It is not a copy of the current application configuration; the status and tuning decisions above take precedence.


## V8__add_performance_indexes.sql

```sql
CREATE INDEX idx_terms_user_id_id_desc
    ON terms (user_id, id DESC);

CREATE INDEX idx_verification_tokens_user_created
    ON verification_tokens (user_id, created_at DESC);

DROP INDEX idx_verification_tokens_created_at;
DROP INDEX idx_verification_tokens_user_id;
```

## ConcurrencyBulkheadFilter.java

Historical sketch only. The current filter is explicitly added after `RateLimitFilter` in `SecurityConfig`, and its container-level registration is disabled to prevent duplicate execution.

```java
package com.just.AiAutomationTranslater.translatorservice.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.just.AiAutomationTranslater.translatorservice.res.Response;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Bulkheads that cap how many platform threads / CPU cores slow work can occupy at once:
 * - translate (Gemini, up to ~20 s with retry)
 * - tts (ElevenLabs, up to ~40 s)
 * - auth hashing (bcrypt cost 12 on login/register)
 * Runs after the Spring Security chain (default filter order), so only authenticated and
 * rate-limited requests reach it. Rejections use the project's Response envelope (503).
 */
@Component
public class ConcurrencyBulkheadFilter extends OncePerRequestFilter {

    private record Bulkhead(Semaphore permits, long waitMillis) {
    }

    private final ObjectMapper objectMapper;
    private final Bulkhead translate;
    private final Bulkhead tts;
    private final Bulkhead authHash;

    public ConcurrencyBulkheadFilter(
            ObjectMapper objectMapper,
            @Value("${app.bulkhead.translate-max:40}") int translateMax,
            @Value("${app.bulkhead.tts-max:20}") int ttsMax,
            @Value("${app.bulkhead.auth-hash-max:#{T(java.lang.Math).max(2, T(java.lang.Runtime).getRuntime().availableProcessors())}}") int authHashMax,
            @Value("${app.bulkhead.auth-hash-wait-ms:3000}") long authHashWaitMs) {
        this.objectMapper = objectMapper;
        this.translate = new Bulkhead(new Semaphore(translateMax), 0);
        this.tts = new Bulkhead(new Semaphore(ttsMax), 0);
        this.authHash = new Bulkhead(new Semaphore(authHashMax), authHashWaitMs);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {

        Bulkhead bulkhead = resolve(request.getServletPath());
        if (bulkhead == null) {
            filterChain.doFilter(request, response);
            return;
        }

        boolean acquired = false;
        try {
            acquired = bulkhead.permits().tryAcquire(bulkhead.waitMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        if (!acquired) {
            response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
            response.setHeader("Retry-After", "2");
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(response.getWriter(),
                    Response.message(503, "Server is busy. Please retry shortly."));
            return;
        }

        try {
            filterChain.doFilter(request, response);
        } finally {
            bulkhead.permits().release();
        }
    }

    private Bulkhead resolve(String path) {
        if (path.equals("/api/v1/translate")) {
            return translate;
        }
        if (path.equals("/api/v1/tts") || path.startsWith("/api/v1/tts/")) {
            return tts;
        }
        if (path.equals("/api/v1/auth/login") || path.equals("/api/v1/auth/register")) {
            return authHash;
        }
        return null;
    }
}

```

## CacheConfig.java

The proposed `userDetails` cache in this sketch was not adopted because invalidation is local to one instance and could leave authorization state stale across Render replicas.

```java
package com.just.AiAutomationTranslater.translatorservice.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
@EnableCaching
public class CacheConfig {

    public static final String USER_DETAILS_CACHE = "userDetails";

    @Bean
    public CacheManager cacheManager(@Value("${app.cache.tts-max-mb:64}") long ttsMaxMb) {
        CaffeineCacheManager manager = new CaffeineCacheManager();

        // Small JSON answers: counting entries is fine
        manager.registerCustomCache("translations", Caffeine.newBuilder()
                .maximumSize(1000)
                .expireAfterWrite(Duration.ofHours(24))
                .recordStats()
                .build());

        // MP3 audio: limit by total bytes, not by number of entries
        manager.registerCustomCache("tts", Caffeine.newBuilder()
                .maximumWeight(ttsMaxMb * 1024 * 1024)
                .weigher((Object _, Object value) -> value instanceof byte[] b ? b.length : 1)
                .expireAfterWrite(Duration.ofHours(24))
                .recordStats()
                .build());

        // Per-request authentication lookup (AuthFilter -> loadUserByUsername).
        // 10 s TTL bounds how long a disable/role change can lag; access tokens live 15 min anyway.
        manager.registerCustomCache(USER_DETAILS_CACHE, Caffeine.newBuilder()
                .maximumSize(10_000)
                .expireAfterWrite(Duration.ofSeconds(10))
                .recordStats()
                .build());

        return manager;
    }
}

```

## CustomUserServiceDetails.java

The cache annotation shown here is a deferred proposal, not current behavior.

```java
package com.just.AiAutomationTranslater.translatorservice.authuser.security;

import com.just.AiAutomationTranslater.translatorservice.authuser.entity.User;
import com.just.AiAutomationTranslater.translatorservice.authuser.repository.UserRepository;
import com.just.AiAutomationTranslater.translatorservice.config.CacheConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
@RequiredArgsConstructor
public class CustomUserServiceDetails implements UserDetailsService {

    private final UserRepository userRepository;

    // Exceptions are never cached, so unknown users are not negatively cached.
    @Override
    @Cacheable(cacheNames = CacheConfig.USER_DETAILS_CACHE,
            key = "#email.trim().toLowerCase(T(java.util.Locale).ROOT)")
    public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException {
        User user = userRepository.findByEmail(email.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));

        return AuthUser.builder()
                .user(user)
                .build();
    }
}

```

## TermRepository.java

```java
package com.just.AiAutomationTranslater.translatorservice.vocabulary.repository;

import com.just.AiAutomationTranslater.translatorservice.enums.Language;
import com.just.AiAutomationTranslater.translatorservice.vocabulary.entity.Term;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface TermRepository extends JpaRepository<Term, Long> {

    Page<Term> findAllByUserId(Long userId, Pageable pageable);

    // All three child sets are Sets (no MultipleBagFetchException). Row blow-up is bounded:
    // SaveTermRequest caps definitions at 10 and creates one example + one example definition.
    @EntityGraph(attributePaths = {"termDefinitions", "termExamples", "exampleDefinitions"})
    Optional<Term> findByIdAndUserId(Long id, Long userId);

    boolean existsByTermWordAndUserIdAndSourceLanguageAndTargetLanguage(
            String termWord, Long userId, Language source, Language target);

    // One DELETE; the DB cascades to term_definitions, examples and example_definitions (V1 FKs).
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Term t where t.id = :id and t.user.id = :userId")
    int deleteOwned(@Param("id") Long id, @Param("userId") Long userId);
}

```

## load-test.js

```javascript
// k6 load test for translatorservice (100 VUs).
//
// Run against staging only. Supply tokens/passwords through a secret manager or protected
// environment configuration; do not put credentials directly in shell history.
//   k6 run -e BASE_URL=https://staging.example.com -e AI_MODE=off -e RUN_ID=perf-20261212-01 load-test.js
//
// Token sources (first match wins):
//   AUTH_TOKENS                    comma-separated access tokens, ideally one per VU (per-user limits apply)
//   AUTH_TOKEN                     a single access token (all VUs share one user -> expect 429 on AI routes)
//   MINT_JWT_SECRET + TEST_EMAILS  base64 JWT secret of a STAGING environment + comma-separated emails of
//                                  existing, enabled, email-verified users; tokens are minted locally (HS256)
//   LOGIN_EMAIL + LOGIN_PASSWORD   one login in setup() (auth routes are limited to 10/min/IP)
//
// Access tokens live 15 min: keep VUS/HOLD so the whole run stays below ~14 min.
//
// AI_MODE: off    -> no /translate or /tts traffic
//          cached -> fixed payloads; after the first call per key Caffeine serves them (default, no provider cost)
//          live   -> varied payloads that hit Gemini/ElevenLabs (costs money; 200/422/429 accepted, 502 fails)
//
// Rate-limit facts from RateLimitFilter: auth routes 10/min/IP, translate 20/min + 300/day per user and 5000/day
// global, tts 10/min + 100/day per user and 2000/day global. Raise app.quota.* via env on staging for long runs.
//
// Cleanup only rows created by this run, using the run id printed during setup:
//   DELETE FROM terms WHERE term_word LIKE 'lt-<run-id>-%';

import http from 'k6/http';
import { check, sleep } from 'k6';
import crypto from 'k6/crypto';
import encoding from 'k6/encoding';
import exec from 'k6/execution';

const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/$/, '');
const AI_MODE = (__ENV.AI_MODE || 'cached').toLowerCase();
const RUN_ID = __ENV.RUN_ID || `run-${Date.now()}`;
if (!/^[A-Za-z0-9-]{1,24}$/.test(RUN_ID)) {
    throw new Error('RUN_ID must be 1-24 letters, numbers, or hyphens');
}
const PEAK_VUS = parseInt(__ENV.VUS || '100', 10);
const HOLD = __ENV.HOLD || '8m';
const THINK_MIN = parseFloat(__ENV.THINK_MIN || '1');
const THINK_MAX = parseFloat(__ENV.THINK_MAX || '3');
const WANT_REFRESH = !!(__ENV.REFRESH_TOKEN || (__ENV.LOGIN_EMAIL && __ENV.LOGIN_PASSWORD));

// 429 = quota, 422 = unrecognized term: expected on AI routes. 502 (provider failure) still counts as failed.
const AI_EXPECTED = http.expectedStatuses(200, 422, 429);

const LANGS = ['ARABIC', 'FRENCH', 'GERMAN', 'ITALIAN', 'SPANISH', 'RUSSIAN', 'DUTCH',
    'KURDISH_SORANI', 'KURDISH_KURMANJI', 'KURDISH_BADINI'];
const WORDS = ['water', 'house', 'book', 'friend', 'window', 'garden', 'market', 'river', 'bridge', 'journey',
    'kitchen', 'mountain', 'teacher', 'letter', 'island', 'forest', 'weather', 'airport', 'mirror', 'candle',
    'pocket', 'harvest', 'lantern', 'blanket', 'compass', 'orchard', 'whisper', 'meadow', 'anchor', 'saddle'];
const CACHED_TERMS = ['hello', 'water', 'house', 'book', 'friend'];
const CACHED_SENTENCES = ['Hello, how are you?', 'Good morning', 'Thank you very much', 'Where is the station?',
    'See you tomorrow'];
const LIVE_SENTENCES = WORDS.map((w) => `Please bring me the ${w}.`);

const scenarios = {
    mixed: {
        executor: 'ramping-vus',
        exec: 'mixed',
        startVUs: 0,
        stages: [
            { duration: '1m', target: PEAK_VUS },
            { duration: HOLD, target: PEAK_VUS },
            { duration: '30s', target: 0 },
        ],
        gracefulRampDown: '30s',
    },
};

// Refresh endpoints are limited to 10/min/IP (RateLimitFilter -> resolveLimit), so a 5% share of ~40 req/s
// can never pass from a single IP. It runs as a paced single-VU token chain instead (8/min).
if (WANT_REFRESH) {
    scenarios.refresh = {
        executor: 'constant-arrival-rate',
        exec: 'refresh',
        rate: 8,
        timeUnit: '1m',
        duration: HOLD,
        preAllocatedVUs: 1,
        maxVUs: 1,
        startTime: '1m',
    };
}

const thresholds = {
    http_req_failed: ['rate<0.01'],
    'http_req_failed{type:db}': ['rate<0.005'],
    'http_req_duration{type:db}': ['p(95)<500', 'p(99)<1500'],
    'http_req_duration{type:auth}': ['p(95)<800'],
    checks: ['rate>0.99'],
};
if (AI_MODE === 'cached') {
    thresholds['http_req_duration{type:ai}'] = ['p(95)<1500'];
} else if (AI_MODE === 'live') {
    thresholds['http_req_duration{type:ai}'] = ['p(95)<12000'];
}

export const options = {
    scenarios,
    thresholds,
    summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

// ---------------------------------------------------------------- helpers

function authParams(token, type, name, extra) {
    return Object.assign({
        headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
        tags: { type, name },
    }, extra || {});
}

function parse(res) {
    try {
        return res.json();
    } catch (_) {
        return null;
    }
}

function envelopeOk(res, status, name) {
    const body = parse(res);
    return check(res, {
        [`${name}: status ${status}`]: (r) => r.status === status,
        [`${name}: envelope statusCode ${status}`]: () => body !== null && body.statusCode === status,
    });
}

function pick(list) {
    return list[Math.floor(Math.random() * list.length)];
}

function b64url(obj) {
    return encoding.b64encode(JSON.stringify(obj), 'rawurl');
}

function mintToken(secretB64, email) {
    const now = Math.floor(Date.now() / 1000);
    const head = b64url({ alg: 'HS256', typ: 'JWT' });
    const body = b64url({ sub: email, iss: 'translator-service', iat: now, exp: now + 900 });
    const key = encoding.b64decode(secretB64, 'std');
    const sig = crypto.hmac('sha256', key, `${head}.${body}`, 'base64rawurl');
    return `${head}.${body}.${sig}`;
}

// ---------------------------------------------------------------- setup

export function setup() {
    console.log(`Load-test run id: ${RUN_ID}`);
    let tokens = [];
    if (__ENV.AUTH_TOKENS) {
        tokens = __ENV.AUTH_TOKENS.split(',').map((s) => s.trim()).filter(Boolean);
    } else if (__ENV.AUTH_TOKEN) {
        tokens = [__ENV.AUTH_TOKEN];
    } else if (__ENV.MINT_JWT_SECRET && __ENV.TEST_EMAILS) {
        tokens = __ENV.TEST_EMAILS.split(',').map((e) => e.trim()).filter(Boolean)
            .map((e) => mintToken(__ENV.MINT_JWT_SECRET, e));
    }

    let refreshToken = __ENV.REFRESH_TOKEN || null;
    if (__ENV.LOGIN_EMAIL && __ENV.LOGIN_PASSWORD) {
        const res = http.post(`${BASE_URL}/api/v1/auth/login`,
            JSON.stringify({ email: __ENV.LOGIN_EMAIL, password: __ENV.LOGIN_PASSWORD }),
            { headers: { 'Content-Type': 'application/json' }, tags: { type: 'setup', name: 'login' } });
        if (res.status !== 200) {
            throw new Error(`setup login failed with status ${res.status}: ${res.body}`);
        }
        const body = parse(res);
        if (tokens.length === 0) {
            tokens = [body.data.token];
        }
        if (!refreshToken) {
            refreshToken = body.data.refreshToken;
        }
    }

    if (tokens.length === 0) {
        throw new Error('No tokens: set AUTH_TOKENS, AUTH_TOKEN, MINT_JWT_SECRET+TEST_EMAILS or LOGIN_EMAIL+LOGIN_PASSWORD');
    }

    const probe = http.get(`${BASE_URL}/api/v1/users/me`, authParams(tokens[0], 'setup', 'probe'));
    if (probe.status !== 200) {
        throw new Error(`token probe failed with status ${probe.status}: ${probe.body}`);
    }
    return { tokens, refreshToken };
}

// ---------------------------------------------------------------- scenario: mixed traffic

let myTermId = null; // per-VU state: one term used for GET /vocabulary/{id}

export function mixed(data) {
    const token = data.tokens[(exec.vu.idInTest - 1) % data.tokens.length];
    const roll = Math.random();

    if (roll < 0.65) {
        readPath(token);
    } else if (roll < 0.85) {
        writePath(token);
    } else if (roll < 0.95) {
        if (AI_MODE === 'off') {
            readPath(token);
        } else {
            aiPath(token);
        }
    } else {
        profilePath(token); // 5% slot: refresh is paced separately (see scenarios.refresh)
    }

    sleep(THINK_MIN + Math.random() * (THINK_MAX - THINK_MIN));
}

function createTerm(token) {
    const payload = {
        termWord: `lt-${RUN_ID}-${exec.vu.idInTest}-${exec.vu.iterationInScenario}-${Date.now()}`,
        sourceLanguage: 'ENGLISH',
        targetLanguage: 'FRENCH',
        exampleSentence: 'load test sentence',
        termDefinitions: ['alpha', 'beta'],
        exampleDefinition: 'phrase de test',
    };
    return http.post(`${BASE_URL}/api/v1/vocabulary`, JSON.stringify(payload),
        authParams(token, 'db', 'POST /vocabulary'));
}

function ensureTerm(token) {
    if (myTermId) {
        return myTermId;
    }
    const res = createTerm(token);
    if (res.status === 200) {
        const body = parse(res);
        myTermId = body && body.data ? body.data.id : null;
    }
    return myTermId;
}

function readPath(token) {
    const r = Math.random();

    if (r < 0.6) {
        const page = Math.floor(Math.random() * 5);
        const res = http.get(`${BASE_URL}/api/v1/vocabulary?page=${page}&size=20&sort=id,desc`,
            authParams(token, 'db', 'GET /vocabulary'));
        envelopeOk(res, 200, 'list');
        const body = parse(res);
        check(body, {
            'list: data.content is an array': (b) => b !== null && b.data && Array.isArray(b.data.content),
            'list: data.page metadata present': (b) => b !== null && b.data && b.data.page !== undefined,
        });
    } else if (r < 0.85) {
        const id = ensureTerm(token);
        if (!id) {
            return;
        }
        const res = http.get(`${BASE_URL}/api/v1/vocabulary/${id}`,
            authParams(token, 'db', 'GET /vocabulary/{id}'));
        envelopeOk(res, 200, 'get-by-id');
        const body = parse(res);
        check(body, {
            'get-by-id: termWord present': (b) => b !== null && b.data && typeof b.data.termWord === 'string',
            'get-by-id: definitions mapped': (b) => b !== null && b.data && Array.isArray(b.data.termDefinitions),
        });
    } else {
        profilePath(token);
    }
}

function profilePath(token) {
    const res = http.get(`${BASE_URL}/api/v1/users/me`, authParams(token, 'db', 'GET /users/me'));
    envelopeOk(res, 200, 'me');
    const body = parse(res);
    check(body, { 'me: email present': (b) => b !== null && b.data && typeof b.data.email === 'string' });
}

function writePath(token) {
    const created = createTerm(token);
    envelopeOk(created, 200, 'create-term');
    const body = parse(created);
    if (created.status === 200 && body && body.data && body.data.id) {
        const del = http.del(`${BASE_URL}/api/v1/vocabulary/${body.data.id}`, null,
            authParams(token, 'db', 'DELETE /vocabulary/{id}'));
        envelopeOk(del, 200, 'delete-term');
    }
}

function aiPath(token) {
    if (Math.random() < 0.5) {
        translatePath(token);
    } else {
        ttsPath(token);
    }
}

function translatePath(token) {
    const payload = AI_MODE === 'live'
        ? { termWord: pick(WORDS), sourceLanguage: 'ENGLISH', targetLanguage: pick(LANGS) }
        : { termWord: pick(CACHED_TERMS), sourceLanguage: 'ENGLISH', targetLanguage: 'FRENCH' };

    const res = http.post(`${BASE_URL}/api/v1/translate`, JSON.stringify(payload),
        authParams(token, 'ai', 'POST /translate', { responseCallback: AI_EXPECTED }));

    check(res, { 'translate: 200/422/429': (r) => r.status === 200 || r.status === 422 || r.status === 429 });
    if (res.status === 200) {
        const body = parse(res);
        check(body, {
            'translate: envelope + definitions': (b) => b !== null && b.statusCode === 200 && b.data
                && Array.isArray(b.data.termDefinitions) && b.data.termDefinitions.length > 0,
        });
    } else if (res.status === 429) {
        check(res, { 'translate: Retry-After on 429': (r) => !!r.headers['Retry-After'] });
    }
}

function ttsPath(token) {
    const text = AI_MODE === 'live' ? pick(LIVE_SENTENCES) : pick(CACHED_SENTENCES);
    const res = http.post(`${BASE_URL}/api/v1/tts/synthesize`, JSON.stringify({ text, language: 'ENGLISH' }),
        authParams(token, 'ai', 'POST /tts/synthesize', { responseType: 'none', responseCallback: AI_EXPECTED }));

    check(res, { 'tts: 200/429': (r) => r.status === 200 || r.status === 429 });
    if (res.status === 200) {
        check(res, { 'tts: audio/mpeg': (r) => (r.headers['Content-Type'] || '').indexOf('audio/mpeg') === 0 });
    } else if (res.status === 429) {
        check(res, { 'tts: Retry-After on 429': (r) => !!r.headers['Retry-After'] });
    }
}

// ---------------------------------------------------------------- scenario: paced refresh chain

let refreshChain = null;
let refreshBroken = false;

export function refresh(data) {
    if (refreshBroken || !data.refreshToken) {
        return;
    }
    if (!refreshChain) {
        refreshChain = data.refreshToken;
    }

    const res = http.post(`${BASE_URL}/api/v1/auth/refresh`, JSON.stringify({ refreshToken: refreshChain }),
        { headers: { 'Content-Type': 'application/json' }, tags: { type: 'auth', name: 'POST /auth/refresh' } });

    envelopeOk(res, 200, 'refresh');
    const body = parse(res);
    if (res.status === 200 && body && body.data && body.data.refreshToken) {
        check(body, { 'refresh: new access + refresh token': (b) => !!b.data.token && !!b.data.refreshToken });
        refreshChain = body.data.refreshToken; // rotation: the old token is single-use
    } else {
        // Re-sending a revoked token would trigger "revoke all sessions", so stop the chain here.
        refreshBroken = true;
    }
}

```
