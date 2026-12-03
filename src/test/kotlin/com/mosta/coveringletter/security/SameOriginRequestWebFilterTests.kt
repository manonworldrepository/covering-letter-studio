package com.mosta.coveringletter.security

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.web.server.MockServerWebExchange
import org.springframework.http.HttpCookie
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono
import java.util.concurrent.atomic.AtomicInteger

class SameOriginRequestWebFilterTests {
    private val filter = SameOriginRequestWebFilter()

    @Test
    fun `allows same-origin state-changing requests`() {
        val exchange = MockServerWebExchange.from(
            MockServerHttpRequest.post("https://app.example/api/applied-jobs")
                .header("Origin", "https://app.example")
                .build()
        )
        val invocations = AtomicInteger()

        filter.filter(exchange, WebFilterChain {
            invocations.incrementAndGet()
            Mono.empty()
        }).block()

        assertEquals(1, invocations.get())
    }

    @Test
    fun `rejects cross-origin state-changing requests`() {
        val exchange = MockServerWebExchange.from(
            MockServerHttpRequest.patch("https://app.example/api/applied-jobs/1")
                .header("Origin", "https://attacker.example")
                .build()
        )
        val invocations = AtomicInteger()

        filter.filter(exchange, WebFilterChain {
            invocations.incrementAndGet()
            Mono.empty()
        }).block()

        assertEquals(HttpStatus.FORBIDDEN, exchange.response.statusCode)
        assertEquals(0, invocations.get())
    }

    @Test
    fun `checks referer when origin header is missing`() {
        val exchange = MockServerWebExchange.from(
            MockServerHttpRequest.delete("https://app.example/api/applied-jobs/1")
                .header("Referer", "https://attacker.example/page")
                .build()
        )

        filter.filter(exchange, WebFilterChain { Mono.empty() }).block()

        assertEquals(HttpStatus.FORBIDDEN, exchange.response.statusCode)
    }

    @Test
    fun `rejects state-changing requests with JWT cookies and no origin metadata`() {
        val exchange = MockServerWebExchange.from(
            MockServerHttpRequest.post("https://app.example/api/auth/refresh")
                .cookie(HttpCookie(JwtAuthenticationConverter.REFRESH_TOKEN_COOKIE, "refresh-token"))
                .build()
        )

        filter.filter(exchange, WebFilterChain { Mono.empty() }).block()

        assertEquals(HttpStatus.FORBIDDEN, exchange.response.statusCode)
    }

    @Test
    fun `allows safe requests regardless of origin`() {
        val exchange = MockServerWebExchange.from(
            MockServerHttpRequest.get("https://app.example/")
                .header("Origin", "https://attacker.example")
                .build()
        )

        filter.filter(exchange, WebFilterChain { Mono.empty() }).block()

        assertEquals(null, exchange.response.statusCode)
    }

    @Test
    fun `allows non-browser bearer requests without origin metadata`() {
        val exchange = MockServerWebExchange.from(
            MockServerHttpRequest.post("https://app.example/mcp")
                .header("Authorization", "Bearer client-token")
                .build()
        )
        val invocations = AtomicInteger()

        filter.filter(exchange, WebFilterChain {
            invocations.incrementAndGet()
            Mono.empty()
        }).block()

        assertEquals(1, invocations.get())
    }
}