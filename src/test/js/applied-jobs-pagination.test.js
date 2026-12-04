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

test("only applied-job owners and shared rows show the remove action", () => {
  const script = getInlineApplicationScript();
  const ownershipSource = script.match(/function ownsAppliedJob\(job\) \{[\s\S]*?\n    \}/)?.[0];
  const permissionSource = script.match(/const canDeleteJob = job\.shared \|\| ownsAppliedJob\(job\);/)?.[0];

  assert.ok(ownershipSource, "expected normalized applied-job ownership check");
  assert.ok(permissionSource, "expected applied-job row delete permissions");
  const canDeleteJob = new Function(
    "currentUserEmail",
    "currentUserIsAdmin",
    "job",
    `${ownershipSource}\n${permissionSource}\nreturn canDeleteJob;`
  );

  assert.equal(canDeleteJob("user@example.com", false, { shared: false, ownerEmail: "user@example.com" }), true);
  assert.equal(canDeleteJob("Admin@Example.com", true, { shared: false, ownerEmail: " admin@example.com " }), true);
  assert.equal(canDeleteJob("admin@example.com", true, { shared: false, ownerEmail: "user@example.com" }), false);
  assert.equal(canDeleteJob("user@example.com", false, { shared: false }), false);
  assert.equal(canDeleteJob("admin@example.com", true, { shared: true, ownerEmail: "Shared legacy data" }), true);
});

test("admins can toggle their own job statuses while other accounts and shared jobs stay read-only", () => {
  const script = getInlineApplicationScript();
  const ownershipSource = script.match(/function ownsAppliedJob\(job\) \{[\s\S]*?\n    \}/)?.[0];
  const permissionSource = script.match(/function canEditAppliedJob\(job\) \{[\s\S]*?\n    \}/)?.[0];

  assert.ok(permissionSource, "expected a status-edit permission helper");
  assert.match(script, /const canEditJob = canEditAppliedJob\(job\);/);
  assert.doesNotMatch(script, /const canEditJob = !currentUserIsAdmin/);
  const canEditJob = new Function(
    "currentUserEmail",
    "job",
    `${ownershipSource}\n${permissionSource}\nreturn canEditAppliedJob(job);`
  );

  assert.equal(canEditJob("admin@example.com", { shared: false, ownerEmail: "admin@example.com" }), true);
  assert.equal(canEditJob("admin@example.com", { shared: false, ownerEmail: "user@example.com" }), false);
  assert.equal(canEditJob("admin@example.com", { shared: true, ownerEmail: "Shared legacy data" }), false);
});

test("editable applied-job status badge is a green progressing button that toggles to rejected", async () => {
  const script = getInlineApplicationScript();
  const statusControlSource = script.match(/function createAppliedJobStatusControl\(job, canEditJob\) \{[\s\S]*?\n    \}/)?.[0];

  assert.ok(statusControlSource, "expected the applied-job status control helper");
  assert.match(script, /tdActions\.appendChild\(createAppliedJobStatusControl\(job, canEditJob\)\);/);
  assert.doesNotMatch(script, /btn-toggle-status/);
  const createStatusControl = (calls) => {
    const document = {
      createElement: (tagName) => ({
        tagName,
        attributes: {},
        listeners: {},
        setAttribute(name, value) { this.attributes[name] = value; },
        addEventListener(name, listener) { this.listeners[name] = listener; }
      })
    };
    const fetch = async (url, options) => {
      calls.push({ type: "fetch", url, options });
      return { ok: true };
    };
    const loadAppliedJobs = async () => calls.push({ type: "load" });
    const logger = { error: (message, error) => calls.push({ type: "error", message, error }) };
    const create = new Function("document", "fetch", "loadAppliedJobs", "console", `${statusControlSource}\nreturn createAppliedJobStatusControl;`);
    return create(document, fetch, loadAppliedJobs, logger);
  };

  const calls = [];
  const create = createStatusControl(calls);
  const job = { id: "job-1", jobTitle: "Engineer", company: "Acme" };
  const progressing = create(job, true);
  assert.equal(progressing.tagName, "button");
  assert.equal(progressing.className, "status-badge progressing");
  assert.equal(progressing.textContent, "Progressing");
  await progressing.listeners.click();
  assert.equal(calls[0].url, "/api/applied-jobs/job-1/status?status=REJECTED");
  assert.equal(calls[1].type, "load");

  const rejected = create({ ...job, status: "REJECTED" }, true);
  assert.equal(rejected.tagName, "button");
  assert.equal(rejected.className, "status-badge rejected");
  assert.equal(rejected.textContent, "Rejected");
  await rejected.listeners.click();
  assert.equal(calls[2].url, "/api/applied-jobs/job-1/status?status=PROGRESSING");

  const readOnly = create(job, false);
  assert.equal(readOnly.tagName, "span");
  assert.equal(readOnly.listeners.click, undefined);
});

test("applied-job status buttons keep a fixed width in the action column", () => {
  const htmlPath = path.resolve(__dirname, "../../main/resources/static/index.html");
  const html = readFileSync(htmlPath, "utf8");

  assert.match(html, /\.applied-jobs-table \.col-actions button\.status-badge\s*\{[^}]*width:\s*104px;[^}]*flex:\s*0 0 104px;/);
});

test("Delete All is available for owned and shared jobs, including in the admin grid", () => {
  const htmlPath = path.resolve(__dirname, "../../main/resources/static/index.html");
  const html = readFileSync(htmlPath, "utf8");
  const script = getInlineApplicationScript();
  const ownershipSource = script.match(/function ownsAppliedJob\(job\) \{[\s\S]*?\n    \}/)?.[0];
  const removableJobsSource = script.match(/function getRemovableAppliedJobs\(jobs\) \{[\s\S]*?\n    \}/)?.[0];

  assert.ok(removableJobsSource, "expected a scoped removable-jobs helper");
  const getRemovableJobs = new Function(
    "jobs",
    "currentUserEmail",
    `${ownershipSource}\n${removableJobsSource}\nreturn getRemovableAppliedJobs(jobs);`
  );
  const jobs = [
    { id: "owned", ownerEmail: "user@example.com", shared: false },
    { id: "other", ownerEmail: "other@example.com", shared: false },
    { id: "shared", ownerEmail: "Shared legacy data", shared: true }
  ];

  assert.deepEqual(getRemovableJobs(jobs, "user@example.com").map((job) => job.id), ["owned", "shared"]);
  assert.deepEqual(getRemovableJobs(jobs, "admin@example.com"), [
    { id: "shared", ownerEmail: "Shared legacy data", shared: true }
  ]);
  assert.match(script, /appliedJobsRemovableJobs = getRemovableAppliedJobs\(jobs\);/);
  assert.match(script, /appliedJobsDeleteAllButton\.addEventListener\("click"/);
  assert.match(script, /params\.append\("ids", id\)/);
  assert.match(html, /id="applied-jobs-export-all"[^>]*hidden>Export all PDF<\/button>\s*<button class="danger btn-clear-all" id="applied-jobs-delete-all" type="button" hidden>Delete All<\/button>/);
});

test("Delete page targets only deletable jobs from the displayed page", () => {
  const script = getInlineApplicationScript();
  const ownershipSource = script.match(/function ownsAppliedJob\(job\) \{[\s\S]*?\n    \}/)?.[0];
  const removableJobsSource = script.match(/function getRemovableAppliedJobs\(jobs\) \{[\s\S]*?\n    \}/)?.[0];

  assert.ok(removableJobsSource, "expected a scoped removable-jobs helper");
  const getRemovableJobs = new Function(
    "jobs",
    "currentUserEmail",
    `${ownershipSource}\n${removableJobsSource}\nreturn getRemovableAppliedJobs(jobs);`
  );
  const jobs = [
    { id: "owned-on-page-one", ownerEmail: "user@example.com", shared: false },
    { id: "shared-on-page-one", ownerEmail: "Shared legacy data", shared: true },
    { id: "other-owner-on-page-two", ownerEmail: "other@example.com", shared: false },
    { id: "shared-on-page-two", ownerEmail: "Shared legacy data", shared: true }
  ];
  const pageItems = getPage(jobs, 2, 2).items;

  assert.deepEqual(getRemovableJobs(pageItems, "user@example.com").map((job) => job.id), ["shared-on-page-two"]);
  assert.match(script, /const pageRemovableJobs = getRemovableAppliedJobs\(page\.items\);/);
  assert.match(script, /pendingClearAllJobIds = pageRemovableJobs\.map\(\(job\) => job\.id\);/);
  assert.match(script, /actionsHeaderControls\.appendChild\(exportPageBtn\);\s*actionsHeaderControls\.appendChild\(deletePageBtn\);/);
  assert.match(script, /deletePageBtn\.hidden = pageRemovableJobs\.length === 0;/);
});

test("applied-jobs keeps Export all and Delete All above the grid while page actions stay in the grid", () => {
  const htmlPath = path.resolve(__dirname, "../../main/resources/static/index.html");
  const html = readFileSync(htmlPath, "utf8");
  const script = getInlineApplicationScript();
  const urlBuilderSource = script.match(/function buildAppliedJobsPdfUrl\(currentPageOnly\) \{[\s\S]*?\n    \}/)?.[0];

  assert.match(html, /<button class="primary" id="applied-jobs-export-all" type="button" hidden>Export all PDF<\/button>\s*<button class="danger btn-clear-all" id="applied-jobs-delete-all" type="button" hidden>Delete All<\/button>/);
  assert.ok(html.indexOf('class="applied-jobs-grid-toolbar"') < html.indexOf('id="applied-jobs-table-wrap"'));
  assert.match(html, /\.applied-jobs-grid-toolbar \.btn-clear-all \{[^}]*width: 300px[^}]*font-size: 16px[^}]*padding: 11px 12px/);
  assert.match(script, /appliedJobsExportAllButton\.textContent = filtered \? "Export filtered PDF" : "Export all PDF";/);
  assert.match(script, /actionsHeaderControls\.appendChild\(exportPageBtn\);/);
  assert.doesNotMatch(script, /actionsHeaderControls\.appendChild\(clearAllBtn\);/);
  assert.doesNotMatch(script, /actionsHeaderControls\.appendChild\(exportAllBtn\);/);
  assert.match(script, /a\.download = currentPageOnly[\s\S]*applied-jobs-page\.pdf[\s\S]*applied-jobs-filtered\.pdf[\s\S]*applied-jobs-all\.pdf/);
  assert.ok(urlBuilderSource, "expected a shared applied-jobs PDF URL builder");

  const getUrl = (isAdmin, currentPageOnly, filtered = true) => {
    const appliedJobsActiveQueryParams = new URLSearchParams(filtered
      ? { search: "Acme", dateFrom: "2026-01-01", sortBy: "company", sortOrder: "asc" }
      : { sortBy: "company", sortOrder: "asc" });
    const appliedJobsCurrentPage = 3;
    const appliedJobsPageSize = 25;
    return new Function(
      "URLSearchParams",
      "currentUserIsAdmin",
      "appliedJobsActiveQueryParams",
      "appliedJobsCurrentPage",
      "appliedJobsPageSize",
      "currentPageOnly",
      `${urlBuilderSource}\nreturn buildAppliedJobsPdfUrl(currentPageOnly);`
    )(URLSearchParams, isAdmin, appliedJobsActiveQueryParams, appliedJobsCurrentPage, appliedJobsPageSize, currentPageOnly);
  };

  assert.equal(getUrl(false, false), "/api/applied-jobs/pdf?search=Acme&dateFrom=2026-01-01&sortBy=company&sortOrder=asc");
  assert.equal(getUrl(false, true), "/api/applied-jobs/pdf?search=Acme&dateFrom=2026-01-01&sortBy=company&sortOrder=asc&page=3&pageSize=25");
  assert.equal(getUrl(true, false), "/api/admin/applied-jobs/pdf?search=Acme&dateFrom=2026-01-01&sortBy=company&sortOrder=asc");
  assert.equal(getUrl(true, true), "/api/admin/applied-jobs/pdf?search=Acme&dateFrom=2026-01-01&sortBy=company&sortOrder=asc&page=3&pageSize=25");
  assert.equal(getUrl(false, false, false), "/api/applied-jobs/pdf?sortBy=company&sortOrder=asc");
  assert.equal(getUrl(true, false, false), "/api/admin/applied-jobs/pdf?sortBy=company&sortOrder=asc");
});