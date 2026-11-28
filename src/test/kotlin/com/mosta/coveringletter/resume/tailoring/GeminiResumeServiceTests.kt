package com.mosta.coveringletter.resume.tailoring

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
}