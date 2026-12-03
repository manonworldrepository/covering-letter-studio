const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const path = require("node:path");
const { test } = require("node:test");
const { createSessionAuth } = require("../../main/resources/static/session-auth.js");

function createStorage() {
  const values = new Map();
  return {
    getItem: (key) => values.get(key) || null,
    setItem: (key, value) => values.set(key, value),
    removeItem: (key) => values.delete(key)
  };
}

function createResponse(status, body = {}) {
  return {
    status,
    ok: status >= 200 && status < 300,
    json: async () => body
  };
}

function createLogger() {
  return { log() {} };
}

test("main page loads and installs the session-auth helper", () => {
  const html = readFileSync(path.resolve(__dirname, "../../main/resources/static/index.html"), "utf8");

  assert.match(html, /<script src="\/session-auth\.js"><\/script>/);
  assert.match(html, /const sessionAuth = window\.SessionAuth\.createSessionAuth/);
  assert.match(html, /window\.fetch = sessionAuth\.fetchWithAuth;/);
});

test("silent refresh overlay blocks the app while leaving the activity panel above it", () => {
  const html = readFileSync(path.resolve(__dirname, "../../main/resources/static/index.html"), "utf8");

  assert.match(html, /class="session-refresh-overlay" id="session-refresh-overlay" role="status"[^>]*hidden/);
  assert.match(html, /\.session-refresh-overlay \{[^}]*z-index: 10000/);
  assert.match(html, /body\.session-refreshing \.log-panel \{ z-index: 10001; \}/);
  assert.match(html, /onRefreshState: \(isRefreshing\) => \{[\s\S]*?element\.inert = true;/);
});

test("returning to a visible tab checks the current session instead of refreshing unconditionally", () => {
  const html = readFileSync(path.resolve(__dirname, "../../main/resources/static/index.html"), "utf8");
  const visibilityHandler = html.match(/document\.addEventListener\("visibilitychange", \(\) => \{[\s\S]*?\n    \}\);/)?.[0];

  assert.ok(visibilityHandler);
  assert.match(visibilityHandler, /checkSession\(\)/);
  assert.doesNotMatch(visibilityHandler, /attemptRefresh\(\)/);
});

test("heartbeat handling relies on the shared 401 refresh-and-retry path", () => {
  const html = readFileSync(path.resolve(__dirname, "../../main/resources/static/index.html"), "utf8");
  const heartbeatCheck = html.match(/function checkSession\(\) \{[\s\S]*?\n    \}/)?.[0];

  assert.ok(heartbeatCheck);
  assert.doesNotMatch(heartbeatCheck, /attemptRefresh\(\)/);
});

test("activity log polling does not trigger a separate token refresh", () => {
  const html = readFileSync(path.resolve(__dirname, "../../main/resources/static/index.html"), "utf8");
  const logHandlers = html.slice(html.indexOf("async function refreshLogs()"), html.indexOf("async function recordUserAction"));

  assert.ok(logHandlers.length > 0);
  assert.doesNotMatch(logHandlers, /attemptRefresh\(\)/);
});

test("ignores legacy JWT query parameters and removes JWTs from browser storage", async () => {
  const storage = createStorage();
  storage.setItem("cover-letter-studio.auth-tokens", JSON.stringify({
    accessToken: "legacy-access",
    refreshToken: "legacy-refresh",
    sessionId: "legacy-session-123"
  }));
  const calls = [];
  const auth = createSessionAuth({
    fetchImpl: async (input, init = {}) => {
      calls.push({
        url: input.toString(),
        authorization: new Headers(init.headers).get("Authorization"),
        credentials: init.credentials,
        sessionId: new Headers(init.headers).get("X-Client-Session-Id")
      });
      return createResponse(200);
    },
    storage,
    location: { search: "?access_token=legacy-access&refresh_token=legacy-refresh", pathname: "/" },
    logger: createLogger()
  });

  await auth.fetchWithAuth("/api/private");
  const sessionId = storage.getItem("cover-letter-studio.session-id");
  const restoredAuth = createSessionAuth({
    fetchImpl: async (_input, init = {}) => ({
      authorization: new Headers(init.headers).get("Authorization"),
      credentials: init.credentials,
      sessionId: new Headers(init.headers).get("X-Client-Session-Id")
    }),
    storage,
    location: { search: "", pathname: "/" },
    logger: createLogger()
  });
  const restoredResponse = await restoredAuth.fetchWithAuth("/api/private");

  assert.equal(storage.getItem("cover-letter-studio.auth-tokens"), null);
  assert.equal(sessionId, "legacy-session-123");
  assert.equal(calls[0].authorization, null);
  assert.equal(calls[0].credentials, "same-origin");
  assert.equal(restoredResponse.authorization, null);
  assert.equal(restoredResponse.credentials, "same-origin");
  assert.equal(restoredResponse.sessionId, sessionId);
});

test("refreshes cookies and retries the failed request without exposing JWTs to JavaScript", async () => {
  const calls = [];
  const storage = createStorage();
  let cookiesRefreshed = false;
  const auth = createSessionAuth({
    fetchImpl: async (input, init = {}) => {
      const url = input.toString();
      calls.push({
        url,
        authorization: new Headers(init.headers).get("Authorization"),
        credentials: init.credentials
      });
      if (url === "/api/auth/refresh") {
        cookiesRefreshed = true;
        return createResponse(200, { status: "refreshed" });
      }
      if (url === "/api/session/heartbeat") return createResponse(cookiesRefreshed ? 200 : 401);
      return cookiesRefreshed ? createResponse(200) : createResponse(401);
    },
    storage,
    location: { search: "", pathname: "/" },
    logger: createLogger()
  });

  const response = await auth.fetchWithAuth("/api/private");

  assert.equal(response.status, 200);
  assert.deepEqual(calls, [
    { url: "/api/private", authorization: null, credentials: "same-origin" },
    { url: "/api/session/heartbeat", authorization: null, credentials: "same-origin" },
    { url: "/api/auth/refresh", authorization: null, credentials: "same-origin" },
    { url: "/api/private", authorization: null, credentials: "same-origin" }
  ]);
  assert.equal(storage.getItem("cover-letter-studio.auth-tokens"), null);
});

test("shows refresh state until silent token refresh has completed", async () => {
  const refreshStates = [];
  let completeRefresh;
  let cookiesRefreshed = false;
  const auth = createSessionAuth({
    fetchImpl: async (input, init = {}) => {
      const url = input.toString();
      if (url === "/api/auth/refresh") {
        return new Promise((resolve) => {
          completeRefresh = (response) => {
            cookiesRefreshed = true;
            resolve(response);
          };
        });
      }
      if (url === "/api/session/heartbeat") return createResponse(401);
      return cookiesRefreshed ? createResponse(200) : createResponse(401);
    },
    storage: createStorage(),
    location: { search: "", pathname: "/" },
    logger: createLogger(),
    onRefreshState: (isRefreshing) => refreshStates.push(isRefreshing)
  });

  const pendingRequest = auth.fetchWithAuth("/api/private");
  while (!completeRefresh) await new Promise((resolve) => setImmediate(resolve));

  assert.deepEqual(refreshStates, [true]);
  completeRefresh(createResponse(200, { status: "refreshed" }));
  assert.equal((await pendingRequest).status, 200);
  assert.deepEqual(refreshStates, [true, false]);
});

test("clears refresh state when silent token refresh fails", async () => {
  const refreshStates = [];
  const auth = createSessionAuth({
    fetchImpl: async (input) => input.toString() === "/api/auth/refresh" ? createResponse(401) : createResponse(401),
    storage: createStorage(),
    location: { search: "", pathname: "/" },
    logger: createLogger(),
    onRefreshState: (isRefreshing) => refreshStates.push(isRefreshing)
  });

  await auth.fetchWithAuth("/api/private");

  assert.deepEqual(refreshStates, [true, false]);
});

test("uses the same non-secret session id for heartbeat and refresh requests", async () => {
  const storage = createStorage();
  const calls = [];
  let cookiesRefreshed = false;
  const auth = createSessionAuth({
    fetchImpl: async (input, init = {}) => {
      const url = input.toString();
      const headers = new Headers(init.headers);
      calls.push({ url, sessionId: headers.get("X-Client-Session-Id") });
      if (url === "/api/session/heartbeat") return createResponse(401);
      if (url === "/api/auth/refresh") {
        cookiesRefreshed = true;
        return createResponse(200, { status: "refreshed" });
      }
      return cookiesRefreshed ? createResponse(200) : createResponse(401);
    },
    storage,
    location: { search: "", pathname: "/" },
    logger: createLogger()
  });

  await auth.fetchWithAuth("/api/private");

  const sessionRequests = calls.filter(({ url }) => url === "/api/session/heartbeat" || url === "/api/auth/refresh");
  assert.equal(sessionRequests.length, 2);
  assert.match(sessionRequests[0].sessionId || "", /^[a-zA-Z0-9_-]{8,64}$/);
  assert.equal(sessionRequests[1].sessionId, sessionRequests[0].sessionId);
  assert.equal(storage.getItem("cover-letter-studio.session-id"), sessionRequests[0].sessionId);
});

test("reuses a still-valid access token after a request returns unauthorized", async () => {
  const calls = [];
  let refreshCount = 0;
  const auth = createSessionAuth({
    fetchImpl: async (input, init = {}) => {
      const url = input.toString();
      const authorization = new Headers(init.headers).get("Authorization");
      calls.push({ url, authorization, credentials: init.credentials });
      if (url === "/api/session/heartbeat") return createResponse(200);
      if (url === "/api/auth/refresh") refreshCount += 1;
      return createResponse(401);
    },
    storage: createStorage(),
    location: { search: "", pathname: "/" },
    logger: createLogger()
  });

  const response = await auth.fetchWithAuth("/api/private");

  assert.equal(response.status, 401);
  assert.equal(refreshCount, 0);
  assert.deepEqual(calls, [
    { url: "/api/private", authorization: null, credentials: "same-origin" },
    { url: "/api/session/heartbeat", authorization: null, credentials: "same-origin" },
    { url: "/api/private", authorization: null, credentials: "same-origin" }
  ]);
});

test("concurrent expired requests share one refresh and each retry", async () => {
  let refreshCount = 0;
  let cookiesRefreshed = false;
  const auth = createSessionAuth({
    fetchImpl: async (input, init = {}) => {
      const url = input.toString();
      if (url === "/api/auth/refresh") {
        refreshCount += 1;
        await new Promise((resolve) => setTimeout(resolve, 5));
        cookiesRefreshed = true;
        return createResponse(200, { status: "refreshed" });
      }
      if (url === "/api/session/heartbeat") return createResponse(cookiesRefreshed ? 200 : 401);
      return cookiesRefreshed ? createResponse(200) : createResponse(401);
    },
    storage: createStorage(),
    location: { search: "", pathname: "/" },
    logger: createLogger()
  });

  const responses = await Promise.all([
    auth.fetchWithAuth("/api/private/one"),
    auth.fetchWithAuth("/api/private/two")
  ]);

  assert.equal(refreshCount, 1);
  assert.deepEqual(responses.map((response) => response.status), [200, 200]);
});

test("clearing auth state removes legacy JWTs and rotates the non-secret session id", async () => {
  const storage = createStorage();
  storage.setItem("cover-letter-studio.auth-tokens", JSON.stringify({
    accessToken: "legacy-access",
    refreshToken: "legacy-refresh",
    sessionId: "old-session-123"
  }));
  const auth = createSessionAuth({
    fetchImpl: async () => createResponse(200),
    storage,
    location: { search: "", pathname: "/" },
    logger: createLogger()
  });

  const oldSessionId = storage.getItem("cover-letter-studio.session-id");
  auth.clearTokens();

  const restoredAuth = createSessionAuth({
    fetchImpl: async (_input, init = {}) => ({
      status: 200,
      authorization: new Headers(init.headers).get("Authorization"),
      sessionId: new Headers(init.headers).get("X-Client-Session-Id")
    }),
    storage,
    location: { search: "", pathname: "/" },
    logger: createLogger()
  });
  const response = await restoredAuth.fetchWithAuth("/api/private");

  assert.equal(storage.getItem("cover-letter-studio.auth-tokens"), null);
  assert.notEqual(storage.getItem("cover-letter-studio.session-id"), oldSessionId);
  assert.equal(response.authorization, null);
  assert.equal(response.sessionId, storage.getItem("cover-letter-studio.session-id"));
});