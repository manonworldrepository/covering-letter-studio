package com.mosta.coveringletter.security

import com.mosta.coveringletter.activity.UserActionLogBuffer
import com.mosta.coveringletter.settings.AllowedEmailsService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.config.web.server.ServerHttpSecurity
import org.springframework.security.core.Authentication
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.server.SecurityWebFilterChain
import org.springframework.security.config.web.server.SecurityWebFiltersOrder
import org.springframework.security.web.server.ServerAuthenticationEntryPoint
import org.springframework.security.web.server.WebFilterExchange
import org.springframework.security.web.server.authentication.ServerAuthenticationSuccessHandler
import org.springframework.security.web.server.authentication.ServerAuthenticationFailureHandler
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono
import org.springframework.security.core.context.SecurityContextImpl
import org.springframework.security.core.context.ReactiveSecurityContextHolder

@Configuration
class SecurityConfig(
    private val userActions: UserActionLogBuffer,
    private val jwtService: JwtService,
    private val jwtAuthenticationConverter: JwtAuthenticationConverter,
    private val allowedEmails: AllowedEmailsService
) {

    @Bean
    fun securityWebFilterChain(http: ServerHttpSecurity): SecurityWebFilterChain {
        http
            // Same-origin validation protects cookie-authenticated state-changing requests.
            .csrf { it.disable() }
            .exceptionHandling { exceptions ->
                exceptions.authenticationEntryPoint(ApiAuthenticationEntryPoint())
            }
            .authorizeExchange { auth ->
                auth.pathMatchers("/api/settings/allowed-emails").authenticated()
                auth.pathMatchers(
                    "/login",
                    "/error",
                    "/favicon.ico",
                    "/login/oauth2/code/*",
                    "/api/auth/refresh",
                    "/api/auth/logout",
                    "/api/session/heartbeat",
                    "/api/setup/status",
                    "/api/setup/allowed-emails"
                ).permitAll()
                auth.anyExchange().authenticated()
            }
            .httpBasic { it.disable() }
            .oauth2Login { oauth ->
                oauth.loginPage("/login")
                oauth.authenticationSuccessHandler(EmailCheckingSuccessHandler())
                oauth.authenticationFailureHandler(LoginFailureHandler())
            }
            .logout { logout ->
                logout.logoutUrl("/logout")
            }
            .addFilterAt(jwtAuthenticationFilter(), SecurityWebFiltersOrder.AUTHORIZATION)
            .addFilterAt(SameOriginRequestWebFilter(), SecurityWebFiltersOrder.CORS)
        return http.build()
    }

    @Bean
    fun jwtAuthenticationFilter(): JwtAuthenticationWebFilter {
        return JwtAuthenticationWebFilter(jwtAuthenticationConverter)
    }

    class ApiAuthenticationEntryPoint : ServerAuthenticationEntryPoint {
        override fun commence(exchange: ServerWebExchange, ex: AuthenticationException): Mono<Void> {
            val path = exchange.request.path.value()
            return if (path.startsWith("/api/")) {
                exchange.response.statusCode = HttpStatus.UNAUTHORIZED
                exchange.response.headers.contentType = MediaType.APPLICATION_JSON
                exchange.response.writeWith(
                    Mono.just(
                        exchange.response.bufferFactory().wrap(
                            """{"message":"Session expired. Please sign in again."}""".toByteArray()
                        )
                    )
                )
            } else {
                exchange.response.statusCode = HttpStatus.FOUND
                exchange.response.headers.setLocation(java.net.URI.create("/login"))
                exchange.response.setComplete()
            }
        }
    }

    inner class EmailCheckingSuccessHandler : ServerAuthenticationSuccessHandler {
        override fun onAuthenticationSuccess(exchange: WebFilterExchange, authentication: Authentication): Mono<Void> {
            val name = authentication.name.trim().lowercase()
            return if (allowedEmails.allows(name)) {
                userActions.record("Signed in with Google: $name", name)
                // Keep JWTs out of URLs, where browser history and request logs could expose them.
                val accessToken = jwtService.generateAccessToken(name)
                val refreshToken = jwtService.generateRefreshToken(name)
                val response = exchange.exchange.response
                val secure = JwtAuthenticationCookies.isSecureRequest(exchange.exchange)
                response.cookies.add(
                    JwtAuthenticationConverter.ACCESS_TOKEN_COOKIE,
                    JwtAuthenticationCookies.accessToken(accessToken, secure)
                )
                response.cookies.add(
                    JwtAuthenticationConverter.REFRESH_TOKEN_COOKIE,
                    JwtAuthenticationCookies.refreshToken(refreshToken, secure)
                )
                response.headers.set("Cache-Control", "no-store")
                response.headers.set("Referrer-Policy", "no-referrer")
                response.statusCode = HttpStatus.FOUND
                response.headers.setLocation(java.net.URI.create("/"))
                response.setComplete()
            } else {
                exchange.exchange.response.statusCode = HttpStatus.FOUND
                exchange.exchange.response.headers.setLocation(java.net.URI.create("/login?error=access_denied"))
                exchange.exchange.response.setComplete()
            }
        }
    }

    class LoginFailureHandler : ServerAuthenticationFailureHandler {
        override fun onAuthenticationFailure(exchange: WebFilterExchange, exception: AuthenticationException): Mono<Void> {
            exchange.exchange.response.statusCode = HttpStatus.FOUND
            exchange.exchange.response.headers.setLocation(java.net.URI.create("/login?error=authentication_failed"))
            return exchange.exchange.response.setComplete()
        }
    }
}


class JwtAuthenticationWebFilter(
    private val authenticationConverter: JwtAuthenticationConverter
) : org.springframework.web.server.WebFilter {
    override fun filter(exchange: ServerWebExchange, chain: org.springframework.web.server.WebFilterChain): Mono<Void> {
        // Skip JWT validation for token refresh endpoint - it handles its own validation
        val path = exchange.request.path.value()
        if (path == "/api/auth/refresh") {
            return chain.filter(exchange)
        }
        // Authenticate and propagate security context via ReactiveSecurityContextHolder
        // Use materialize() to ensure authentication is resolved BEFORE downstream filters run
        // This prevents the race condition where switchIfEmpty would start chain.filter()
        // in parallel with authentication, causing AuthorizationWebFilter to reject the request
        // before the security context is set.
        return authenticationConverter.convert(exchange)
            .materialize()
            .flatMap { signal ->
                val downstream = chain.filter(exchange)
                if (signal.hasValue()) {
                    val authentication = signal.get() ?: return@flatMap downstream
                    downstream.contextWrite(
                        ReactiveSecurityContextHolder.withSecurityContext(
                            Mono.just(SecurityContextImpl(authentication))
                        )
                    )
                } else {
                    downstream
                }
            }
    }
}
