(function (root, factory) {
  const api = factory();
  if (typeof module === "object" && module.exports) module.exports = api;
  if (root) root.DocumentViewerFormatting = api;
})(typeof globalThis !== "undefined" ? globalThis : this, function () {
  function escapeHtml(value) {
    return String(value)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function formatExtractedText(rawText) {
    const text = (rawText || "").replace(/\r\n/g, "\n").trim();
    if (!text) {
      return `<div class="document-viewer-empty">No extractable text was found in this file.</div>`;
    }
    const lines = text.split("\n");
    const parts = [];
    let paragraph = [];
    let tableRows = [];

    const flushParagraph = () => {
      if (paragraph.length === 0) return;
      parts.push(`<p>${escapeHtml(paragraph.join(" "))}</p>`);
      paragraph = [];
    };

    const flushTable = () => {
      if (tableRows.length === 0) return;
      const rowsHtml = tableRows.map((cells, index) => {
        const tag = index === 0 ? "th" : "td";
        return `<tr>${cells.map((cell) => `<${tag}>${escapeHtml(cell)}</${tag}>`).join("")}</tr>`;
      }).join("");
      parts.push(`<table class="document-viewer-table">${rowsHtml}</table>`);
      tableRows = [];
    };

    lines.forEach((line) => {
      const trimmed = line.trim();
      if (!trimmed) {
        flushParagraph();
        flushTable();
        return;
      }
      if (trimmed.startsWith("# ")) {
        flushParagraph();
        flushTable();
        parts.push(`<h3 class="doc-text-heading">${escapeHtml(trimmed.slice(2))}</h3>`);
        return;
      }
      if (trimmed.includes(" | ")) {
        flushParagraph();
        tableRows.push(trimmed.split(" | ").map((cell) => cell.trim()));
        return;
      }
      flushTable();
      paragraph.push(trimmed);
    });
    flushParagraph();
    flushTable();
    return parts.join("");
  }

  return { escapeHtml, formatExtractedText };
});