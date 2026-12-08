(function (root, factory) {
  const api = factory();
  if (typeof module === "object" && module.exports) module.exports = api;
  if (root) root.AppliedJobsUi = api;
})(typeof globalThis !== "undefined" ? globalThis : this, function () {
  function formatDate(value) {
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) return "";
    const day = String(date.getDate()).padStart(2, "0");
    const month = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"][date.getMonth()];
    return `${day}.${month}`;
  }

  function ownsJob(job, currentUserEmail) {
    const ownerEmail = typeof job.ownerEmail === "string" ? job.ownerEmail.trim().toLowerCase() : "";
    return ownerEmail !== "" && ownerEmail === currentUserEmail.trim().toLowerCase();
  }

  function canEditJob(job, currentUserEmail) {
    return !job.shared && ownsJob(job, currentUserEmail);
  }

  function getRemovableJobs(jobs, currentUserEmail) {
    return jobs.filter((job) => job.shared || ownsJob(job, currentUserEmail));
  }

  function getNextPage(currentPage, requestedPage, pageCount) {
    if (requestedPage < 1 || requestedPage > pageCount || requestedPage === currentPage) return null;
    return requestedPage;
  }

  function scrollToPageEnd(windowObject, documentObject) {
    windowObject.scrollTo({ top: documentObject.documentElement.scrollHeight, behavior: "smooth" });
  }

  function getColumnTitles(isAdmin) {
    return isAdmin
      ? ["Job Title", "Company", "User", "Date"]
      : ["Job Title", "Company", "Date"];
  }

  return { canEditJob, formatDate, getColumnTitles, getNextPage, getRemovableJobs, ownsJob, scrollToPageEnd };
});