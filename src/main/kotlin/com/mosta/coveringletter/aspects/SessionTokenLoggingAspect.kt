package com.mosta.coveringletter.aspects

import com.mosta.coveringletter.activity.UserActionLogBuffer
import com.mosta.coveringletter.security.JwtAuthenticationConverter
import com.mosta.coveringletter.security.JwtService
import com.mosta.coveringletter.settings.AllowedEmailsService
import org.aspectj.lang.ProceedingJoinPoint
import org.aspectj.lang.annotation.Around
import org.aspectj.lang.annotation.Aspect
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono

@Aspect
@Component
class SessionTokenLoggingAspect(
    private val logs: UserActionLogBuffer,
    private val jwtService: JwtService,
    private val allowedEmails: AllowedEmailsService
) {

    @Around("execution(* com.mosta.coveringletter.api.controller.UserController.heartbeat(..))")
    fun logTokenCheck(joinPoint: ProceedingJoinPoint): Any? {
        val result = joinPoint.proceed()
        val response = result as? Mono<*> ?: return result
        val exchange = joinPoint.args.firstOrNull() as? ServerWebExchange ?: return response
        val token = tokenFrom(exchange, JwtAuthenticationConverter.ACCESS_TOKEN_COOKIE)
            ?: return response
        val sessionId = sessionIdFrom(exchange)

        return response.then(
            Mono.defer {
                recordAccessTokenCheck(token, exchange.response.statusCode == HttpStatus.OK, sessionId)
            }
        )
    }

    @Around("execution(* com.mosta.coveringletter.api.controller.UserController.refreshTokens(..))")
    fun logTokenRefresh(joinPoint: ProceedingJoinPoint): Any? {
        val result = joinPoint.proceed()
        val response = result as? Mono<*> ?: return result
        val exchange = joinPoint.args.firstOrNull() as? ServerWebExchange ?: return response
        val token = tokenFrom(exchange, JwtAuthenticationConverter.REFRESH_TOKEN_COOKIE)
        val sessionId = sessionIdFrom(exchange)
        val account = token?.let { recordRefreshStarted(it, sessionId) }?.cache()

        val refreshStarted = account?.then() ?: Mono.empty()
        val refreshCompleted = response.then(
            Mono.defer {
                if (exchange.response.statusCode == HttpStatus.OK) {
                    account
                        ?.doOnNext { recordRefreshSucceeded(it, sessionId) }
                        ?.then()
                        ?: Mono.empty()
                } else {
                    logs.record("Token refresh failed: refresh token expired")
                    Mono.empty()
                }
            }
        )

        return refreshStarted.then(refreshCompleted)
    }

    internal fun recordAccessTokenCheck(
        token: String,
        successfulResponse: Boolean,
        sessionId: String? = null
    ): Mono<Void> =
        jwtService.inspectAccessToken(token)
            .filter { allowedEmails.allows(it.email) }
            .doOnNext { status ->
                logs.record("Checking current token${sessionSuffix(sessionId)}", status.email)
                if (!status.expired && successfulResponse) {
                    logs.record("Reusing current token${sessionSuffix(sessionId)}", status.email)
                }
            }
            .then()

    internal fun recordRefreshStarted(token: String, sessionId: String? = null): Mono<String> =
        accountForRefreshToken(token)
            .doOnNext { logs.record("Token expired, refreshing token${sessionSuffix(sessionId)}", it) }

    internal fun recordRefreshSucceeded(email: String, sessionId: String? = null) {
        logs.record("Token refreshed successfully${sessionSuffix(sessionId)}", email)
    }

    private fun accountForRefreshToken(token: String): Mono<String> =
        jwtService.validateRefreshToken(token)
            .filter(allowedEmails::allows)
            .cache()

    private fun tokenFrom(exchange: ServerWebExchange, cookieName: String): String? {
        val authHeader = exchange.request.headers.getFirst("Authorization")
        if (authHeader?.startsWith("Bearer ") == true) return authHeader.substring(7)
        return exchange.request.cookies[cookieName]?.firstOrNull()?.value
    }

    private fun sessionIdFrom(exchange: ServerWebExchange): String? =
        exchange.request.headers.getFirst(CLIENT_SESSION_ID_HEADER)
            ?.takeIf(SESSION_ID_PATTERN::matches)

    private fun sessionSuffix(sessionId: String?): String =
        sessionId?.takeIf(SESSION_ID_PATTERN::matches)?.let { " (session ${it.take(8)})" }.orEmpty()

    private companion object {
        const val CLIENT_SESSION_ID_HEADER = "X-Client-Session-Id"
        val SESSION_ID_PATTERN = Regex("[a-zA-Z0-9_-]{8,64}")
    }
}