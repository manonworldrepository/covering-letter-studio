package com.mosta.coveringletter.resume.tailoring

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GeminiResumeServiceTests {
	@Test
	fun `prompt preserves every source backed certification in its own section`() {
		val prompt = GeminiResumeService.buildPrompt(
			"Software Engineer",
			"Alex Morgan\nSoftware Engineer",
			"certificates.pdf:\nSpring Professional Developer"
		)

		assertTrue(prompt.contains("List every certification and professional credential"))
		assertTrue(prompt.contains("CERTIFICATIONS"))
		assertTrue(prompt.contains("Spring Professional Developer"))
	}

	@Test
	fun `adds omitted source credentials to the generated certifications section`() {
		val generated = """
			Alex Morgan

			CERTIFICATIONS
			AWS Certified Cloud Practitioner

			EXPERIENCE
			Software Engineer
		""".trimIndent()

		val result = ResumeCertificationPreserver.preserve(
			generated,
			"",
			"certificates.pdf:\nSpring Certified Professional Developer"
		)

		assertTrue(result.indexOf("Spring Certified Professional Developer") < result.indexOf("EXPERIENCE"))
		assertEquals(1, Regex("Spring Certified Professional Developer").findAll(result).count())
	}

	@Test
	fun `does not duplicate a source credential already returned by Gemini`() {
		val generated = "Alex Morgan\n\nCERTIFICATIONS\nSpring Professional Developer\n\nEXPERIENCE\nEngineer"

		val result = ResumeCertificationPreserver.preserve(
			generated,
			"",
			"certificates.pdf:\nSpring Professional Developer"
		)

		assertEquals(generated, result)
	}

	@Test
	fun `does not treat a following supporting document as part of a certification section`() {
		val result = ResumeCertificationPreserver.preserve(
			"Alex Morgan",
			"",
			"certificates.pdf:\nCERTIFICATIONS\nSpring Professional Developer\n\nproject.pdf:\nUnrelated project description"
		)

		assertTrue(result.contains("Spring Professional Developer"))
		assertFalse(result.contains("Unrelated project description"))
	}
}