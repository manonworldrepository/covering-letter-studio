package com.mosta.coveringletter.coverletter

import com.mosta.coveringletter.generation.JobEligibilityAssessment

data class GeneratedCoverLetter(
	val letter: String,
	val jobTitle: String,
	val applicantName: String,
	val companyName: String,
	val eligibilityAssessment: JobEligibilityAssessment = JobEligibilityAssessment()
)
