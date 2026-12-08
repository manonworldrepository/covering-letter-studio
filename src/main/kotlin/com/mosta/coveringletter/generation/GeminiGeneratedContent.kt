package com.mosta.coveringletter.generation

data class GeminiGeneratedContent(
	val content: String,
	val jobTitle: String,
	val applicantName: String,
	val companyName: String,
	val eligibilityAssessment: JobEligibilityAssessment = JobEligibilityAssessment()
)