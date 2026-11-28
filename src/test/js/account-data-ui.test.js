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
    listeners: {},
    classList: { add() {}, remove() {} },
    appendChild(child) { this.children.push(child); },
    addEventListener(event, handler) { this.listeners[event] = handler; },
    setAttribute(name, value) { this[name] = value; }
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
  const previewUrls = [];
  const pendingDeletes = [];
  const loadAdminWorkspaces = new Function(
    "document",
    "currentUserIsAdmin",
    "adminDataStatus",
    "adminWorkspacesList",
    "requestJson",
    "openStoredDocumentViewer",
    "showAdminDocumentDeleteModal",
    `return (${loaderSource});`
  )(
    dom,
    true,
    adminDataStatus,
    adminWorkspacesList,
    async () => accounts,
    (url) => previewUrls.push(url),
    (...args) => pendingDeletes.push(args)
  );

  await loadAdminWorkspaces();

  assert.equal(adminDataStatus.textContent, "");
  assert.equal(adminWorkspacesList.children.length, 1);
  const resumeRow = adminWorkspacesList.children[0].children[2].children[0];
  const resumeActions = resumeRow.children[1].children;
  assert.equal(resumeRow.children[0].tagName, "span");
  assert.equal(resumeRow.children[0].textContent, "resume.pdf");
  assert.deepEqual(resumeActions.map((button) => button.textContent), ["Preview", "Delete"]);
  resumeActions[0].listeners.click();
  resumeActions[1].listeners.click();
  assert.deepEqual(previewUrls, ["/api/admin/resumes/resume-1/view?email=person%40example.com"]);
  assert.deepEqual(pendingDeletes, [["person@example.com", "resumes", accounts[0].resumes[0]]]);

  const documentRow = adminWorkspacesList.children[0].children[4].children[0];
  assert.equal(documentRow.children[0].textContent, "reference.pdf");
  assert.deepEqual(documentRow.children[1].children.map((button) => button.textContent), ["Preview", "Delete"]);
  documentRow.children[1].children[0].listeners.click();
  documentRow.children[1].children[1].listeners.click();
  assert.deepEqual(previewUrls[1], "/api/admin/supporting-documents/document-1/view?email=person%40example.com");
  assert.deepEqual(pendingDeletes[1], ["person@example.com", "supporting-documents", accounts[0].supportingDocuments[0]]);
});

test("top menu uses compact labels and a labeled settings button", () => {
  const htmlPath = path.resolve(__dirname, "../../main/resources/static/index.html");
  const html = readFileSync(htmlPath, "utf8");

  assert.match(html, /id="nav-resume-tailoring"[\s\S]*?\r?\n\s*Resume\r?\n\s*<\/button>/);
  assert.match(html, /id="nav-applied-jobs"[\s\S]*?\r?\n\s*List Jobs\r?\n\s*<\/button>/);
  const settingsButton = html.match(/<button id="settings-open"[\s\S]*?<\/button>/)?.[0];
  assert.ok(settingsButton, "expected the Settings menu button");
  assert.match(settingsButton, /aria-label="Settings"/);
  assert.match(settingsButton, /<svg[\s\S]*?aria-hidden="true"[\s\S]*?Settings\s*<\/button>/);
  assert.match(html, /\.header-inner \.nav-menu \{[^}]*flex: 1 1 auto;[^}]*justify-content: center;/);
  assert.match(html, /\.header-inner \.user-info \{[^}]*margin-left: 0;/);
});

test("settings controls align right and show the API-key toggle active state", () => {
  const htmlPath = path.resolve(__dirname, "../../main/resources/static/index.html");
  const html = readFileSync(htmlPath, "utf8");
  const resetSection = html.match(/<div class="settings-reset-section" hidden>([\s\S]*?)<\/div>/)?.[1];

  assert.match(html, /class="settings-key-controls"[\s\S]*?id="settings-key-visibility"/);
  assert.match(html, /class="settings-model-controls"[\s\S]*?id="settings-model"[\s\S]*?id="settings-load-models"/);
  assert.match(html, /#settings-load-models\s*\{[^}]*width:\s*auto;/);
  assert.match(html, /class="settings-model-info"[\s\S]*?id="settings-model-status"[\s\S]*?id="settings-current-model"/);
  assert.match(html, /class="settings-model-info"[\s\S]*?id="settings-model-status"[\s\S]*?id="settings-current-model"[\s\S]*?<\/div>[\s\S]*?class="field settings-email-section"/);
  assert.match(html, /class="actions settings-actions"[\s\S]*?id="settings-save"[\s\S]*?class="settings-reset-section" hidden[\s\S]*?id="settings-reset-open"/);
  assert.match(html, /class="actions settings-actions"[\s\S]*?<\/div>\s*<div class="status" id="settings-status"/);
  assert.match(html, /#settings-key-visibility\.is-visible[^\n]*background:\s*#dcfce7/);
  assert.match(html, /classList\.toggle\("is-visible", visible\)/);
  assert.ok(resetSection, "expected the admin-only reset action");
  assert.doesNotMatch(resetSection, /<h2|class="hint"/);
});

test("first-run setup stretches role and remove buttons to the email field height", () => {
  const templatePath = path.resolve(__dirname, "../../main/resources/templates/allowed-emails-setup.html");
  const template = readFileSync(templatePath, "utf8");

  assert.match(template, /\.email-row\s*\{[^}]*align-items:\s*stretch;/);
  assert.match(template, /\.email-row button\s*\{[^}]*padding:\s*8px 12px;/);
  assert.doesNotMatch(template, /\.email-row button\s*\{[^}]*height:/);
  assert.match(template, /<button class="danger" id="clear-emails"/);
  assert.match(template, /\.danger\s*\{[^}]*background:\s*#dc2626;[^}]*color:\s*#fff;/);
  assert.match(template, /\.danger:hover\s*\{[^}]*background:\s*#b91c1c;/);
});

test("settings role and remove buttons stretch to the email field height", () => {
  const htmlPath = path.resolve(__dirname, "../../main/resources/static/index.html");
  const html = readFileSync(htmlPath, "utf8");

  assert.match(html, /\.settings-email-row\s*\{[^}]*align-items:\s*stretch;/);
  assert.match(html, /\.settings-email-row button\s*\{[^}]*padding:\s*8px 12px;/);
  assert.doesNotMatch(html, /\.settings-email-row button\s*\{[^}]*height:/);
});