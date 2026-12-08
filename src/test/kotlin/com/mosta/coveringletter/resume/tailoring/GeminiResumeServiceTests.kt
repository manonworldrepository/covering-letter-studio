package com.mosta.coveringletter.resume.tailoring

import com.mosta.coveringletter.generation.JobEligibilityAssessment
import com.mosta.coveringletter.pdf.ResumePdfGenerator
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tools.jackson.databind.ObjectMapper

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
		val normalizedPrompt = prompt.replace(Regex("\\s+"), " ")
		assertTrue(normalizedPrompt.contains("issuing organization, and year of completion"))
		assertTrue(normalizedPrompt.contains("Subject (Issuing Organization, YYYY)"))
		assertTrue(prompt.contains("Assess eligibility requirements from the job description itself"))
		assertTrue(prompt.contains("locationRequired"))
		assertTrue(prompt.contains("sponsorshipUnavailable"))
		assertTrue(prompt.contains("eligibilityAssessment"))
	}

	@Test
	fun `parses explicit AI eligibility booleans and defaults invalid values to false`() {
		val mapper = ObjectMapper()
		val generated = mapper.createObjectNode()
		generated.putObject("eligibilityAssessment")
			.put("locationRequired", true)
			.put("sponsorshipUnavailable", false)

		assertEquals(JobEligibilityAssessment(true, false), JobEligibilityAssessment.fromJson(generated))

		generated.putObject("eligibilityAssessment")
			.put("locationRequired", "true")
			.put("sponsorshipUnavailable", 1)
		assertEquals(JobEligibilityAssessment(), JobEligibilityAssessment.fromJson(generated))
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
			"""
				certificates.pdf:
				has successfully completed the following certification:
				Spring Certified Professional Developer
				Issuer: VMware
				Year of completion: 2025
			""".trimIndent()
		)

		assertTrue(result.indexOf("Spring Certified Professional Developer (VMware, 2025)") < result.indexOf("EXPERIENCE"))
		assertEquals(1, Regex("Spring Certified Professional Developer").findAll(result).count())
		assertFalse(result.contains("AWS Certified Cloud Practitioner"))
	}

	@Test
	fun `does not duplicate a source credential already returned by Gemini`() {
		val generated = "Alex Morgan\n\nCERTIFICATIONS\nSpring Professional Developer\n\nEXPERIENCE\nEngineer"

		val result = ResumeCertificationPreserver.preserve(
			generated,
			"CERTIFICATIONS\nSpring Professional Developer",
			""
		)

		assertEquals(1, Regex("Spring Professional Developer").findAll(result).count())
	}

	@Test
	fun `does not treat a following supporting document as part of a certification section`() {
		val result = ResumeCertificationPreserver.preserve(
			"Alex Morgan",
			"",
			"certificates.pdf:\nCERTIFICATIONS\nSpring Professional Developer\nIssuer: VMware\nYear of completion: 2025\n" +
				"\nproject.pdf:\nUnrelated project description\nOrdinary project report (Acme, 2025)"
		)

		assertTrue(result.contains("Spring Professional Developer (VMware, 2025)"))
		assertFalse(result.contains("Unrelated project description"))
		assertFalse(result.contains("Ordinary project report"))
	}

	@Test
	fun `skips incomplete and unrelated supporting document certificate text`() {
		val generated = "Alex Morgan\n\nEXPERIENCE\nSoftware Engineer"
		val supportingDocuments = """
			complete.pdf:
			has successfully completed the following certification:
			AI Data Pipelines with Spring
			Issuing Organization: LinkedIn Learning
			Completion date: November 2026
			Certificate ID:
			8c00acfd48dde9a33e1f0250c6de8b333406a623e8e2924986f580c1f4246ae3

			missing-issuer.pdf:
			has successfully completed the following certification:
			MongoDB Java Developer Path
			Year of completion: 2025

			missing-year.pdf:
			CERTIFICATIONS
			AKYLADE AI Security Foundation
			Issuer: AKYLADE
		""".trimIndent()

		val result = ResumeCertificationPreserver.preserve(generated, "", supportingDocuments)

		assertTrue(result.contains("AI Data Pipelines with Spring (LinkedIn Learning, 2026)"))
		assertFalse(result.contains("MongoDB Java Developer Path"))
		assertFalse(result.contains("AKYLADE AI Security Foundation"))
		assertFalse(result.contains("Certificate ID"))
		assertFalse(result.contains("8c00acfd48dde9a33e1f0250c6de8b333406a623e8e2924986f580c1f4246ae3"))
	}

	@Test
	fun `removes certificate artifacts from generated certifications and PDF`() {
		val generated = """
			Alex Morgan

			CERTIFICATIONS
			MongoDB Java Developer Path (Issued 07-18-2025)
			Redis Certified Developer (Issued Nov 7, 2023)
			- ? German - A1 Certified- CERTIFICATE OF
			? German - A1 Certified
			- November 7, 2023 Certificate: 86391681
			Certificate ID:
			8c00acfd48dde9a33e1f0250c6de8b333406a623e8e2924986f580c1f4246ae3
			Certificate ID:
			0ec917c5dec5a20ca901dca0b57f744f8a0b73c2a9cb1e4726ace838ba5963eb
			Certificate ID:
			7c109660c78af0492e7e9ae0948c2806548a64dbca6e4c9675e18b6fdb011d39
			- has successfully completed the following certification:
			- English Certificate
			- has successfully completed the EF SET Certificate and has earned level:
			- Certificate of Completion- CERTIFICATE OF

			EXPERIENCE
			Software Engineer
		""".trimIndent()

		val resume = """
			CERTIFICATIONS
			MongoDB Java Developer Path (Issued 07-18-2025)
			Redis Certified Developer (Issued Nov 7, 2023)
			? German - A1 Certified
		""".trimIndent()
		val result = ResumeCertificationPreserver.preserve(generated, resume, "")

		assertTrue(result.contains("MongoDB Java Developer Path (Issued 07-18-2025)"))
		assertTrue(result.contains("Redis Certified Developer (Issued Nov 7, 2023)"))
		assertTrue(result.contains("German - A1 Certified"))
		assertTrue(result.contains("- German - A1 Certified"))
		assertFalse(result.contains("? German"))
		assertFalse(result.contains("CERTIFICATE OF"))
		assertFalse(result.contains("86391681"))
		assertFalse(result.contains("Certificate ID"))
		assertFalse(result.contains("8c00acfd48dde9a33e1f0250c6de8b333406a623e8e2924986f580c1f4246ae3"))
		assertFalse(result.contains("0ec917c5dec5a20ca901dca0b57f744f8a0b73c2a9cb1e4726ace838ba5963eb"))
		assertFalse(result.contains("7c109660c78af0492e7e9ae0948c2806548a64dbca6e4c9675e18b6fdb011d39"))
		assertFalse(result.contains("has successfully completed"))
		assertFalse(result.contains("English Certificate"))
		assertFalse(result.contains("Certificate of Completion"))

		val pdf = ResumePdfGenerator().create(result)
		val pdfText = Loader.loadPDF(pdf).use { PDFTextStripper().getText(it) }
		assertTrue(pdfText.contains("German - A1 Certified"))
		assertFalse(pdfText.contains("? German"))
		assertFalse(pdfText.contains("CERTIFICATE OF"))
		assertFalse(pdfText.contains("Certificate ID"))
		assertFalse(pdfText.contains("8c00acfd48dde9a33e1f0250c6de8b333406a623e8e2924986f580c1f4246ae3"))
	}
}