const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const path = require("node:path");
const { test } = require("node:test");

test("account-aware inline application script parses successfully", () => {
  const htmlPath = path.resolve(__dirname, "../../main/resources/static/index.html");
  const html = readFileSync(htmlPath, "utf8");
  const scripts = [...html.matchAll(/<script(?:\s[^>]*)?>([\s\S]*?)<\/script>/gi)];
  const inlineScript = scripts.map((match) => match[1]).find((script) => script.trim().length > 0);

  assert.ok(inlineScript, "expected the application to have an inline script");
  assert.doesNotThrow(() => new Function(inlineScript));
});

test("account data loader renders documents using the DOM document", async () => {
  const htmlPath = path.resolve(__dirname, "../../main/resources/static/index.html");
  const html = readFileSync(htmlPath, "utf8");
  const inlineScript = [...html.matchAll(/<script(?:\s[^>]*)?>([\s\S]*?)<\/script>/gi)]
    .map((match) => match[1])
    .find((script) => script.trim().length > 0);
  const loaderSource = inlineScript.match(/async function loadAdminWorkspaces\(\) \{[\s\S]*?\n    \}/)?.[0];

  assert.ok(loaderSource, "expected the account data loader to be defined");

  const createElement = (tagName) => ({
    tagName,
    children: [],
    classList: { add() {}, remove() {} },
    appendChild(child) { this.children.push(child); },
    addEventListener() {}
  });
  const dom = { createElement };
  const adminDataStatus = { classList: { add() {}, remove() {} }, textContent: "" };
  const adminWorkspacesList = {
    children: [],
    replaceChildren() { this.children = []; },
    appendChild(child) { this.children.push(child); }
  };
  const accounts = [{
    email: "person@example.com",
    resumes: [{ id: "resume-1", filename: "resume.pdf" }],
    supportingDocuments: [{ id: "document-1", filename: "reference.pdf" }]
  }];
  const loadAdminWorkspaces = new Function(
    "document",
    "currentUserIsAdmin",
    "adminDataStatus",
    "adminWorkspacesList",
    "requestJson",
    "openStoredDocumentViewer",
    `return (${loaderSource});`
  )(dom, true, adminDataStatus, adminWorkspacesList, async () => accounts, () => {});

  await loadAdminWorkspaces();

  assert.equal(adminDataStatus.textContent, "");
  assert.equal(adminWorkspacesList.children.length, 1);
  assert.equal(adminWorkspacesList.children[0].children[2].children[0].textContent, "resume.pdf");
  assert.equal(adminWorkspacesList.children[0].children[4].children[0].textContent, "reference.pdf");
});