// k6 High-Scale Load Test for translatorservice (Default: 10,000 VUs)
//
// Run against staging/perf environment only:
//   k6 run -e BASE_URL=https://staging.example.com -e AI_MODE=cached -e MINT_JWT_SECRET=... -e USERS_FILE=./users.json load-test.js
//   k6 run -e BASE_URL=https://staging.example.com -e TEST_TYPE=spike -e VUS=10000 ... load-test.js
//
// Token sources (first match wins):
//   1. MINT_JWT_SECRET + GENERATED_USER_COUNT (loadtest-NNN@loadtest.invalid email range)
//   2. MINT_JWT_SECRET + USERS_FILE (JSON array of emails: ["u1@test.com", ...])
//   3. MINT_JWT_SECRET + TEST_EMAILS (comma-separated emails)
//   4. AUTH_TOKENS (comma-separated pre-minted tokens)
//   5. AUTH_TOKEN (single token - will hit per-user 429 limits rapidly at scale)
//   6. LOGIN_EMAIL + LOGIN_PASSWORD (single login in setup)
//
// OS Tuning Reminder for 10,000 VUs on the k6 runner machine:
//   ulimit -n 250000
//   sudo sysctl -w net.ipv4.ip_local_port_range="1024 65535"
//   sudo sysctl -w net.ipv4.tcp_tw_reuse=1
//
// Cleanup rows created by this run:
//   DELETE FROM terms WHERE term_word LIKE 'lt-<run-id>-%';

import http from 'k6/http';
import { check, group, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';
import { SharedArray } from 'k6/data';
import crypto from 'k6/crypto';
import encoding from 'k6/encoding';
import exec from 'k6/execution';

// ---------------------------------------------------------------- configuration

const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/$/, '');
const AI_MODE = (__ENV.AI_MODE || 'cached').toLowerCase(); // off | cached | live
const TEST_TYPE = (__ENV.TEST_TYPE || 'load').toLowerCase(); // load | stress | spike | soak | abusive
const RUN_ID = __ENV.RUN_ID || `run-${Date.now()}`;
if (!/^[A-Za-z0-9-]{1,24}$/.test(RUN_ID)) {
    throw new Error('RUN_ID must be 1-24 letters, numbers, or hyphens');
}

const PEAK_VUS = parseInt(__ENV.VUS || '10000', 10);
const HOLD = __ENV.HOLD || '10m';
const THINK_MIN = parseFloat(__ENV.THINK_MIN || '1.5');
const THINK_MAX = parseFloat(__ENV.THINK_MAX || '4.0');
const TOKEN_TTL_SEC = 900; // 15 min JWT lifetime
const TOKEN_REFRESH_THRESHOLD_SEC = 720; // Re-mint locally at 12 min to prevent mid-test expiry

const WANT_REFRESH = !!(__ENV.REFRESH_TOKEN || (__ENV.LOGIN_EMAIL && __ENV.LOGIN_PASSWORD));
const AI_EXPECTED = http.expectedStatuses(200, 422, 429);
const WRITE_EXPECTED = http.expectedStatuses(200, 429);

// Memory-efficient shared user list across all 10,000 VUs
const userEmails = new SharedArray('userEmails', function () {
    if (__ENV.GENERATED_USER_COUNT) {
        const count = Number(__ENV.GENERATED_USER_COUNT);
        const start = Number(__ENV.GENERATED_USER_START || '1');
        if (!Number.isInteger(count) || count < 1 || !Number.isInteger(start) || start < 1) {
            throw new Error('GENERATED_USER_COUNT and GENERATED_USER_START must be positive integers');
        }
        return Array.from({ length: count }, (_, index) =>
            `loadtest-${String(start + index).padStart(3, '0')}@loadtest.invalid`);
    }
    if (__ENV.USERS_FILE) {
        const raw = open(__ENV.USERS_FILE);
        return JSON.parse(raw); // Expects ["user1@example.com", "user2@example.com", ...]
    }
    if (__ENV.TEST_EMAILS) {
        return __ENV.TEST_EMAILS.split(',').map((e) => e.trim()).filter(Boolean);
    }
    return [];
});

// ---------------------------------------------------------------- custom metrics

const rateLimitedCounter = new Counter('http_429_rate_limited');
const providerErrorCounter = new Counter('ai_502_provider_errors');
const tokenRefreshCounter = new Counter('vu_local_token_mints');
const endToEndCrudTrend = new Trend('crud_lifecycle_duration', true);
const businessSuccessRate = new Rate('business_logic_success');

// ---------------------------------------------------------------- test data

const LANGS = [
    'ARABIC', 'FRENCH', 'GERMAN', 'ITALIAN', 'SPANISH', 'RUSSIAN', 'DUTCH',
    'KURDISH_SORANI', 'KURDISH_KURMANJI', 'KURDISH_BADINI',
];
const WORDS = [
    'water', 'house', 'book', 'friend', 'window', 'garden', 'market', 'river', 'bridge', 'journey',
    'kitchen', 'mountain', 'teacher', 'letter', 'island', 'forest', 'weather', 'airport', 'mirror', 'candle',
    'pocket', 'harvest', 'lantern', 'blanket', 'compass', 'orchard', 'whisper', 'meadow', 'anchor', 'saddle',
];
const CACHED_TERMS = ['hello', 'water', 'house', 'book', 'friend'];
const CACHED_SENTENCES = [
    'Hello, how are you?', 'Good morning', 'Thank you very much',
    'Where is the station?', 'See you tomorrow',
];
const LIVE_SENTENCES = WORDS.map((w) => `Please bring me the ${w}.`);

// ---------------------------------------------------------------- scenarios & stages

function buildStages() {
    switch (TEST_TYPE) {
        case 'spike':
            return [
                { duration: '1m', target: Math.floor(PEAK_VUS * 0.1) }, // Baseline 1k
                { duration: '30s', target: PEAK_VUS },                  // Sudden spike to 10k
                { duration: '3m', target: PEAK_VUS },                   // Hold spike
                { duration: '30s', target: Math.floor(PEAK_VUS * 0.1) },// Drop back to 1k
                { duration: '2m', target: Math.floor(PEAK_VUS * 0.1) }, // Verify recovery
                { duration: '30s', target: 0 },
            ];
        case 'stress':
            return [
                { duration: '2m', target: Math.floor(PEAK_VUS * 0.5) },
                { duration: '2m', target: PEAK_VUS },
                { duration: '2m', target: Math.floor(PEAK_VUS * 1.25) }, // Push 25% past target
                { duration: '2m', target: Math.floor(PEAK_VUS * 1.5) },  // Push 50% past target
                { duration: '1m', target: 0 },
            ];
        case 'soak':
            return [
                { duration: '5m', target: PEAK_VUS },
                { duration: __ENV.HOLD || '45m', target: PEAK_VUS },
                { duration: '2m', target: 0 },
            ];
        case 'load':
        default:
            // Stepped ramp allows JVM JIT, HikariCP pools, and Caffeine caches to warm safely
            return [
                { duration: '1m30s', target: Math.floor(PEAK_VUS * 0.25) }, // 2,500 VUs
                { duration: '1m30s', target: Math.floor(PEAK_VUS * 0.60) }, // 6,000 VUs
                { duration: '2m', target: PEAK_VUS },                       // 10,000 VUs
                { duration: HOLD, target: PEAK_VUS },                       // Sustained peak
                { duration: '1m', target: 0 },
            ];
    }
}

const scenarios = TEST_TYPE === 'abusive'
    ? {
        abusiveWrite: {
            executor: 'constant-arrival-rate',
            exec: 'abusiveWrite',
            rate: 45,
            timeUnit: '1m',
            duration: '2m',
            preAllocatedVUs: 2,
            maxVUs: 5,
        },
    }
    : {
        mixed: {
            executor: 'ramping-vus',
            exec: 'mixed',
            startVUs: 0,
            stages: buildStages(),
            gracefulRampDown: '30s',
        },
    };

if (WANT_REFRESH && TEST_TYPE !== 'abusive') {
    scenarios.refresh = {
        executor: 'constant-arrival-rate',
        exec: 'refresh',
        rate: 8,
        timeUnit: '1m',
        duration: HOLD,
        preAllocatedVUs: 1,
        maxVUs: 1,
        startTime: '2m',
    };
}

// ---------------------------------------------------------------- thresholds (SLOs)

// 1. Replace the static `const thresholds = { ... }` block with dynamic thresholds:
const thresholds = {
    http_req_failed: ['rate<0.01'],
    business_logic_success: ['rate>0.99'],
    checks: ['rate>0.99'],
};

if (TEST_TYPE === 'abusive') {
    thresholds['http_req_duration{name:POST /vocabulary}'] = ['p(95)<500', 'p(99)<1500'];
} else {
    thresholds['http_req_failed{type:db}'] = ['rate<0.005'];
    thresholds['http_req_duration{name:GET /vocabulary}'] = ['p(95)<400', 'p(99)<1200'];
    thresholds['http_req_duration{name:GET /vocabulary/{id}}'] = ['p(95)<250', 'p(99)<800'];
    thresholds['http_req_duration{name:POST /vocabulary}'] = ['p(95)<500', 'p(99)<1500'];
    thresholds['http_req_duration{name:DELETE /vocabulary/{id}}'] = ['p(95)<400', 'p(99)<1200'];
    thresholds['http_req_duration{name:GET /users/me}'] = ['p(95)<250', 'p(99)<800'];
    if (WANT_REFRESH) {
        thresholds['http_req_duration{type:auth}'] = ['p(95)<800'];
    }
    if (AI_MODE === 'cached') {
        thresholds['http_req_duration{type:ai}'] = ['p(95)<1500', 'p(99)<3000'];
    } else if (AI_MODE === 'live') {
        thresholds['http_req_duration{type:ai}'] = ['p(95)<12000', 'p(99)<20000'];
    }
}
if (AI_MODE === 'cached') {
    thresholds['http_req_duration{type:ai}'] = ['p(95)<1500', 'p(99)<3000'];
} else if (AI_MODE === 'live') {
    thresholds['http_req_duration{type:ai}'] = ['p(95)<12000', 'p(99)<20000'];
}

export const options = {
    scenarios,
    thresholds,
    // Crucial for 10,000 VUs: prevents k6 from storing megabytes of response bodies in RAM.
    // Endpoints that inspect JSON explicitly override this with `responseType: 'text'`.
    discardResponseBodies: true,
    noConnectionReuse: false,
    userAgent: `k6-loadtest/${RUN_ID}`,
    summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

// ---------------------------------------------------------------- helpers

function authParams(token, type, name, extra) {
    return Object.assign({
        headers: {
            Authorization: `Bearer ${token}`,
            'Content-Type': 'application/json',
        },
        tags: { type, name },
    }, extra || {});
}

function parse(res) {
    if (!res || !res.body) return null;
    try {
        return JSON.parse(res.body);
    } catch (_) {
        return null;
    }
}

function recordCommonMetrics(res) {
    if (res.status === 429) {
        rateLimitedCounter.add(1);
    } else if (res.status === 502 || res.status === 503 || res.status === 504) {
        providerErrorCounter.add(1);
    }
}

function envelopeOk(res, status, name) {
    recordCommonMetrics(res);
    const body = parse(res);
    const ok = check(res, {
        [`${name}: status ${status}`]: (r) => r.status === status,
        [`${name}: envelope statusCode ${status}`]: () => body !== null && body.statusCode === status,
    });
    businessSuccessRate.add(ok);
    return ok;
}

function pick(list) {
    return list[Math.floor(Math.random() * list.length)];
}

function b64url(obj) {
    return encoding.b64encode(JSON.stringify(obj), 'rawurl');
}

function mintToken(secretB64, email) {
    const now = Math.floor(Date.now() / 1000);
    const key = encoding.b64decode(secretB64, 'std');
    let jwtAlgorithm = 'HS256';
    let hashAlgorithm = 'sha256';
    if (key.byteLength >= 64) {
        jwtAlgorithm = 'HS512';
        hashAlgorithm = 'sha512';
    } else if (key.byteLength >= 48) {
        jwtAlgorithm = 'HS384';
        hashAlgorithm = 'sha384';
    } else if (key.byteLength < 32) {
        throw new Error('MINT_JWT_SECRET must decode to at least 32 bytes');
    }

    const head = b64url({ alg: jwtAlgorithm, typ: 'JWT' });
    const body = b64url({ sub: email, iss: 'translator-service', iat: now, exp: now + TOKEN_TTL_SEC });
    const sig = crypto.hmac(hashAlgorithm, key, `${head}.${body}`, 'base64rawurl');
    return `${head}.${body}.${sig}`;
}

// ---------------------------------------------------------------- VU state & token rotation

let vuToken = null;
let vuTokenMintedAt = 0;
let myTermId = null;

function getVuToken(data) {
    const vuIndex = exec.vu.idInTest - 1;

    // Dynamic local minting prevents 15-minute JWT expiration during long 10k ramps/soaks
    if (data.canMint && userEmails.length > 0) {
        const now = Math.floor(Date.now() / 1000);
        if (!vuToken || (now - vuTokenMintedAt) >= TOKEN_REFRESH_THRESHOLD_SEC) {
            const email = userEmails[vuIndex % userEmails.length];
            vuToken = mintToken(__ENV.MINT_JWT_SECRET, email);
            vuTokenMintedAt = now;
            tokenRefreshCounter.add(1);
        }
        return vuToken;
    }

    return data.tokens[vuIndex % data.tokens.length];
}

// ---------------------------------------------------------------- setup

export function setup() {
    console.log(`Starting ${TEST_TYPE.toUpperCase()} test | Run ID: ${RUN_ID} | Target VUs: ${PEAK_VUS} | AI Mode: ${AI_MODE}`);

    const canMint = !!(__ENV.MINT_JWT_SECRET && userEmails.length > 0);
    let tokens = [];

    if (canMint) {
        // Mint just one token in setup to validate the secret & user existence
        tokens = [mintToken(__ENV.MINT_JWT_SECRET, userEmails[0])];
        if (userEmails.length < PEAK_VUS) {
            console.warn(`WARNING: Only ${userEmails.length} emails provided for ${PEAK_VUS} VUs. Users will share rate-limit buckets.`);
        }
    } else if (__ENV.AUTH_TOKENS) {
        tokens = __ENV.AUTH_TOKENS.split(',').map((s) => s.trim()).filter(Boolean);
    } else if (__ENV.AUTH_TOKEN) {
        tokens = [__ENV.AUTH_TOKEN];
        console.warn('WARNING: Single AUTH_TOKEN used for all VUs. Expect heavy 429 rate-limiting.');
    }

    let refreshToken = __ENV.REFRESH_TOKEN || null;
    if (__ENV.LOGIN_EMAIL && __ENV.LOGIN_PASSWORD) {
        const res = http.post(
            `${BASE_URL}/api/v1/auth/login`,
            JSON.stringify({ email: __ENV.LOGIN_EMAIL, password: __ENV.LOGIN_PASSWORD }),
            {
                headers: { 'Content-Type': 'application/json' },
                tags: { type: 'setup', name: 'login' },
                responseType: 'text',
            }
        );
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
        throw new Error('No tokens configured: provide MINT_JWT_SECRET + USERS_FILE/TEST_EMAILS, AUTH_TOKENS, AUTH_TOKEN, or LOGIN_EMAIL+LOGIN_PASSWORD');
    }

    const probe = http.get(
        `${BASE_URL}/api/v1/users/me`,
        authParams(tokens[0], 'setup', 'probe', { responseType: 'text' })
    );
    if (probe.status !== 200) {
        throw new Error(`token probe failed with status ${probe.status}: ${probe.body}`);
    }

    return { tokens, refreshToken, canMint };
}

// ---------------------------------------------------------------- scenario: mixed traffic

export function mixed(data) {
    const token = getVuToken(data);
    const roll = Math.random();

    if (roll < 0.65) {
        group('Read Flow', () => readPath(token));
    } else if (roll < 0.85) {
        group('Write & Lifecycle Flow', () => writePath(token));
    } else if (roll < 0.95) {
        if (AI_MODE === 'off') {
            group('Read Flow', () => readPath(token));
        } else {
            group('AI Flow', () => aiPath(token));
        }
    } else {
        group('Profile Flow', () => profilePath(token));
    }

    sleep(THINK_MIN + Math.random() * (THINK_MAX - THINK_MIN));
}

// 2. Update `abusiveWrite` to record `businessSuccessRate` and ensure enough requests hit 429 within 1 minute:
export function abusiveWrite(data) {
    const token = getVuToken(data);
    const response = createTerm(token, { responseCallback: WRITE_EXPECTED });
    recordCommonMetrics(response);

    let ok = false;
    if (response.status === 200) {
        const body = parse(response);
        ok = check(response, {
            'abusive write: saved': (r) => r.status === 200 && body && body.statusCode === 200,
        });
    } else {
        ok = check(response, {
            'abusive write: rate limited with retry header': (r) =>
                r.status === 429 && !!r.headers['Retry-After'],
        });
    }
    businessSuccessRate.add(ok);
}

// ---------------------------------------------------------------- endpoint flows

function createTerm(token, extra) {
    const payload = {
        termWord: `lt-${RUN_ID}-${exec.vu.idInTest}-${exec.vu.iterationInScenario}-${Date.now()}`,
        sourceLanguage: 'ENGLISH',
        targetLanguage: 'FRENCH',
        exampleSentence: 'load test sentence',
        termDefinitions: ['alpha', 'beta'],
        exampleDefinition: 'phrase de test',
    };
    return http.post(
        `${BASE_URL}/api/v1/vocabulary`,
        JSON.stringify(payload),
        authParams(token, 'db', 'POST /vocabulary', Object.assign({ responseType: 'text' }, extra || {}))
    );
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

    if (r < 0.60) {
        const page = Math.floor(Math.random() * 5);
        const res = http.get(
            `${BASE_URL}/api/v1/vocabulary?page=${page}&size=20&sort=id,desc`,
            authParams(token, 'db', 'GET /vocabulary', { responseType: 'text' })
        );
        if (envelopeOk(res, 200, 'list')) {
            const body = parse(res);
            check(body, {
                'list: data.content is an array': (b) => b !== null && b.data && Array.isArray(b.data.content),
                'list: data.page metadata present': (b) => b !== null && b.data && b.data.page !== undefined,
            });
        }
    } else if (r < 0.85) {
        const id = ensureTerm(token);
        if (!id) return;

        const res = http.get(
            `${BASE_URL}/api/v1/vocabulary/${id}`,
            authParams(token, 'db', 'GET /vocabulary/{id}', { responseType: 'text' })
        );
        if (envelopeOk(res, 200, 'get-by-id')) {
            const body = parse(res);
            check(body, {
                'get-by-id: termWord present': (b) => b !== null && b.data && typeof b.data.termWord === 'string',
                'get-by-id: definitions mapped': (b) => b !== null && b.data && Array.isArray(b.data.termDefinitions),
            });
        }
    } else {
        profilePath(token);
    }
}

function profilePath(token) {
    const res = http.get(
        `${BASE_URL}/api/v1/users/me`,
        authParams(token, 'db', 'GET /users/me', { responseType: 'text' })
    );
    if (envelopeOk(res, 200, 'me')) {
        const body = parse(res);
        check(body, { 'me: email present': (b) => b !== null && b.data && typeof b.data.email === 'string' });
    }
}

function writePath(token) {
    const start = Date.now();
    const created = createTerm(token);
    if (!envelopeOk(created, 200, 'create-term')) {
        return;
    }

    const body = parse(created);
    if (body && body.data && body.data.id) {
        // Verify read-after-write consistency before deletion
        const fetched = http.get(
            `${BASE_URL}/api/v1/vocabulary/${body.data.id}`,
            authParams(token, 'db', 'GET /vocabulary/{id}', { responseType: 'text' })
        );
        envelopeOk(fetched, 200, 'verify-created-term');

        const del = http.del(
            `${BASE_URL}/api/v1/vocabulary/${body.data.id}`,
            null,
            authParams(token, 'db', 'DELETE /vocabulary/{id}', { responseType: 'text' })
        );
        if (envelopeOk(del, 200, 'delete-term')) {
            endToEndCrudTrend.add(Date.now() - start);
        }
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

    const res = http.post(
        `${BASE_URL}/api/v1/translate`,
        JSON.stringify(payload),
        authParams(token, 'ai', 'POST /translate', {
            responseCallback: AI_EXPECTED,
            responseType: 'text',
        })
    );
    recordCommonMetrics(res);

    const statusOk = check(res, { 'translate: 200/422/429': (r) => r.status === 200 || r.status === 422 || r.status === 429 });
    businessSuccessRate.add(statusOk);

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
    // Audio binary is discarded globally via discardResponseBodies: true, saving huge bandwidth/RAM
    const res = http.post(
        `${BASE_URL}/api/v1/tts/synthesize`,
        JSON.stringify({ text, language: 'ENGLISH' }),
        authParams(token, 'ai', 'POST /tts/synthesize', { responseCallback: AI_EXPECTED })
    );
    recordCommonMetrics(res);

    const statusOk = check(res, { 'tts: 200/429': (r) => r.status === 200 || r.status === 429 });
    businessSuccessRate.add(statusOk);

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

    const res = http.post(
        `${BASE_URL}/api/v1/auth/refresh`,
        JSON.stringify({ refreshToken: refreshChain }),
        {
            headers: { 'Content-Type': 'application/json' },
            tags: { type: 'auth', name: 'POST /auth/refresh' },
            responseType: 'text',
        }
    );

    if (envelopeOk(res, 200, 'refresh')) {
        const body = parse(res);
        if (body && body.data && body.data.refreshToken) {
            check(body, { 'refresh: new access + refresh token': (b) => !!b.data.token && !!b.data.refreshToken });
            refreshChain = body.data.refreshToken;
        } else {
            refreshBroken = true;
        }
    } else {
        refreshBroken = true;
    }
}