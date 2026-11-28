const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const path = require("node:path");
const { test } = require("node:test");
const { getPage } = require("../../main/resources/static/applied-jobs-pagination.js");

function getInlineApplicationScript() {
  const htmlPath = path.resolve(__dirname, "../../main/resources/static/index.html");
  const html = readFileSync(htmlPath, "utf8");
  return [...html.matchAll(/<script(?:\s[^>]*)?>([\s\S]*?)<\/script>/gi)]
    .map((match) => match[1])
    .find((script) => script.trim().length > 0);
}

test("returns the selected page and correct boundaries", () => {
  const jobs = Array.from({ length: 23 }, (_, index) => `job-${index + 1}`);

  assert.deepEqual(getPage(jobs, 2, 10), {
    items: jobs.slice(10, 20),
    page: 2,
    pageCount: 3,
    pageSize: 10,
    totalItems: 23,
    firstItem: 11,
    lastItem: 20
  });
  assert.deepEqual(getPage(jobs, 3, 10).items, jobs.slice(20));
  assert.equal(getPage(jobs, 3, 10).lastItem, 23);
});

test("clamps requested pages when a list shrinks or a page is out of range", () => {
  const jobs = ["job-1", "job-2", "job-3"];

  assert.equal(getPage(jobs, 8, 2).page, 2);
  assert.deepEqual(getPage(jobs, 0, 2).items, ["job-1", "job-2"]);
});

test("handles empty lists and invalid page sizes", () => {
  assert.deepEqual(getPage([], 4, 10), {
    items: [],
    page: 1,
    pageCount: 0,
    pageSize: 10,
    totalItems: 0,
    firstItem: 0,
    lastItem: 0
  });
  assert.equal(getPage(Array.from({ length: 11 }), 1, 0).pageCount, 2);
});

test("formats applied-job grid dates with a three-letter month and no year", () => {
  const script = getInlineApplicationScript();
  const formatterSource = script.match(/function formatAppliedJobDate\(value\) \{[\s\S]*?\n    \}/)?.[0];

  assert.ok(formatterSource, "expected the applied-job date formatter");
  const formatAppliedJobDate = new Function(`return (${formatterSource});`)();

  assert.equal(formatAppliedJobDate("2026-02-03T09:15:00"), "03.Feb");
  assert.equal(formatAppliedJobDate("2026-11-18T09:15:00"), "18.Nov");
});

test("applied-job date column is labeled Date for users and administrators", () => {
  const script = getInlineApplicationScript();

  assert.match(script, /\?\s*\["Job Title", "Company", "User", "Date"\]\s*:\s*\["Job Title", "Company", "Date"\]/);
});

test("both applied-job pagination directions request scrolling to the page end", () => {
  const script = getInlineApplicationScript();
  const navigationSource = script.match(/function goToAppliedJobsPage\(page\) \{[\s\S]*?\n    \}/)?.[0];

  assert.ok(navigationSource, "expected shared applied-job page navigation");
  const navigate = (currentPage, page, pageCount) => {
    const calls = [];
    const runNavigation = new Function(
      "currentPage",
      "page",
      "pageCount",
      "loadAppliedJobs",
      `let appliedJobsCurrentPage = currentPage;\nconst appliedJobsPageCount = pageCount;\n${navigationSource}\ngoToAppliedJobsPage(page);\nreturn appliedJobsCurrentPage;`
    );
    const updatedPage = runNavigation(currentPage, page, pageCount, (options) => calls.push(options));
    return { currentPage: updatedPage, calls };
  };

  assert.match(script, /appliedJobsPreviousPage\.addEventListener\("click", \(\) => \{\s*goToAppliedJobsPage\(appliedJobsCurrentPage - 1\);/);
  assert.match(script, /appliedJobsNextPage\.addEventListener\("click", \(\) => \{\s*goToAppliedJobsPage\(appliedJobsCurrentPage \+ 1\);/);
  assert.match(script, /if \(scrollToPageEnd\) \{\s*scrollAppliedJobsToPageEnd\(\);/);
  assert.deepEqual(navigate(3, 2, 3), { currentPage: 2, calls: [{ scrollToPageEnd: true }] });
  assert.deepEqual(navigate(1, 2, 3), { currentPage: 2, calls: [{ scrollToPageEnd: true }] });
  assert.deepEqual(navigate(1, 0, 3), { currentPage: 1, calls: [] });
  assert.deepEqual(navigate(3, 4, 3), { currentPage: 3, calls: [] });
});

test("page-end scrolling targets the document bottom after pagination loads", () => {
  const script = getInlineApplicationScript();
  const scrollSource = script.match(/function scrollAppliedJobsToPageEnd\(\) \{[\s\S]*?\n    \}/)?.[0];

  assert.ok(scrollSource, "expected a page-end scroll helper");
  let scrollOptions;
  const runScroll = new Function(
    "window",
    "document",
    `${scrollSource}\nscrollAppliedJobsToPageEnd();`
  );
  runScroll(
    { scrollTo: (options) => { scrollOptions = options; } },
    { documentElement: { scrollHeight: 3210 } }
  );

  assert.deepEqual(scrollOptions, { top: 3210, behavior: "smooth" });
});