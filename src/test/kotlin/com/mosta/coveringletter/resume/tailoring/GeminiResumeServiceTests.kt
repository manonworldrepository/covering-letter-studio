package com.mosta.coveringletter.resume.tailoring

import com.mosta.coveringletter.pdf.ResumePdfGenerator
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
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
		assertTrue(prompt.contains("certificate IDs"))
		assertTrue(prompt.contains("has successfully completed"))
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

	@Test
	fun `removes certificate artifacts from generated certifications and PDF`() {
		val generated = """
			Alex Morgan

			CERTIFICATIONS
			MongoDB Java Developer Path (Issued 07-18-2025)
			Redis Certified Developer (Issued Nov 7, 2023)
			- ? German - A1 Certified- CERTIFICATE OF
			- November 7, 2023 Certificate: 86391681
			- has successfully completed the following certification:
			- English Certificate
			- has successfully completed the EF SET Certificate and has earned level:
			- Certificate of Completion- CERTIFICATE OF

			EXPERIENCE
			Software Engineer
		""".trimIndent()

		val result = ResumeCertificationPreserver.preserve(generated, "", "")

		assertTrue(result.contains("MongoDB Java Developer Path (Issued 07-18-2025)"))
		assertTrue(result.contains("Redis Certified Developer (Issued Nov 7, 2023)"))
		assertTrue(result.contains("German - A1 Certified"))
		assertTrue(result.contains("- German - A1 Certified"))
		assertFalse(result.contains("? German"))
		assertFalse(result.contains("CERTIFICATE OF"))
		assertFalse(result.contains("86391681"))
		assertFalse(result.contains("has successfully completed"))
		assertFalse(result.contains("English Certificate"))
		assertFalse(result.contains("Certificate of Completion"))

		val pdf = ResumePdfGenerator().create(result)
		val pdfText = Loader.loadPDF(pdf).use { PDFTextStripper().getText(it) }
		assertTrue(pdfText.contains("German - A1 Certified"))
		assertFalse(pdfText.contains("? German"))
		assertFalse(pdfText.contains("CERTIFICATE OF"))
	}
}