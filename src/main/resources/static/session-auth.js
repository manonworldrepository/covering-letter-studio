(function (root, factory) {
  const api = factory();
  if (typeof module === "object" && module.exports) module.exports = api;
  if (root) root.SessionAuth = api;
})(typeof globalThis !== "undefined" ? globalThis : this, function () {
  const STORAGE_KEY = "cover-letter-studio.auth-tokens";

  function createSessionAuth({ fetchImpl, storage, location, replaceUrl, logger = console, onRefreshState = () => {} }) {
    let jwtAccessToken = null;
    let jwtRefreshToken = null;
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

    function sessionHeaders(headers = new Headers()) {
      const requestHeaders = new Headers(headers);
      requestHeaders.set("X-Client-Session-Id", clientSessionId);
      return requestHeaders;
    }

    function storeTokens(accessToken, refreshToken) {
      jwtAccessToken = accessToken;
      jwtRefreshToken = refreshToken;
      try {
        storage?.setItem(STORAGE_KEY, JSON.stringify({ accessToken, refreshToken, sessionId: clientSessionId }));
      } catch {
        // Keep the in-memory tokens if browser storage is unavailable.
      }
    }

    function clearTokens() {
      jwtAccessToken = null;
      jwtRefreshToken = null;
      try {
        storage?.removeItem(STORAGE_KEY);
      } catch {
        // Continue logout even if browser storage is unavailable.
      }
    }

    try {
      const savedTokens = JSON.parse(storage?.getItem(STORAGE_KEY) || "null");
      if (savedTokens?.accessToken && savedTokens?.refreshToken) {
        jwtAccessToken = savedTokens.accessToken;
        jwtRefreshToken = savedTokens.refreshToken;
        if (typeof savedTokens.sessionId === "string" && /^[a-zA-Z0-9_-]{8,64}$/.test(savedTokens.sessionId)) {
          clientSessionId = savedTokens.sessionId;
        }
      }
    } catch {
      clearTokens();
    }

    clientSessionId ||= createClientSessionId();

    const urlParams = new URLSearchParams(location?.search || "");
    const accessTokenFromUrl = urlParams.get("access_token");
    const refreshTokenFromUrl = urlParams.get("refresh_token");
    if (accessTokenFromUrl && refreshTokenFromUrl) {
      clientSessionId = createClientSessionId();
      storeTokens(accessTokenFromUrl, refreshTokenFromUrl);
      replaceUrl?.(location.pathname);
    }

    function withAuthorization(args, token) {
      const [input, init = {}] = args;
      const isRequest = typeof Request !== "undefined" && input instanceof Request;
      const headers = new Headers(isRequest ? input.headers : init.headers || {});
      headers.set("Authorization", "Bearer " + token);
      headers.set("X-Client-Session-Id", clientSessionId);
      if (isRequest) {
        return [new Request(input.clone(), { ...init, headers })];
      }
      return [input, { ...init, headers }];
    }

    async function attemptRefresh() {
      if (refreshPromise) return refreshPromise;
      setRefreshState(true);
      refreshPromise = (async () => {
        try {
          const headers = sessionHeaders();
          if (jwtRefreshToken) headers.set("Authorization", "Bearer " + jwtRefreshToken);
          const refreshResponse = await fetchImpl("/api/auth/refresh", { method: "POST", headers });
          if (!refreshResponse.ok) {
            logger.log("[Session] Silent refresh failed (" + refreshResponse.status + "), redirecting to login");
            clearTokens();
            location.href = "/login.html?error=session_expired&refresh=true";
            return false;
          }

          const data = await refreshResponse.json();
          if (!data.access_token || !data.refresh_token) {
            throw new Error("Refresh response did not contain both tokens.");
          }
          storeTokens(data.access_token, data.refresh_token);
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
      const authToken = isRefreshRequest ? jwtRefreshToken : jwtAccessToken;
      const fetchArgs = authToken ? withAuthorization(args, authToken) : args;
      const response = await fetchImpl(...fetchArgs);

      if (response.status !== 401 || isRefreshRequest) {
        return response;
      }

      if (!isHeartbeatRequest) {
        const headers = sessionHeaders();
        if (jwtAccessToken) headers.set("Authorization", "Bearer " + jwtAccessToken);
        const heartbeat = await fetchImpl("/api/session/heartbeat", {
          cache: "no-store",
          credentials: "same-origin",
          headers
        });
        if (heartbeat.ok) {
          return fetchImpl(...withAuthorization(args, jwtAccessToken));
        }
      }

      if (!(await attemptRefresh())) return response;
      return fetchImpl(...withAuthorization(args, jwtAccessToken));
    }

    return { clearTokens, fetchWithAuth };
  }

  return { createSessionAuth };
});