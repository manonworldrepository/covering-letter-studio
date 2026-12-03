package com.mosta.coveringletter.api.controller

import com.mosta.coveringletter.activity.UserActionLogBuffer
import com.mosta.coveringletter.api.response.UserInfoResponse
import com.mosta.coveringletter.security.JwtAuthenticationCookies
import com.mosta.coveringletter.security.JwtAuthenticationConverter
import com.mosta.coveringletter.security.JwtService
import com.mosta.coveringletter.settings.AllowedEmailsService
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseCookie
import org.springframework.security.core.context.SecurityContext
import org.springframework.security.oauth2.core.user.OAuth2User
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono
import java.security.Principal

@RestController
class UserController(
    private val jwtService: JwtService,
    private val userActions: UserActionLogBuffer,
    private val allowedEmails: AllowedEmailsService
) {
    @GetMapping("/api/user/me")
    fun getCurrentUser(securityContext: Mono<SecurityContext>): Mono<UserInfoResponse> =
        securityContext.flatMap { ctx ->
            val auth = ctx.authentication ?: throw org.springframework.security.access.AccessDeniedException("Not authenticated")
            val email = auth.name
            val name = if (auth.principal is OAuth2User) {
                val user = auth.principal as OAuth2User
                user.getAttribute("name") ?: user.getAttribute("given_name") ?: email
            } else {
                email
            }
            Mono.just(UserInfoResponse(email = email, name = name, isAdmin = allowedEmails.isAdmin(email)))
        }

    @GetMapping("/api/session/heartbeat")
    fun heartbeat(exchange: ServerWebExchange): Mono<Void> {
        // Read token directly from cookie/header without relying on SecurityContext
        // This endpoint is permitAll() so SecurityContext may not be populated
        val authHeader = exchange.request.headers.getFirst("Authorization")
        val tokenFromHeader = if (authHeader != null && authHeader.startsWith("Bearer ")) {
            authHeader.substring(7)
        } else {
            null
        }
        val token = tokenFromHeader
            ?: exchange.request.cookies[JwtAuthenticationConverter.ACCESS_TOKEN_COOKIE]?.firstOrNull()?.value
            ?: return unauthorizedHeartbeat(exchange)

        return jwtService.validateAccessToken(token)
            .filter(allowedEmails::allows)
            .flatMap { _ ->
                okHeartbeat(exchange)
            }
            .switchIfEmpty(unauthorizedHeartbeat(exchange))
    }

    private fun okHeartbeat(exchange: ServerWebExchange): Mono<Void> {
        val response = exchange.response
        response.statusCode = HttpStatus.OK
        response.headers.contentType = MediaType.APPLICATION_JSON
        return response.writeWith(
            Mono.just(
                response.bufferFactory().wrap("""{"status":"ok"}""".toByteArray())
            )
        )
    }

    private fun unauthorizedHeartbeat(exchange: ServerWebExchange): Mono<Void> {
        val response = exchange.response
        response.statusCode = HttpStatus.UNAUTHORIZED
        response.headers.contentType = MediaType.APPLICATION_JSON
        return response.writeWith(
            Mono.just(
                response.bufferFactory().wrap("""{"status":"unauthorized"}""".toByteArray())
            )
        )
    }

    @PostMapping("/api/auth/refresh")
    fun refreshTokens(exchange: ServerWebExchange): Mono<Void> {
        // Try Authorization header first, then fall back to cookie
        val authHeader = exchange.request.headers.getFirst("Authorization")
        val refreshTokenFromHeader = if (authHeader != null && authHeader.startsWith("Bearer ")) {
            authHeader.substring(7)
        } else {
            null
        }
        val refreshToken = refreshTokenFromHeader
            ?: exchange.request.cookies[JwtAuthenticationConverter.REFRESH_TOKEN_COOKIE]?.firstOrNull()?.value
            ?: return unauthorizedResponse(exchange)

        return jwtService.validateRefreshToken(refreshToken)
            .filter(allowedEmails::allows)
            .map { email -> email to jwtService.generateRefreshToken(email) }
            .flatMap { (email, newRefreshToken) ->
                val newAccessToken = jwtService.generateAccessToken(email)
                val response = exchange.response
                val secure = JwtAuthenticationCookies.isSecureRequest(exchange)
                response.cookies.add(
                    JwtAuthenticationConverter.ACCESS_TOKEN_COOKIE,
                    JwtAuthenticationCookies.accessToken(newAccessToken, secure)
                )
                response.cookies.add(
                    JwtAuthenticationConverter.REFRESH_TOKEN_COOKIE,
                    JwtAuthenticationCookies.refreshToken(newRefreshToken, secure)
                )
                response.statusCode = HttpStatus.OK
                response.headers.contentType = MediaType.APPLICATION_JSON
                response.headers.setCacheControl("no-store")
                response.writeWith(
                    Mono.just(
                        response.bufferFactory().wrap(
                            """{"status":"refreshed"}""".toByteArray()
                        )
                    )
                ).thenReturn(Unit)
            }
            .switchIfEmpty(Mono.defer {
                unauthorizedResponse(exchange).thenReturn(Unit)
            })
            .then()
    }

    @PostMapping("/api/auth/logout")
    fun logout(exchange: ServerWebExchange): Mono<Void> {
        val response = exchange.response
        val secure = JwtAuthenticationCookies.isSecureRequest(exchange)
        val clearAccess = JwtAuthenticationCookies.clear(JwtAuthenticationConverter.ACCESS_TOKEN_COOKIE, secure)
        val clearRefresh = JwtAuthenticationCookies.clear(JwtAuthenticationConverter.REFRESH_TOKEN_COOKIE, secure)
        // Also clear the Spring Security session cookie
        val clearSession = ResponseCookie.from("SESSION", "")
            .httpOnly(true).secure(secure).sameSite("Lax").path("/").maxAge(0).build()
        response.cookies.put(JwtAuthenticationConverter.ACCESS_TOKEN_COOKIE, listOf(clearAccess))
        response.cookies.put(JwtAuthenticationConverter.REFRESH_TOKEN_COOKIE, listOf(clearRefresh))
        response.cookies.put("SESSION", listOf(clearSession))
        response.statusCode = HttpStatus.OK
        response.headers.contentType = MediaType.APPLICATION_JSON
        return exchange.getPrincipal<Principal>()
            .doOnNext { userActions.clear(it.name) }
            .then(
                response.writeWith(
                    Mono.just(
                        response.bufferFactory().wrap(
                            """{"status":"logged_out"}""".toByteArray()
                        )
                    )
                )
            )
    }

    private fun unauthorizedResponse(exchange: ServerWebExchange): Mono<Void> {
        val response = exchange.response
        val secure = JwtAuthenticationCookies.isSecureRequest(exchange)
        response.cookies.put(
            JwtAuthenticationConverter.ACCESS_TOKEN_COOKIE,
            listOf(JwtAuthenticationCookies.clear(JwtAuthenticationConverter.ACCESS_TOKEN_COOKIE, secure))
        )
        response.cookies.put(
            JwtAuthenticationConverter.REFRESH_TOKEN_COOKIE,
            listOf(JwtAuthenticationCookies.clear(JwtAuthenticationConverter.REFRESH_TOKEN_COOKIE, secure))
        )
        response.statusCode = HttpStatus.UNAUTHORIZED
        response.headers.contentType = MediaType.APPLICATION_JSON
        response.headers.setCacheControl("no-store")
        return response.writeWith(
            Mono.just(
                response.bufferFactory().wrap(
                    """{"message":"Refresh token expired. Please sign in again."}""".toByteArray()
                )
            )
        )
    }
}

