package com.mosta.coveringletter.aspects

import com.mosta.coveringletter.activity.UserActionLogBuffer
import com.mosta.coveringletter.security.JwtService
import com.mosta.coveringletter.settings.AllowedEmailsService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SessionTokenLoggingAspectTests {

    @Test
    fun `valid access token logs check and reuse without refresh`() {
        val logs = UserActionLogBuffer()
        val jwtService = JwtService(900, 604800, "", "").also { it.init() }
        val aspect = SessionTokenLoggingAspect(logs, jwtService, AllowedEmailsService("test@example.com"))
        val token = jwtService.generateAccessToken("test@example.com")

        aspect.recordAccessTokenCheck(token, successfulResponse = true).block()

        assertEquals(
            listOf("Checking current token", "Reusing current token"),
            logs.latest("test@example.com").map { it.action }
        )
    }

    @Test
    fun `access token events distinguish concurrent browser sessions`() {
        val logs = UserActionLogBuffer()
        val jwtService = JwtService(900, 604800, "", "").also { it.init() }
        val aspect = SessionTokenLoggingAspect(logs, jwtService, AllowedEmailsService("test@example.com"))
        val token = jwtService.generateAccessToken("test@example.com")

        aspect.recordAccessTokenCheck(token, successfulResponse = true, sessionId = "a1b2c3d4-1111").block()
        aspect.recordAccessTokenCheck(token, successfulResponse = true, sessionId = "b2c3d4e5-2222").block()

        assertEquals(
            listOf(
                "Checking current token (session a1b2c3d4)",
                "Reusing current token (session a1b2c3d4)",
                "Checking current token (session b2c3d4e5)",
                "Reusing current token (session b2c3d4e5)"
            ),
            logs.latest("test@example.com").map { it.action }
        )
    }

    @Test
    fun `expired access token logs a check but is not recorded as reused`() {
        val logs = UserActionLogBuffer()
        val jwtService = JwtService(1, 604800, "", "").also { it.init() }
        val aspect = SessionTokenLoggingAspect(logs, jwtService, AllowedEmailsService("test@example.com"))
        val token = jwtService.generateAccessToken("test@example.com")
        Thread.sleep(1500)

        aspect.recordAccessTokenCheck(token, successfulResponse = false).block()

        assertEquals(listOf("Checking current token"), logs.latest("test@example.com").map { it.action })
    }

    @Test
    fun `refresh activity describes expiration before recording success`() {
        val logs = UserActionLogBuffer()
        val jwtService = JwtService(900, 604800, "", "").also { it.init() }
        val aspect = SessionTokenLoggingAspect(logs, jwtService, AllowedEmailsService("test@example.com"))
        val token = jwtService.generateRefreshToken("test@example.com")

        val email = aspect.recordRefreshStarted(token, "a1b2c3d4-1111").block() ?: error("Expected a valid refresh token")
        aspect.recordRefreshSucceeded(email, "a1b2c3d4-1111")

        assertEquals(
            listOf(
                "Token expired, refreshing token (session a1b2c3d4)",
                "Token refreshed successfully (session a1b2c3d4)"
            ),
            logs.latest("test@example.com").map { it.action }
        )
    }
}