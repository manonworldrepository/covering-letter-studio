package com.mosta.coveringletter.api

import com.mosta.coveringletter.api.controller.ResumePdfController
import com.mosta.coveringletter.api.request.TailoredResumePdfRequest
import com.mosta.coveringletter.pdf.ResumePdfGenerator
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.mock.http.server.reactive.MockServerHttpResponse

class ResumePdfControllerTests {
	private val principal = java.security.Principal { "owner@example.com" }
	private val controller = ResumePdfController(ResumePdfGenerator())

	@Test
	fun `downloads edited tailored resume as a PDF attachment`() {
		val response = MockServerHttpResponse()
		val pdf = controller.downloadPdf(
			TailoredResumePdfRequest(
				resume = "Alex Morgan\n\nEXPERIENCE\nBuilt customer workflows.",
				applicantName = "Alex Benjamin Morgan",
				companyName = "Acme Corp",
				jobTitle = "Forward Deployed Engineer"
			),
			response
		)

		assertTrue(pdf.isNotEmpty())
		assertEquals("application/pdf", response.headers.contentType.toString())
		val disposition = response.headers.getContentDisposition()
		assertEquals("attachment", disposition.type)
		assertTrue(
			disposition.filename?.matches(
				Regex("""Alex_Morgan_Acme_Corp_Forward_Deployed_Engineer_Resume\.pdf""")
			) == true
		)
	}

	@Test
	fun `removes certificate ids and OCR prefixes from the downloaded PDF`() {
		val response = MockServerHttpResponse()
		val pdf = controller.downloadPdf(
			TailoredResumePdfRequest(
				resume = "Alex Morgan\n\nCERTIFICATIONS\n? German - A1 Certified\nCertificate ID:\n" +
					"8c00acfd48dde9a33e1f0250c6de8b333406a623e8e2924986f580c1f4246ae3",
				applicantName = "Alex Morgan"
			),
			response
		)
		val pdfText = Loader.loadPDF(pdf).use { PDFTextStripper().getText(it) }

		assertTrue(pdfText.contains("German - A1 Certified"))
		assertFalse(pdfText.contains("? German"))
		assertFalse(pdfText.contains("Certificate ID"))
		assertFalse(pdfText.contains("8c00acfd48dde9a33e1f0250c6de8b333406a623e8e2924986f580c1f4246ae3"))
	}

	private fun ResumePdfController.downloadPdf(request: TailoredResumePdfRequest, response: MockServerHttpResponse) =
		downloadPdf(request, response, principal)
}