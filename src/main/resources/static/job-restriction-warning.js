(function (root) {
  function fromResponse(response) {
    const assessment = response && response.eligibilityAssessment;
    if (!assessment || typeof assessment !== "object") {
      return { locationRequired: false, sponsorshipUnavailable: false, assessmentComplete: false };
    }
    return {
      locationRequired: assessment.locationRequired === true,
      sponsorshipUnavailable: assessment.sponsorshipUnavailable === true,
      assessmentComplete: typeof assessment.locationRequired === "boolean" &&
        typeof assessment.sponsorshipUnavailable === "boolean"
    };
  }

  const api = { fromResponse };
  if (typeof module !== "undefined" && module.exports) module.exports = api;
  if (root) root.JobRestrictionWarning = api;
})(typeof window !== "undefined" ? window : globalThis);