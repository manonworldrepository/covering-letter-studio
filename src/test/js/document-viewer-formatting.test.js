const assert = require("node:assert/strict");
const { test } = require("node:test");
const { escapeHtml, formatExtractedText } = require("../../main/resources/static/document-viewer-formatting.js");

test("escapes HTML characters before rendering extracted text", () => {
  assert.equal(escapeHtml(`<script title="x">'&</script>`), "&lt;script title=&quot;x&quot;&gt;&#39;&amp;&lt;/script&gt;");
  assert.equal(formatExtractedText("<script>alert(1)</script>"), "<p>&lt;script&gt;alert(1)&lt;/script&gt;</p>");
});

test("formats paragraphs, headings, and pipe-separated tables", () => {
  assert.equal(
    formatExtractedText("# Experience\r\nFirst line\r\nsecond line\r\n\r\nRole | Dates\r\nEngineer | 2024"),
    '<h3 class="doc-text-heading">Experience</h3><p>First line second line</p>' +
      '<table class="document-viewer-table"><tr><th>Role</th><th>Dates</th></tr><tr><td>Engineer</td><td>2024</td></tr></table>'
  );
});

test("shows an explanatory placeholder for empty extracted text", () => {
  assert.equal(
    formatExtractedText(" \r\n "),
    '<div class="document-viewer-empty">No extractable text was found in this file.</div>'
  );
});