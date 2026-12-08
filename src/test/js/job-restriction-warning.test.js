const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const path = require("node:path");
const { test } = require("node:test");
const { fromResponse } = require("../../main/resources/static/job-restriction-warning.js");

test("reads Gemini's structured eligibility assessment from generation responses", () => {
  assert.deepEqual(
    fromResponse({ eligibilityAssessment: { locationRequired: true, sponsorshipUnavailable: false } }),
    { locationRequired: true, sponsorshipUnavailable: false, assessmentComplete: true }
  );
  assert.deepEqual(
    fromResponse({ eligibilityAssessment: { locationRequired: false, sponsorshipUnavailable: true } }),
    { locationRequired: false, sponsorshipUnavailable: true, assessmentComplete: true }
  );
});

test("marks missing and non-boolean assessment values as incomplete", () => {
  assert.deepEqual(fromResponse({}), {
    locationRequired: false,
    sponsorshipUnavailable: false,
    assessmentComplete: false
  });
  assert.deepEqual(
    fromResponse({ eligibilityAssessment: { locationRequired: "true", sponsorshipUnavailable: 1 } }),
    { locationRequired: false, sponsorshipUnavailable: false, assessmentComplete: false }
  );
});

test("both generation flows use Gemini's response and keep the activity panel active", () => {
  const htmlPath = path.resolve(__dirname, "../../main/resources/static/index.html");
  const html = readFileSync(htmlPath, "utf8");
  const inlineScript = [...html.matchAll(/<script(?:\s[^>]*)?>([\s\S]*?)<\/script>/gi)]
    .map((match) => match[1])
    .find((script) => script.includes("showJobRestrictionWarning"));
  const coverLetterHandler = inlineScript.match(/document\.querySelector\("#generator"\)\.addEventListener\("submit", async \(event\) => \{[\s\S]*?\n    \}\);/)?.[0];
  const resumeHandler = inlineScript.match(/resumeTailoringForm\.addEventListener\("submit", async \(event\) => \{[\s\S]*?\n    \}\);/)?.[0];

  assert.ok(coverLetterHandler, "expected the cover-letter submit handler");
  assert.ok(resumeHandler, "expected the resume-tailoring submit handler");
  for (const handler of [coverLetterHandler, resumeHandler]) {
    assert.ok(handler.indexOf("await requestJson") < handler.indexOf("fromResponse(body)"));
    assert.doesNotMatch(handler, /analyzeJobDescription/);
    assert.match(handler, /finally\s*\{[\s\S]*?showJobRestrictionWarning\(jobRestrictionAssessment\)/);
  }
  assert.match(html, /<script src="\/job-restriction-warning\.js"><\/script>/);
  assert.match(html, /role="alertdialog" aria-modal="true"/);
  assert.match(html, /body\.job-restriction-warning-active \.log-panel \{ z-index: 10001; \}/);
  assert.match(inlineScript, /element === activityLogPanel \|\| element === jobRestrictionWarningModal/);
  assert.match(inlineScript, /jobRestrictionWarningOk\.addEventListener\("click", dismissJobRestrictionWarning\)/);
});