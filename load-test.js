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
