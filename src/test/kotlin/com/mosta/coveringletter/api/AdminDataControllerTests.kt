package com.mosta.coveringletter.api

import com.mosta.coveringletter.api.controller.AdminDataController
import com.mosta.coveringletter.appliedjobs.AppliedJobStore
import com.mosta.coveringletter.documents.DocumentTextExtractor
import com.mosta.coveringletter.pdf.AppliedJobsPdfGenerator
import com.mosta.coveringletter.pdf.CoverLetterPdfGenerator
import com.mosta.coveringletter.resume.ResumeStore
import com.mosta.coveringletter.settings.AllowedEmailsService
import com.mosta.coveringletter.supportingdocument.SupportingDocumentStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.apache.pdfbox.Loader
import org.apache.pdfbox.text.PDFTextStripper
import org.springframework.http.HttpStatus
import org.springframework.mock.http.server.reactive.MockServerHttpResponse
import org.springframework.web.server.ResponseStatusException
import java.nio.file.Path

class AdminDataControllerTests {
	@TempDir
	lateinit var temporaryDirectory: Path

	private val admin = java.security.Principal { "admin@example.com" }
	private val otherUser = java.security.Principal { "user@example.com" }
	private lateinit var resumes: ResumeStore
	private lateinit var documents: SupportingDocumentStore
	private lateinit var jobs: AppliedJobStore
	private lateinit var controller: AdminDataController

	@BeforeEach
	fun setUp() {
		val dataDirectory = temporaryDirectory.resolve("data")
		val allowedEmails = AllowedEmailsService("admin@example.com,user@example.com")
			.also { it.envFile = temporaryDirectory.resolve(".env") }
		resumes = ResumeStore(DocumentTextExtractor(), dataDirectory.toString())
		documents = SupportingDocumentStore(DocumentTextExtractor(), dataDirectory.toString())
		jobs = AppliedJobStore(dataDirectory.toString())
		controller = AdminDataController(allowedEmails, resumes, documents, jobs, AppliedJobsPdfGenerator())
	}

	@Test
	fun `admin can inspect all workspaces while a regular user is denied`() {
		val pdf = CoverLetterPdfGenerator().create("Legacy document contents.")
		val sharedResume = resumes.saveBytes("shared-resume.pdf", pdf).resumes.single()
		val privateResume = resumes.saveBytes("private-resume.pdf", pdf, "user@example.com").resumes.first { !it.shared }
		val sharedDocument = documents.saveBytes("shared-document.pdf", pdf)
		val privateDocument = documents.saveBytes("private-document.pdf", pdf, "user@example.com")

		val workspaces = controller.workspaces(admin)
		val adminWorkspace = workspaces.single { it.email == admin.name }
		val userWorkspace = workspaces.single { it.email == otherUser.name }
		assertTrue(adminWorkspace.resumes.any { it.id == sharedResume.id && it.shared })
		assertTrue(userWorkspace.resumes.any { it.id == sharedResume.id && it.shared })
		assertTrue(userWorkspace.resumes.any { it.id == privateResume.id && !it.shared })
		assertTrue(userWorkspace.supportingDocuments.any { it.id == sharedDocument.id && it.shared })
		assertTrue(userWorkspace.supportingDocuments.any { it.id == privateDocument.id && !it.shared })

		val denied = assertThrows(ResponseStatusException::class.java) { controller.workspaces(otherUser) }
		assertEquals(HttpStatus.FORBIDDEN, denied.statusCode)
	}

	@Test
	fun `admin application list includes account owner beside each private application`() {
		val shared = jobs.add("Legacy Corp", "Shared Role", "Shared description")
		val userJob = jobs.add("User Corp", "User Role", "User description", otherUser.name)

		val allJobs = controller.appliedJobs("", "date", "desc", null, null, admin)
		assertEquals("Shared legacy data", allJobs.single { it.id == shared.id }.ownerEmail)
		assertEquals(otherUser.name, allJobs.single { it.id == userJob.id }.ownerEmail)

		val denied = assertThrows(ResponseStatusException::class.java) {
			controller.appliedJobs("", "date", "desc", null, null, otherUser)
		}
		assertEquals(HttpStatus.FORBIDDEN, denied.statusCode)
	}

	@Test
	fun `admin PDF exports support filtered and complete cross-account application lists`() {
		jobs.add("Legacy Corp", "Shared Role", "Shared description")
		jobs.add("User Corp", "User Role", "User description", otherUser.name)

		val filteredResponse = MockServerHttpResponse()
		val filteredPdf = controller.downloadAppliedJobsPdf("User Corp", "date", "desc", null, null, filteredResponse, admin)
		val filteredText = Loader.loadPDF(filteredPdf).use { PDFTextStripper().getText(it) }
		assertTrue(filteredText.contains("Applied Jobs (1)"))
		assertTrue(filteredText.contains(otherUser.name))
		assertFalse(filteredText.contains("Shared Role"))
		assertEquals("application/pdf", filteredResponse.headers.contentType.toString())

		val allPdf = controller.downloadAppliedJobsPdf("", "date", "desc", null, null, MockServerHttpResponse(), admin)
		val allText = Loader.loadPDF(allPdf).use { PDFTextStripper().getText(it) }
		assertTrue(allText.contains("Applied Jobs (2)"))
		assertTrue(allText.contains("Shared legacy data"))
		assertTrue(allText.contains(otherUser.name))
	}

	@Test
	fun `admin PDF exports only the selected page of cross-account applications`() {
		(1..12).forEach { index ->
			val suffix = "%02d".format(index)
			val owner = if (index % 2 == 0) otherUser.name else admin.name
			jobs.add("Company $suffix", "Role $suffix", "Description", owner)
		}

		val pdf = controller.downloadAppliedJobsPdf(
			"", "company", "asc", null, null, MockServerHttpResponse(), admin, 2, 10
		)
		val text = Loader.loadPDF(pdf).use { PDFTextStripper().getText(it) }

		assertTrue(text.contains("Applied Jobs (2)"))
		assertTrue(text.contains("Company 11"))
		assertTrue(text.contains("Company 12"))
		assertFalse(text.contains("Company 01"))
		assertFalse(text.contains("Company 10"))
		assertTrue(text.contains(admin.name))
		assertTrue(text.contains(otherUser.name))
	}

	@Test
	fun `regular user cannot download the cross-account applied jobs PDF`() {
		val denied = assertThrows(ResponseStatusException::class.java) {
			controller.downloadAppliedJobsPdf("", "date", "desc", null, null, MockServerHttpResponse(), otherUser)
		}

		assertEquals(HttpStatus.FORBIDDEN, denied.statusCode)
	}

	@Test
	fun `admin can delete private and shared resumes and supporting documents`() {
		val pdf = CoverLetterPdfGenerator().create("Document contents.")
		val sharedResume = resumes.saveBytes("shared-resume.pdf", pdf).resumes.single()
		val privateResume = resumes.saveBytes("private-resume.pdf", pdf, otherUser.name).resumes.first { !it.shared }
		val sharedDocument = documents.saveBytes("shared-document.pdf", pdf)
		val privateDocument = documents.saveBytes("private-document.pdf", pdf, otherUser.name)

		controller.deleteResume(privateResume.id, otherUser.name, admin)
		controller.deleteSupportingDocument(privateDocument.id, otherUser.name, admin).block()
		controller.deleteResume(sharedResume.id, otherUser.name, admin)
		controller.deleteSupportingDocument(sharedDocument.id, otherUser.name, admin).block()

		assertFalse(resumes.status(otherUser.name).resumes.any { it.id == privateResume.id || it.id == sharedResume.id })
		assertFalse(documents.list(otherUser.name).any { it.id == privateDocument.id || it.id == sharedDocument.id })
	}

	@Test
	fun `regular user cannot delete another account data through admin endpoints`() {
		val pdf = CoverLetterPdfGenerator().create("Private document contents.")
		val privateResume = resumes.saveBytes("private-resume.pdf", pdf, otherUser.name).resumes.first { !it.shared }
		val privateDocument = documents.saveBytes("private-document.pdf", pdf, otherUser.name)

		val resumeDenied = assertThrows(ResponseStatusException::class.java) {
			controller.deleteResume(privateResume.id, otherUser.name, otherUser)
		}
		val documentDenied = assertThrows(ResponseStatusException::class.java) {
			controller.deleteSupportingDocument(privateDocument.id, otherUser.name, otherUser)
		}

		assertEquals(HttpStatus.FORBIDDEN, resumeDenied.statusCode)
		assertEquals(HttpStatus.FORBIDDEN, documentDenied.statusCode)
		assertTrue(resumes.status(otherUser.name).resumes.any { it.id == privateResume.id })
		assertTrue(documents.list(otherUser.name).any { it.id == privateDocument.id })
	}
}