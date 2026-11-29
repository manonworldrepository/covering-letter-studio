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

        val email = aspect.recordRefreshStarted(token).block() ?: error("Expected a valid refresh token")
        aspect.recordRefreshSucceeded(email)

        assertEquals(
            listOf("Token expired, refreshing token", "Token refreshed successfully"),
            logs.latest("test@example.com").map { it.action }
        )
    }
}