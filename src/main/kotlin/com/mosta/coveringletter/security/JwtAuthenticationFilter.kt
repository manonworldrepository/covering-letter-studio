package com.mosta.coveringletter.security

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.Authentication
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import com.mosta.coveringletter.settings.AllowedEmailsService
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono

@Component
class JwtAuthenticationConverter(
	private val jwtService: JwtService,
	private val allowedEmails: AllowedEmailsService
) {

    companion object {
        const val ACCESS_TOKEN_COOKIE = "access_token"
        const val REFRESH_TOKEN_COOKIE = "refresh_token"
    }

    fun convert(exchange: ServerWebExchange): Mono<Authentication> {
        val authHeader = exchange.request.headers.getFirst("Authorization")
        val tokenFromHeader = if (authHeader != null && authHeader.startsWith("Bearer ")) {
            authHeader.substring(7)
        } else {
            null
        }
        if (tokenFromHeader != null) return accessAuthentication(tokenFromHeader)

        val accessToken = exchange.request.cookies[ACCESS_TOKEN_COOKIE]?.firstOrNull()?.value
        val accessAuthentication = accessToken?.let(::accessAuthentication) ?: Mono.empty()
        if (!isHtmlNavigation(exchange)) return accessAuthentication

        return accessAuthentication.switchIfEmpty(refreshAuthentication(exchange))
    }

    private fun accessAuthentication(token: String): Mono<Authentication> = jwtService.validateAccessToken(token)
            .filter(allowedEmails::allows)
            .map { email ->
                // Must include authorities to be considered "authenticated" by Spring Security
                UsernamePasswordAuthenticationToken(email, null, listOf(SimpleGrantedAuthority("ROLE_USER")))
            }

    private fun refreshAuthentication(exchange: ServerWebExchange): Mono<Authentication> {
        val refreshToken = exchange.request.cookies[REFRESH_TOKEN_COOKIE]?.firstOrNull()?.value ?: return Mono.empty()
        return jwtService.validateRefreshToken(refreshToken)
            .filter(allowedEmails::allows)
            .map { email ->
                val secure = JwtAuthenticationCookies.isSecureRequest(exchange)
                exchange.response.cookies.add(
                    ACCESS_TOKEN_COOKIE,
                    JwtAuthenticationCookies.accessToken(jwtService.generateAccessToken(email), secure)
                )
                exchange.response.cookies.add(
                    REFRESH_TOKEN_COOKIE,
                    JwtAuthenticationCookies.refreshToken(jwtService.generateRefreshToken(email), secure)
                )
                exchange.response.headers.setCacheControl("no-store")
                UsernamePasswordAuthenticationToken(email, null, listOf(SimpleGrantedAuthority("ROLE_USER")))
            }
    }

    private fun isHtmlNavigation(exchange: ServerWebExchange): Boolean =
        exchange.request.method == HttpMethod.GET &&
            !exchange.request.path.value().startsWith("/api/") &&
            exchange.request.headers.getAccept().any { MediaType.TEXT_HTML.isCompatibleWith(it) }
}
