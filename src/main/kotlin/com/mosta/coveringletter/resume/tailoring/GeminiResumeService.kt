package com.mosta.coveringletter.resume.tailoring

import com.mosta.coveringletter.generation.GeminiGenerationClient
import com.mosta.coveringletter.generation.JobEligibilityAssessmentPrompt
import org.springframework.stereotype.Service
import reactor.core.publisher.Mono

@Service
class GeminiResumeService(
	private val geminiGenerationClient: GeminiGenerationClient
) : ResumeGenerator {
	override fun generate(
		jobDescription: String,
		resume: String,
		supportingDocuments: String
	): Mono<GeneratedResume> = generateInternal(jobDescription, resume, supportingDocuments, null)

	override fun generateForAccount(
		jobDescription: String,
		resume: String,
		supportingDocuments: String,
		accountEmail: String
	): Mono<GeneratedResume> = generateInternal(jobDescription, resume, supportingDocuments, accountEmail)

	private fun generateInternal(
		jobDescription: String,
		resume: String,
		supportingDocuments: String,
		accountEmail: String?
	): Mono<GeneratedResume> {
		val prompt = buildPrompt(jobDescription, resume, supportingDocuments)

		return geminiGenerationClient.generate(prompt, accountEmail)
			.map {
				GeneratedResume(
					it.content,
					it.jobTitle,
					it.applicantName,
					it.companyName,
					it.eligibilityAssessment
				)
			}
	}

	companion object {
		internal fun buildPrompt(jobDescription: String, resume: String, supportingDocuments: String): String = """
			Identify the primary job title from the job description and create a complete, tailored
			resume for that role using clear section headings and concise, ATS-friendly plain text.
			Use only facts present in the resume and supporting documents; never invent experience,
			qualifications, metrics, names, or contact details. Extract the applicant's full name
			exactly as it appears in the resume; do not infer or invent a name.
			Reorder and rephrase existing information to make the strongest relevant evidence easy to
			find. Prioritize computer science foundations, hardware or physical engineering experience,
			agentic workflows, and direct customer collaboration only when supported by the source
			documents. Highlight measurable impact and before-and-after outcomes when the documents
			provide evidence. Never invent or estimate metrics, experience, skills, qualifications,
			employers, dates, or outcomes; do not imply an impact that the source documents do not
			establish. List every certification and professional credential stated in the resume in a
			dedicated CERTIFICATIONS section, even when not directly relevant to the job. For supporting
			documents, include a certificate only when its subject, issuing organization, and year of
			completion are all explicitly identifiable. Format it exactly as "Subject (Issuing Organization,
			YYYY)"; if any required detail is missing or ambiguous, omit that certificate. Include no other
			text extracted from a supporting certificate file. Never include certificate IDs, serial
			numbers, completion boilerplate such as "has successfully completed", or OCR fragments. Do not
			omit, shorten, or replace a resume-listed credential with a generic skill, and do not infer
			certifications from skills or training. Preserve accurate career details and include a concise professional summary,
			skills, experience, education, and relevant projects where the source material supports them.
			Identify the hiring company from the job description. Return an empty companyName if it
			cannot be confidently identified; do not infer or invent an employer.
			${JobEligibilityAssessmentPrompt.INSTRUCTIONS}
			Return a JSON object with string properties "applicantName" (the full name as
			printed in the resume), "jobTitle" (the concise role title identified in the job description,
			without company/location), "companyName" (the employer name from the job description, or an
			empty string if unavailable), "content" (the generated resume, without commentary or
			markdown fences), and "eligibilityAssessment" (an object with exactly two boolean properties:
			"locationRequired" and "sponsorshipUnavailable").

			<Job description>
			$jobDescription
			</Job description>

			<Resume>
			$resume
			</Resume>

			<Supporting documents>
			${supportingDocuments.ifBlank { "No supporting documents provided." }}
			</Supporting documents>
		""".trimIndent()
	}
}