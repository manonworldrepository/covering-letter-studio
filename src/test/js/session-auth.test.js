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

test("stores login tokens for the tab session and restores them after reload", async () => {
  const storage = createStorage();
  let cleanedUrl;
  const auth = createSessionAuth({
    fetchImpl: async (_input, init = {}) => ({
      status: 200,
      authorization: new Headers(init.headers).get("Authorization")
    }),
    storage,
    location: { search: "?access_token=access-1&refresh_token=refresh-1", pathname: "/" },
    replaceUrl: (url) => { cleanedUrl = url; },
    logger: createLogger()
  });

  assert.equal(cleanedUrl, "/");
  await auth.fetchWithAuth("/api/private");

  const restoredAuth = createSessionAuth({
    fetchImpl: async (_input, init = {}) => ({
      status: 200,
      authorization: new Headers(init.headers).get("Authorization")
    }),
    storage,
    location: { search: "", pathname: "/" },
    logger: createLogger()
  });
  const restoredResponse = await restoredAuth.fetchWithAuth("/api/private");

  assert.equal(restoredResponse.authorization, "Bearer access-1");
});

test("refreshes and retries the failed request with the new access token", async () => {
  const calls = [];
  const storage = createStorage();
  const auth = createSessionAuth({
    fetchImpl: async (input, init = {}) => {
      const url = input.toString();
      const authorization = new Headers(init.headers).get("Authorization");
      calls.push({ url, authorization });
      if (url === "/api/auth/refresh") {
        return createResponse(200, { access_token: "access-2", refresh_token: "refresh-2" });
      }
      return authorization === "Bearer access-2" ? createResponse(200) : createResponse(401);
    },
    storage,
    location: { search: "?access_token=access-1&refresh_token=refresh-1", pathname: "/" },
    logger: createLogger()
  });

  const response = await auth.fetchWithAuth("/api/private");

  assert.equal(response.status, 200);
  assert.deepEqual(calls, [
    { url: "/api/private", authorization: "Bearer access-1" },
    { url: "/api/auth/refresh", authorization: "Bearer refresh-1" },
    { url: "/api/private", authorization: "Bearer access-2" }
  ]);

  const restoredAuth = createSessionAuth({
    fetchImpl: async (input, init = {}) => {
      calls.push({ url: input.toString(), authorization: new Headers(init.headers).get("Authorization") });
      return createResponse(200);
    },
    storage,
    location: { search: "", pathname: "/" },
    logger: createLogger()
  });
  await restoredAuth.fetchWithAuth("/api/after-reload");

  assert.deepEqual(calls.at(-1), { url: "/api/after-reload", authorization: "Bearer access-2" });
});

test("concurrent expired requests share one refresh and each retry", async () => {
  let refreshCount = 0;
  const auth = createSessionAuth({
    fetchImpl: async (input, init = {}) => {
      const url = input.toString();
      const authorization = new Headers(init.headers).get("Authorization");
      if (url === "/api/auth/refresh") {
        refreshCount += 1;
        await new Promise((resolve) => setTimeout(resolve, 5));
        return createResponse(200, { access_token: "access-2", refresh_token: "refresh-2" });
      }
      return authorization === "Bearer access-2" ? createResponse(200) : createResponse(401);
    },
    storage: createStorage(),
    location: { search: "?access_token=access-1&refresh_token=refresh-1", pathname: "/" },
    logger: createLogger()
  });

  const responses = await Promise.all([
    auth.fetchWithAuth("/api/private/one"),
    auth.fetchWithAuth("/api/private/two")
  ]);

  assert.equal(refreshCount, 1);
  assert.deepEqual(responses.map((response) => response.status), [200, 200]);
});

test("clearing auth tokens removes the persisted tab-session tokens", async () => {
  const storage = createStorage();
  const auth = createSessionAuth({
    fetchImpl: async () => createResponse(200),
    storage,
    location: { search: "?access_token=access-1&refresh_token=refresh-1", pathname: "/" },
    logger: createLogger()
  });

  auth.clearTokens();

  const restoredAuth = createSessionAuth({
    fetchImpl: async (_input, init = {}) => ({
      status: 200,
      authorization: new Headers(init.headers).get("Authorization")
    }),
    storage,
    location: { search: "", pathname: "/" },
    logger: createLogger()
  });
  const response = await restoredAuth.fetchWithAuth("/api/private");

  assert.equal(response.authorization, null);
});