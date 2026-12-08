const assert = require("node:assert/strict");
const { test } = require("node:test");
const { createApiClient, responseError } = require("../../main/resources/static/api-client.js");

function createResponse(status, body = {}, text = "") {
  return {
    status,
    ok: status >= 200 && status < 300,
    json: async () => body,
    text: async () => text
  };
}

test("JSON requests use same-origin credentials and return parsed bodies", async () => {
  let request;
  const client = createApiClient({
    fetchImpl: async (url, options) => {
      request = { url, options };
      return createResponse(200, { ok: true });
    }
  });

  assert.deepEqual(await client.requestJson("/api/example", { method: "POST" }), { ok: true });
  assert.deepEqual(request, {
    url: "/api/example",
    options: { cache: "no-store", credentials: "same-origin", method: "POST" }
  });
});

test("failed JSON requests preserve HTTP status and API error details", async () => {
  const client = createApiClient({ fetchImpl: async () => createResponse(409, {}, '{"message":"Already exists"}') });

  await assert.rejects(client.requestJson("/api/example"), (error) => {
    assert.equal(error.message, "Already exists");
    assert.equal(error.status, 409);
    return true;
  });
});

test("response errors use a fallback for empty bodies and bound plain-text details", async () => {
  assert.equal(await responseError(createResponse(503), "Unavailable"), "Unavailable (HTTP 503).");
  assert.equal(await responseError(createResponse(400, {}, "Bad request"), "Request failed"), "Bad request");
  assert.equal(await responseError(createResponse(400, {}, "x".repeat(600)), "Request failed"), "x".repeat(500));
});