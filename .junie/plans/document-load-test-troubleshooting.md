---
sessionId: session-261214-150205-oe7u
---

# Requirements

### Goal
Add beginner-friendly, ordered guidance for interpreting the failed high-VU run and deciding what to do next.

### In Scope
- Explain that the reported thresholds failed: 5.12% failed HTTP requests, latency p95 around 2.3 seconds, and repeated connection refusals mean this run did not demonstrate stable capacity.
- Explain that `connection refused` means the API was not accepting connections at that address at those moments; logs are needed to identify why. Distinguish it from HTTP 429 rate limiting and slow responses.
- Guide the user to verify the selected `TEST_TYPE` and actual peak VUs, confirm app health and logs, monitor resource use, and increase VUs gradually only after a lower step is healthy.
- Keep all guidance scoped to the user's own disposable local test environment; do not recommend blindly raising rate limits or database-pool settings.

### Out of Scope
- Changing application capacity settings or asserting that this machine can sustain 10,000 users.

# Technical Design

### Current Implementation
- `load-test.js` defaults to `TEST_TYPE=load`; its load stages target at most `PEAK_VUS`, while `stress` deliberately ramps to 1.5× `PEAK_VUS`. The reported 16,300 peak should therefore be reconciled with the exact command, profile, and script version before another run.
- `compose.yaml` publishes the app on `localhost:8080`, provides readiness health checks, and sets `restart: unless-stopped`; `docker compose ps`, logs, and stats can help establish whether the app or a dependency became unhealthy or restarted.
- `application-prod.properties` sets Hikari's maximum pool size to 5. `Part3_Performance_Audit.md` explicitly says pool and server tuning should wait for measured evidence and known database connection limits.
- `application.properties` optionally imports `.env`, but PowerShell and k6 do not automatically read it. The README currently says host-run Spring Boot never loads `.env`, so correct that wording to reflect the configured Spring import.

### Proposed Changes
Update `README.md`'s k6 section with a short, plain-language troubleshooting runbook: stop repeating the failed peak; check the readiness endpoint and Compose status; inspect app/PostgreSQL/Redis logs and container resource use around the first failure; verify profile, VU target, test-account range, and secret; then run a small `load` profile and increase through measured steps only when thresholds and service health remain acceptable. Include concise PowerShell/Compose examples and explain what connection refusal, 429s, and latency regressions indicate. Keep application configuration unchanged.

# Validation

### Documentation Checks
- Confirm the instructions match `load-test.js` profile stages, the Compose service names/ports/health check, and current environment-variable behavior.
- Review the sample commands for PowerShell syntax, explicit `TEST_TYPE=load`, an explicit VU target, AI disabled, and a distinct run ID.
- Check the README diff for clarity and run `git diff --check`; no high-load test or database modification is part of this documentation change.

# Delivery Steps

### ✓ Step 1: Explain the failed run and VU-profile discrepancy in README
The README explains why the provided run is not a successful capacity result and how to reconcile its reported 16,300 VUs.

- Update the k6 guidance in `README.md` to interpret the failed success, latency, HTTP-failure, and connection-refusal signals without claiming a root cause that the output alone cannot prove.
- Document the `load-test.js` distinction: `load` targets no more than `VUS`, while `stress` deliberately targets 1.5× `VUS`.
- Direct the user to verify the exact command, `TEST_TYPE`, `VUS`, and script version before rerunning.

### ✓ Step 2: Add ordered local diagnosis and health checks
The README provides a safe preflight and failure-diagnosis sequence for the local Compose stack.

- Add PowerShell and Compose checks using the existing app readiness endpoint and the `app`, `postgres`, and `redis` services from `compose.yaml`.
- Explain how to inspect service status, logs near the first refusal, and container resource use; clarify that local k6 runner resource use must be monitored separately.
- Distinguish connection refusals from HTTP 429 rate-limit responses and slow requests, and state that logs are needed to identify the underlying failure.

### ✓ Step 3: Document a gradual rerun path and align configuration notes
The README shows a conservative, repeatable way to build load without jumping straight back to the failed peak.

- Provide an explicit, low-VU `TEST_TYPE=load` example with AI disabled and the generated local test-account range.
- Recommend increasing the target in measured increments only after the previous run stays healthy and meets its thresholds; keep the disposable-local-data warning.
- Correct the host-run `.env` explanation to match `spring.config.import` in `application.properties`, while noting that k6/PowerShell still require the JWT secret to be passed into their process environment.
- Include documentation consistency review and `git diff --check`; do not run k6 or alter database/application tuning.