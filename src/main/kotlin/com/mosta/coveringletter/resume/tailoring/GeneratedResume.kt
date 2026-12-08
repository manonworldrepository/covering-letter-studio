package com.mosta.coveringletter.resume.tailoring

import com.mosta.coveringletter.generation.JobEligibilityAssessment

data class GeneratedResume(
	val resume: String,
	val jobTitle: String,
	val applicantName: String,
	val companyName: String,
	val eligibilityAssessment: JobEligibilityAssessment = JobEligibilityAssessment()
)