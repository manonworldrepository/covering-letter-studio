(function (root, factory) {
  const api = factory();
  if (typeof module === "object" && module.exports) module.exports = api;
  if (root) root.AppApi = api;
})(typeof globalThis !== "undefined" ? globalThis : this, function () {
  async function responseError(response, fallback) {
    const text = await response.text();
    if (!text.trim()) return `${fallback} (HTTP ${response.status}).`;
    try {
      const body = JSON.parse(text);
      return body.message || body.detail || body.title || body.error?.message || `${fallback} (HTTP ${response.status}).`;
    } catch {
      return text.trim().slice(0, 500);
    }
  }

  function createApiClient({ fetchImpl }) {
    async function requestJson(url, options = {}) {
      const response = await fetchImpl(url, { cache: "no-store", credentials: "same-origin", ...options });
      if (!response.ok) {
        const error = new Error(await responseError(response, "Request failed."));
        error.status = response.status;
        throw error;
      }
      return response.json();
    }

    return { requestJson };
  }

  return { createApiClient, responseError };
});