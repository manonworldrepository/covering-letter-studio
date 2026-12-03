(function (root, factory) {
  const api = factory();
  if (typeof module === "object" && module.exports) module.exports = api;
  if (root) root.SessionAuth = api;
})(typeof globalThis !== "undefined" ? globalThis : this, function () {
  const LEGACY_STORAGE_KEY = "cover-letter-studio.auth-tokens";
  const SESSION_ID_STORAGE_KEY = "cover-letter-studio.session-id";

  function createSessionAuth({ fetchImpl, storage, location, replaceUrl, logger = console, onRefreshState = () => {} }) {
    let refreshPromise = null;

    let clientSessionId = null;

    function setRefreshState(isRefreshing) {
      try {
        onRefreshState(isRefreshing);
      } catch (error) {
        logger.log("[Session] Refresh UI update failed:", error);
      }
    }

    function createClientSessionId() {
      if (typeof globalThis.crypto?.randomUUID === "function") {
        return globalThis.crypto.randomUUID();
      }
      return "session-" + Date.now().toString(36) + "-" + Math.random().toString(36).slice(2, 12);
    }

    function saveSessionId() {
      try {
        storage?.setItem(SESSION_ID_STORAGE_KEY, clientSessionId);
      } catch {
        // Keep the in-memory session ID if browser storage is unavailable.
      }
    }

    function clearTokens() {
      try {
        storage?.removeItem(LEGACY_STORAGE_KEY);
        storage?.removeItem(SESSION_ID_STORAGE_KEY);
      } catch {
        // Continue logout even if browser storage is unavailable.
      }
      clientSessionId = createClientSessionId();
      saveSessionId();
    }

    try {
      const savedSessionId = storage?.getItem(SESSION_ID_STORAGE_KEY);
      if (typeof savedSessionId === "string" && /^[a-zA-Z0-9_-]{8,64}$/.test(savedSessionId)) {
        clientSessionId = savedSessionId;
      }
      const legacyTokens = JSON.parse(storage?.getItem(LEGACY_STORAGE_KEY) || "null");
      if (!clientSessionId && typeof legacyTokens?.sessionId === "string" && /^[a-zA-Z0-9_-]{8,64}$/.test(legacyTokens.sessionId)) {
        clientSessionId = legacyTokens.sessionId;
      }
      storage?.removeItem(LEGACY_STORAGE_KEY);
    } catch {
      clearTokens();
    }

    clientSessionId ||= createClientSessionId();
    saveSessionId();

    const urlParams = new URLSearchParams(location?.search || "");
    if (urlParams.has("access_token") || urlParams.has("refresh_token")) {
      replaceUrl?.(location.pathname);
    }

    function withSession(args) {
      const [input, init = {}] = args;
      const isRequest = typeof Request !== "undefined" && input instanceof Request;
      const headers = new Headers(isRequest ? input.headers : init.headers || {});
      headers.set("X-Client-Session-Id", clientSessionId);
      const requestInit = { ...init, credentials: init.credentials || "same-origin", headers };
      if (isRequest) {
        return [new Request(input.clone(), requestInit)];
      }
      return [input, requestInit];
    }

    async function attemptRefresh() {
      if (refreshPromise) return refreshPromise;
      setRefreshState(true);
      refreshPromise = (async () => {
        try {
          const headers = new Headers({ "X-Client-Session-Id": clientSessionId });
          const refreshResponse = await fetchImpl("/api/auth/refresh", {
            method: "POST",
            cache: "no-store",
            credentials: "same-origin",
            headers
          });
          if (!refreshResponse.ok) {
            logger.log("[Session] Silent refresh failed (" + refreshResponse.status + "), redirecting to login");
            clearTokens();
            location.href = "/login.html?error=session_expired&refresh=true";
            return false;
          }

          logger.log("[Session] Silent token refresh succeeded");
          return true;
        } catch (error) {
          logger.log("[Session] Silent refresh error:", error);
          clearTokens();
          location.href = "/login.html?error=session_expired&refresh=true";
          return false;
        } finally {
          setRefreshState(false);
        }
      })();

      try {
        return await refreshPromise;
      } finally {
        refreshPromise = null;
      }
    }

    async function fetchWithAuth(...args) {
      const input = args[0];
      const url = typeof Request !== "undefined" && input instanceof Request ? input.url : input.toString();
      const isRefreshRequest = url.includes("/api/auth/refresh");
      const isHeartbeatRequest = url.includes("/api/session/heartbeat");
      const fetchArgs = withSession(args);
      const response = await fetchImpl(...fetchArgs);

      if (response.status !== 401 || isRefreshRequest) {
        return response;
      }

      if (!isHeartbeatRequest) {
        const headers = new Headers({ "X-Client-Session-Id": clientSessionId });
        const heartbeat = await fetchImpl("/api/session/heartbeat", {
          cache: "no-store",
          credentials: "same-origin",
          headers
        });
        if (heartbeat.ok) {
          return fetchImpl(...withSession(args));
        }
      }

      if (!(await attemptRefresh())) return response;
      return fetchImpl(...withSession(args));
    }

    return { clearTokens, fetchWithAuth };
  }

  return { createSessionAuth };
});