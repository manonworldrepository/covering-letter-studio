package com.mosta.coveringletter.api

import com.mosta.coveringletter.api.controller.AllowedEmailsController
import com.mosta.coveringletter.api.request.AllowedEmailsSetupRequest
import com.mosta.coveringletter.settings.AllowedEmailsService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.http.HttpStatus
import org.springframework.mock.http.server.reactive.MockServerHttpResponse
import org.springframework.web.server.ResponseStatusException
import java.nio.file.Files
import java.nio.file.Path

class AllowedEmailsControllerTests {
	private val listAdmin = java.security.Principal { "z@example.com" }
	private val ownerAdmin = java.security.Principal { "old@example.com" }
	@TempDir
	lateinit var temporaryDirectory: Path

	@Test
	fun `lists configured emails without caching`() {
		val envFile = temporaryDirectory.resolve(".env")
		Files.writeString(envFile, "ALLOWED_EMAILS=z@example.com,a@example.com\n")
		val controller = AllowedEmailsController(allowedEmails(envFile))
		val response = MockServerHttpResponse()

		val result = controller.getAllowedEmails(response, listAdmin)

		assertEquals(listOf("a@example.com", "z@example.com"), result.emails)
		assertTrue(response.headers.cacheControl?.contains("no-store", ignoreCase = true) == true)
	}

	@Test
	fun `updates allowed emails in the env file`() {
		val envFile = temporaryDirectory.resolve(".env")
		Files.writeString(envFile, "GEMINI_API_KEY=keep-this\nALLOWED_EMAILS=old@example.com\n")
		val controller = AllowedEmailsController(allowedEmails(envFile))
		val response = MockServerHttpResponse()

		val result = controller.updateAllowedEmails(
			AllowedEmailsSetupRequest("New@example.com,admin@example.com"),
			response,
			ownerAdmin
		)

		assertEquals(listOf("admin@example.com", "new@example.com"), result.emails)
		assertEquals(
			listOf(
				"GEMINI_API_KEY=keep-this",
				"ALLOWED_EMAILS=new@example.com,admin@example.com",
				"ADMIN_EMAILS=new@example.com",
				"ADMIN_EMAIL=new@example.com"
			),
			Files.readAllLines(envFile)
		)
		assertTrue(response.headers.cacheControl?.contains("no-store", ignoreCase = true) == true)
	}

	@Test
	fun `update endpoint remains unavailable before setup is complete`() {
		val controller = AllowedEmailsController(allowedEmails(temporaryDirectory.resolve(".env")))

		val exception = assertThrows(ResponseStatusException::class.java) {
			controller.updateAllowedEmails(AllowedEmailsSetupRequest("owner@example.com"), MockServerHttpResponse(), ownerAdmin)
		}

		assertEquals(HttpStatus.NOT_FOUND.value(), exception.statusCode.value())
	}

	@Test
	fun `only the configured administrator can read or update allowed emails`() {
		val envFile = temporaryDirectory.resolve(".env")
		Files.writeString(envFile, "ALLOWED_EMAILS=admin@example.com,user@example.com\n")
		val controller = AllowedEmailsController(allowedEmails(envFile))
		val user = java.security.Principal { "user@example.com" }

		val exception = assertThrows(ResponseStatusException::class.java) {
			controller.getAllowedEmails(MockServerHttpResponse(), user)
		}

		assertEquals(HttpStatus.FORBIDDEN, exception.statusCode)
	}

	@Test
	fun `any configured admin can manage allowed accounts`() {
		val envFile = temporaryDirectory.resolve(".env")
		Files.writeString(
			envFile,
			"ALLOWED_EMAILS=owner@example.com,second-admin@example.com,user@example.com\nADMIN_EMAILS=owner@example.com,second-admin@example.com\n"
		)
		val controller = AllowedEmailsController(allowedEmails(envFile))
		val secondAdmin = java.security.Principal { "second-admin@example.com" }

		val result = controller.getAllowedEmails(MockServerHttpResponse(), secondAdmin)

		assertEquals(listOf("owner@example.com", "second-admin@example.com", "user@example.com"), result.emails)
		assertEquals(listOf("owner@example.com", "second-admin@example.com"), result.adminEmails)
	}

	private fun allowedEmails(envFile: Path) = AllowedEmailsService("").also { it.envFile = envFile }
}