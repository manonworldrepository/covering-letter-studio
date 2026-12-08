const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const path = require("node:path");
const { test } = require("node:test");

const html = readFileSync(path.resolve(__dirname, "../../main/resources/static/index.html"), "utf8");

test("application page loads feature modules before its integration script", () => {
  const moduleScripts = [
    "/api-client.js",
    "/document-viewer-formatting.js",
    "/applied-jobs-ui.js",
    "/account-data-ui.js"
  ];
  const inlineScriptStart = html.indexOf("<script>");

  assert.notEqual(inlineScriptStart, -1, "expected the page integration script");
  moduleScripts.forEach((scriptPath) => {
    const scriptTag = `<script src="${scriptPath}"></script>`;
    assert.ok(html.includes(scriptTag), `expected ${scriptPath} to be included`);
    assert.ok(html.indexOf(scriptTag) < inlineScriptStart, `${scriptPath} must load before the integration script`);
  });
});

test("page integration script parses and delegates to purpose-specific modules", () => {
  const inlineScript = [...html.matchAll(/<script(?:\s[^>]*)?>([\s\S]*?)<\/script>/gi)]
    .map((match) => match[1])
    .find((script) => script.trim().length > 0);

  assert.ok(inlineScript, "expected the page integration script");
  assert.doesNotThrow(() => new Function(inlineScript));
  assert.match(inlineScript, /AppApi\.createApiClient/);
  assert.match(inlineScript, /DocumentViewerFormatting\.formatExtractedText/);
  assert.match(inlineScript, /AppliedJobsUi\.getRemovableJobs/);
  assert.match(inlineScript, /AccountDataUi\.createAccountDataController/);
});