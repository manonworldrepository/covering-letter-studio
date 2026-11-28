const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const path = require("node:path");
const { test } = require("node:test");

test("allowed-email screens expose green/red admin toggles before remove actions", () => {
  const indexPath = path.resolve(__dirname, "../../main/resources/static/index.html");
  const setupPath = path.resolve(__dirname, "../../main/resources/templates/allowed-emails-setup.html");
  const settingsHtml = readFileSync(indexPath, "utf8");
  const setupHtml = readFileSync(setupPath, "utf8");

  for (const html of [settingsHtml, setupHtml]) {
    assert.match(html, /admin-role-toggle\.is-admin[^\n]*background:\s*#dcfce7/);
    assert.match(html, /admin-role-toggle\.not-admin[^\n]*background:\s*#fde8ec/);
    assert.match(html, /row\.append\(input, adminToggle, remove\)/);
    assert.match(html, /aria-pressed/);
    assert.doesNotMatch(html, /admin\.type\s*=\s*["']radio["']/);
  }

  assert.match(settingsHtml, /request\.adminEmails\s*=\s*selectedAdminEmails\.join\(["'],["']\)/);
  assert.match(setupHtml, /adminEmails:\s*adminEmails\.join\(["'],["']\)/);
});