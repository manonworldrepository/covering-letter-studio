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

        return response.then(
            Mono.defer {
                recordAccessTokenCheck(token, exchange.response.statusCode == HttpStatus.OK)
            }
        )
    }

    @Around("execution(* com.mosta.coveringletter.api.controller.UserController.refreshTokens(..))")
    fun logTokenRefresh(joinPoint: ProceedingJoinPoint): Any? {
        val result = joinPoint.proceed()
        val response = result as? Mono<*> ?: return result
        val exchange = joinPoint.args.firstOrNull() as? ServerWebExchange ?: return response
        val token = tokenFrom(exchange, JwtAuthenticationConverter.REFRESH_TOKEN_COOKIE)
        val account = token?.let(::recordRefreshStarted)?.cache()

        val refreshStarted = account?.then() ?: Mono.empty()
        val refreshCompleted = response.then(
            Mono.defer {
                if (exchange.response.statusCode == HttpStatus.OK) {
                    account
                        ?.doOnNext(::recordRefreshSucceeded)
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

    internal fun recordAccessTokenCheck(token: String, successfulResponse: Boolean): Mono<Void> =
        jwtService.inspectAccessToken(token)
            .filter { allowedEmails.allows(it.email) }
            .doOnNext { status ->
                logs.record("Checking current token", status.email)
                if (!status.expired && successfulResponse) {
                    logs.record("Reusing current token", status.email)
                }
            }
            .then()

    internal fun recordRefreshStarted(token: String): Mono<String> =
        accountForRefreshToken(token)
            .doOnNext { logs.record("Token expired, refreshing token", it) }

    internal fun recordRefreshSucceeded(email: String) {
        logs.record("Token refreshed successfully", email)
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
}