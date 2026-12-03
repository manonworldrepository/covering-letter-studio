package com.mosta.coveringletter.security

import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono
import java.net.URI

class SameOriginRequestWebFilter : WebFilter {
    override fun filter(exchange: ServerWebExchange, chain: WebFilterChain): Mono<Void> {
        val method = exchange.request.method
        if (method in SAFE_METHODS) return chain.filter(exchange)

        val suppliedOrigin = exchange.request.headers.getFirst("Origin")
            ?: exchange.request.headers.getFirst("Referer")
        if (suppliedOrigin == null) {
            val hasJwtCookie = exchange.request.cookies[JwtAuthenticationConverter.ACCESS_TOKEN_COOKIE]?.isNotEmpty() == true ||
                exchange.request.cookies[JwtAuthenticationConverter.REFRESH_TOKEN_COOKIE]?.isNotEmpty() == true ||
                exchange.request.cookies["SESSION"]?.isNotEmpty() == true
            if (!hasJwtCookie) return chain.filter(exchange)
            exchange.response.statusCode = HttpStatus.FORBIDDEN
            return exchange.response.setComplete()
        }
        val requestOrigin = originOf(exchange.request.uri)
        val sourceOrigin = runCatching { originOf(URI.create(suppliedOrigin)) }.getOrNull()
        if (requestOrigin != null && requestOrigin == sourceOrigin) return chain.filter(exchange)

        exchange.response.statusCode = HttpStatus.FORBIDDEN
        return exchange.response.setComplete()
    }

    private fun originOf(uri: URI): String? {
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val port = uri.port.takeIf { it >= 0 } ?: when (scheme) {
            "https" -> 443
            "http" -> 80
            else -> return null
        }
        return "$scheme://$host:$port"
    }

    private companion object {
        val SAFE_METHODS = setOf(HttpMethod.GET, HttpMethod.HEAD, HttpMethod.OPTIONS)
    }
}