package com.mosta.coveringletter.security

import org.springframework.http.ResponseCookie
import org.springframework.web.server.ServerWebExchange

object JwtAuthenticationCookies {
    fun accessToken(token: String, secure: Boolean): ResponseCookie = create(
        JwtAuthenticationConverter.ACCESS_TOKEN_COOKIE,
        token,
        secure,
        900
    )

    fun refreshToken(token: String, secure: Boolean): ResponseCookie = create(
        JwtAuthenticationConverter.REFRESH_TOKEN_COOKIE,
        token,
        secure,
        604800
    )

    fun clear(name: String, secure: Boolean): ResponseCookie = ResponseCookie.from(name, "")
        .httpOnly(true)
        .secure(secure)
        .sameSite("Lax")
        .path("/")
        .maxAge(0)
        .build()

    fun isSecureRequest(exchange: ServerWebExchange): Boolean =
        exchange.request.uri.scheme.equals("https", ignoreCase = true)

    private fun create(name: String, token: String, secure: Boolean, maxAgeSeconds: Long): ResponseCookie =
        ResponseCookie.from(name, token)
            .httpOnly(true)
            .secure(secure)
            .sameSite("Lax")
            .path("/")
            .maxAge(maxAgeSeconds)
            .build()
}