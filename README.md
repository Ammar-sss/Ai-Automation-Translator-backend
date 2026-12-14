# AI Automation Translator Backend

A Java and Spring Boot REST API for an AI-assisted translation app. Its goal is to explain and translate words and expressions by their meaning and context, rather than producing only literal, word-for-word translations. Users can also save vocabulary to their own online account.

> **About this project:** This is my first software project, built with help from AI tools. I am using it to learn backend development, testing, security, and deployment. AI-generated translations can be inaccurate and should be reviewed when precision matters.

## Features

- **Context-aware translation:** Uses Google Gemini through Spring AI to generate definitions and natural-language examples. The prompt considers grammar, idioms, register, and context, and can identify unrecognized input.
- **Language support:** Arabic, English, French, German, Italian, Spanish, Russian, Dutch, and Kurdish in Sorani, Kurmanji, and Badini.
- **Text-to-speech:** Uses ElevenLabs to synthesize speech and return MP3 audio.
- **Personal vocabulary:** Authenticated users can create, list, view, and delete saved terms. Vocabulary is stored in PostgreSQL and isolated by account. Lists are paginated; duplicate terms are prevented and accounts are limited to 5,000 saved terms.
- **Accounts and authentication:** Registration, login, email verification, access-token refresh, logout, and current-user profile operations.
- **Administration:** Admin-only user lookup and management, account activation/deactivation, and role CRUD operations.
- **Database migrations:** Flyway applies schema migrations at application startup.

## Technology

| Area | Technology |
|---|---|
| Language and runtime | Java 25 |
| Web/API | Spring Boot 4.1.2, Spring MVC |
| Authentication and authorization | Spring Security, JWT, BCrypt |
| Persistence | Spring Data JPA, PostgreSQL, Flyway |
| Shared limits and quotas | Redis with Lettuce |
| Local caches | Caffeine |
| Translation | Spring AI Google GenAI |
| Speech synthesis | ElevenLabs REST API |
| Build and tests | Maven, Spring Boot Test, H2 |
| Local and production containers | Docker, Docker Compose |
| CI and image scanning | GitHub Actions, Trivy; Qodana analysis workflow |

## How it is organized

The application separates HTTP controllers, services, repositories, and integrations with external AI providers. PostgreSQL stores accounts, roles, and vocabulary. Redis backs distributed rate limits and quotas. Caffeine holds bounded, per-instance translation and audio caches.

## API overview

All application routes are under `/api/v1`. Except for the authentication routes and health check, requests require an access token sent as `Authorization: Bearer <token>`. Admin routes require an admin role.

| Method | Route | Purpose |
|---|---|---|
| `POST` | `/api/v1/auth/register` | Register an account |
| `POST` | `/api/v1/auth/login` | Authenticate and receive tokens |
| `POST` | `/api/v1/auth/refresh` | Refresh access and refresh tokens |
| `POST` | `/api/v1/auth/logout` | Revoke a refresh token |
| `POST` | `/api/v1/auth/verify-email` | Verify an email address |
| `POST` | `/api/v1/auth/resend-verification` | Request another verification code |
| `GET` / `PUT` | `/api/v1/users/me` | Read or update the authenticated user's profile |
| `POST` | `/api/v1/translate` | Translate a term or expression |
| `POST` | `/api/v1/tts/synthesize` | Synthesize text as MP3 audio |
| `POST` | `/api/v1/tts/stream` | Alternate TTS route returning MP3 audio |
| `POST` | `/api/v1/vocabulary` | Save a vocabulary term |
| `GET` | `/api/v1/vocabulary` | List the authenticated user's terms (paginated) |
| `GET` | `/api/v1/vocabulary/{id}` | Get one of the authenticated user's terms |
| `DELETE` | `/api/v1/vocabulary/{id}` | Delete one of the authenticated user's terms |
| `GET` | `/api/v1/admin` | Search or page through users (admin only) |
| `GET` | `/api/v1/admin/{id}` | Get a user (admin only) |
| `DELETE` | `/api/v1/admin/{id}` | Delete a user (admin only) |
| `PATCH` | `/api/v1/admin/{id}/activate` | Activate a user (admin only) |
| `PATCH` | `/api/v1/admin/{id}/deactivate` | Deactivate a user (admin only) |
| Various | `/api/v1/roles` | Create, list, update, and delete roles (admin only) |
| `GET` | `/actuator/health` | Application health status |

Most JSON endpoints use an envelope with `statusCode`, `message`, and (when present) `data`. TTS endpoints return audio bytes rather than that JSON envelope. Request and response fields are defined by the DTOs in the source code; there is no generated Swagger/OpenAPI reference at this time.

## Performance and reliability

- **Bounded caching:** Translation results are cached in Caffeine (up to 1,000 entries, with a 24-hour expiry). The weighted TTS cache defaults to 64 MiB with a 24-hour expiry. These caches are local to each application instance and are cleared when it restarts.
- **Redis-backed controls:** Redis provides atomic rate limits and daily AI quotas across instances. If Redis is unavailable, protected operations fail closed with `503 Service Unavailable` rather than silently bypassing those controls.
- **Concurrency limits:** Translation, TTS, and password-hashing work have bounded concurrency to protect the application and its providers. These bulkheads are per instance.
- **Bounded data access:** Vocabulary listing is paginated, page sizes are capped, and accounts have a 5,000-term limit. The production database connection pool is configured with a maximum of five connections.
- **Request and provider limits:** Request bodies are limited to 64 KiB. Provider calls have configured timeouts and AI operations have per-user and global daily quotas.
- **Health checks:** Spring Boot Actuator exposes health status for deployment checks; it does not expose a public metrics dashboard.

These are protective controls, not a guarantee of any particular production capacity. Local k6 results depend on the machine and local services used; they do not prove cloud database, Redis, or AI-provider capacity. Load test a staging environment before making capacity or latency commitments.

## Security

- Stateless bearer-token authentication. Access tokens expire after 15 minutes; refresh tokens expire after 30 days and are revocable.
- Passwords are hashed with BCrypt (strength 12) and checked against a password policy. Repeated failed login attempts are subject to lockout.
- Email verification codes are short-lived, attempt-limited, and protected by resend and daily limits.
- Authorization separates ordinary users from administrators. Vocabulary access is scoped to the authenticated owner.
- Redis-backed rate limits protect authentication, translation, speech, and data operations. AI usage also has per-user and global daily quotas.
- Security headers, configured CORS origins, request-size limits, and database query parameterization provide additional safeguards.

The current API does not include password reset, password change, or self-service account deletion. Keep production secrets out of source control; use a secret manager or deployment environment variables.

## Run locally

### Prerequisites

- Java 25
- Docker with Docker Compose, or separately installed PostgreSQL and Redis
- Google Gemini and ElevenLabs API credentials for live translation and speech features
- SMTP settings if you want the application to send verification emails

### Start PostgreSQL and Redis with Docker

1. Copy the example environment file and edit it with local values:

   ```powershell
   Copy-Item .env.example .env
   ```

   `.env` is a local configuration file, not a file to commit. Docker Compose reads it for variable interpolation and the app service also loads it through `env_file`. The host-run Spring Boot app can load it too: `application.properties` uses `spring.config.import=optional:file:.env[.properties]`, relative to the process working directory. PowerShell and k6 do not automatically source `.env`; the k6 command must receive `MINT_JWT_SECRET` in its process environment.

2. Configure the values in `.env` (or the corresponding process environment variables):

   | Variables | Purpose |
   |---|---|
   | `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | PostgreSQL connection for the application. For a host-run app with the Compose database, use port `5433`; inside Compose, the app uses the service address and port `5432`. |
   | `FLYWAY_DB_URL`, `FLYWAY_DB_USERNAME`, `FLYWAY_DB_PASSWORD` | Optional separate connection details for Flyway migrations; if omitted, Flyway uses the `DB_*` values. |
   | `JWT_SECRET`, `VERIFICATION_HMAC_SECRET` | Cryptographic secrets for signing authentication tokens and protecting email-verification codes. Generate strong random values; the JWT secret must decode to at least 32 bytes. |
   | `REDIS_URL`, `REDIS_TEST_URL` | Redis connection for the application and, separately, the Redis integration test. |
   | `CORS_ALLOWED_ORIGINS` | Comma-separated browser origins allowed to call the API. |
   | `ADMIN_USERNAME`, `ADMIN_EMAIL`, `ADMIN_PASSWORD` | Administrator username, email, and password settings. Set a strong local password. |
   | `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_SMTP_AUTH`, `MAIL_SMTP_STARTTLS` | SMTP server, credentials, sender, and authentication/TLS options for verification email. Configure these to deliver real email. |
   | `GEMINI_API_KEY`, `AI_REQUEST_TIMEOUT` | Gemini credential and timeout for AI requests. |
   | `ELEVENLABS_API_KEY`, `ELEVENLABS_MODEL_ID`, `ELEVENLABS_VOICE_ID` | ElevenLabs credential and voice/model selections for speech synthesis. |

   The example values are for local development only. Replace placeholders, keep secrets out of source control, and use a secret manager or deployment environment variables in production. Set `SPRING_PROFILES_ACTIVE=dev` for a host-run local app; the Compose app service sets its own profile.

3. Start the database and Redis:

   ```powershell
   docker compose up -d postgres redis
   ```

   Compose publishes PostgreSQL on `localhost:5433` and Redis on `localhost:6379`. For a Java application running on your host, set `DB_URL` to `jdbc:postgresql://localhost:5433/translatorservice_db`. The example environment file may use PostgreSQL on port `5432`; make sure the application and database use the same port and credentials. If you use native PostgreSQL on `5432`, do not also start the Compose PostgreSQL service.

4. Start the application from the repository root:

   ```powershell
   .\mvnw.cmd spring-boot:run
   ```

   Flyway applies database migrations during startup. The API is then available at `http://localhost:8080`.

The application requires configured provider credentials to use live translation and TTS. Configure SMTP to deliver real verification emails. Never use development credentials, seeded test accounts, or test data in production.

## Tests and CI

Run the Maven verification lifecycle:

```powershell
.\mvnw.cmd verify
```

On Unix-like systems, use `./mvnw verify`. The GitHub Actions CI workflow runs Maven verification with Java 25 and PostgreSQL 17 and Redis services. Separate workflows run Qodana analysis and build/scan container images with Trivy; pull-request image scans fail on fixable HIGH or CRITICAL findings. The scheduled scan reports findings for the published image without acting as a merge gate.

## Load testing with k6

`load-test.js` exercises application flows and supports load, stress, spike, soak, and abusive-traffic scenarios. **Always set `VUS` explicitly**: the script's default can start a very large test. Run only against systems you own or have permission to test, and use staging for high-volume tests.

The reported 16,300-VU run did **not** meet its thresholds: 5.12% of HTTP requests failed (the limit is below 1%), endpoint p95 latency was about 2.3 seconds, and business-logic/check success was below 99%. The repeated connection-refused messages mean k6 could not connect to `localhost:8080` at those moments; this output alone does not establish why. Treat this as a failed run, not evidence of stable capacity, and do not immediately repeat the same peak.

Check the exact command, `TEST_TYPE`, `VUS`, and `load-test.js` version before another run. In the current script, `load` stages ramp to no more than `VUS` (25%, 60%, then 100%), while `stress` deliberately ramps up to 1.5 times `VUS`. Therefore, a reported peak of 16,300 does not match a 10,000-VU target in either current profile; reconcile the run's settings and script version first.

### Troubleshooting a failed local run

Use these checks only with your own disposable local test stack and test data. Do not rerun the failed peak until the services are healthy and you have checked what happened.

1. Before another test, check the Compose services and API readiness:

   ```powershell
   docker compose ps
   Invoke-RestMethod -Uri 'http://localhost:8080/actuator/health/readiness'
   ```

   Confirm `app`, `postgres`, and `redis` are running and healthy, and that the readiness response reports `UP`. If readiness fails or the app is unhealthy, do not start k6 yet. These checks assume the API is running as the Compose `app` service.

2. If a refusal happens during a test, inspect the service logs around the first failure:

   ```powershell
   docker compose logs --since '15m' --timestamps app postgres redis
   ```

   Look for application errors, service restarts, or PostgreSQL/Redis errors around that time. The k6 output shows what requests failed, but the application and dependency logs are needed to identify why.

3. During a small local run, watch container resource use in another PowerShell window:

   ```powershell
   docker compose stats app postgres redis
   ```

   This shows the Compose containers, not the k6 runner. Also use Windows Task Manager to watch the `k6` process and overall CPU and memory use, especially when k6 and the services share the same computer.

Interpret the symptoms separately: **connection refused** means no service accepted the TCP connection at the target address and port at that moment; it is not an HTTP response and does not by itself identify the cause. **HTTP 429** means the API returned a rate-limit response after receiving the request. **Rising latency** means requests are connecting and taking longer to complete; p95 latency above the script's threshold is a performance regression even if the request eventually succeeds. A metric tagged `{type:db}` classifies the request; it does not alone prove the database caused the failure.

The examples below mint local JWTs from the test accounts. Set `MINT_JWT_SECRET` to the same value as the application's `JWT_SECRET`. PowerShell and k6 do not load `.env` automatically; from the repository root, run this once in the same PowerShell window before the k6 command. It reads the value without printing it and only sets it for the current window:

```powershell
$jwtLine = (Select-String -Path .env -Pattern '^\s*JWT_SECRET\s*=' | Select-Object -First 1).Line
if ([string]::IsNullOrWhiteSpace($jwtLine)) { throw 'JWT_SECRET not found in .env' }
$secret = ($jwtLine -replace '^\s*JWT_SECRET\s*=\s*', '').Trim()
if ($secret.Length -ge 2 -and (($secret.StartsWith('"') -and $secret.EndsWith('"')) -or ($secret.StartsWith("'") -and $secret.EndsWith("'")))) {
  $secret = $secret.Substring(1, $secret.Length - 2)
}
if ([string]::IsNullOrWhiteSpace($secret)) { throw 'JWT_SECRET is empty in .env' }
$env:MINT_JWT_SECRET = $secret
Remove-Variable jwtLine, secret
'MINT_JWT_SECRET is set for this PowerShell session'
```

If the application is run directly on the host, make sure its process also uses that same `JWT_SECRET`. Re-run the setup snippet whenever you open a new PowerShell window.

For example, a small local run with AI calls disabled:

```powershell
k6 run `
  -e BASE_URL=http://localhost:8080 `
  -e TEST_TYPE=load `
  -e VUS=10 `
  -e HOLD=30s `
  -e AI_MODE=off `
  -e MINT_JWT_SECRET="$env:MINT_JWT_SECRET" `
  -e GENERATED_USER_COUNT=100 `
  -e GENERATED_USER_START=1 `
  -e RUN_ID=local-smoke-10 `
  .\load-test.js
```

This command generates `loadtest-001@loadtest.invalid` through `loadtest-100@loadtest.invalid`. These accounts must already exist as enabled, email-verified users in the same disposable local database. If the first 100 accounts are not present, prepare the disposable database using the project's local test-data setup before running k6. The emails supplied to k6 must exist in the target database. `seed-load-users.sql` adds `loadtest-101` through `loadtest-10000` to a disposable database that already has the first 100; it is safe to run more than once. If `loadtest-001` through `loadtest-1000` were already seeded, rerunning the script adds only the next 9,000 accounts. Never run it against production or real user data.

After the 10-VU smoke run, increase the target in measured steps (for example, 25, 50, then 100 VUs). Move to the next step only if the previous run meets its k6 thresholds and the readiness endpoint and Compose services remain healthy throughout. If a threshold fails, latency regresses, or a service becomes unhealthy, stop increasing and diagnose the issue first. Use a distinct `RUN_ID` for each run, keep all test data disposable, and do not change rate limits or database-pool settings just to make a run pass.

The 10,000-VU command below is a later test, not the next step after the smoke run. Use it only after increasing through measured lower levels while meeting thresholds and keeping the local services healthy. Set `MINT_JWT_SECRET` to the same secret used by the application and generate the matching email range:

```powershell
k6 run `
  -e BASE_URL=http://localhost:8080 `
  -e TEST_TYPE=load `
  -e VUS=10000 `
  -e HOLD=30s `
  -e AI_MODE=off `
  -e MINT_JWT_SECRET="$env:MINT_JWT_SECRET" `
  -e GENERATED_USER_COUNT=10000 `
  -e GENERATED_USER_START=1 `
  -e RUN_ID=local-smoke-10000 `
  .\load-test.js
```

The generated list is `loadtest-001@loadtest.invalid` through `loadtest-10000@loadtest.invalid`. Do not pass `USERS_FILE` for this run. This 10,000-VU test can place substantial load on the machine running k6 as well as the application and database; run it only against your disposable local test environment. Live or cache-miss AI tests can consume provider quota and incur costs.

## Deployment

The Docker image is built and published to GitHub Container Registry by the repository's publishing workflow. A deploy hook can be configured for the deployment platform. Production deployments need correctly configured PostgreSQL, Redis, CORS origins, JWT and verification secrets, provider credentials, and SMTP settings. Use managed services and platform secrets rather than committing credentials or relying on local Compose defaults.

## Current scope

- Translation quality depends on the configured AI provider and should not be treated as guaranteed or certified.
- The local k6 runs described during development exercised the local database flow with AI disabled; they are not cloud capacity tests.
- Caches and concurrency bulkheads are per application instance; Redis-backed limits and quotas are shared.
- There is no password reset/change flow, self-service account deletion, or generated API documentation yet.
