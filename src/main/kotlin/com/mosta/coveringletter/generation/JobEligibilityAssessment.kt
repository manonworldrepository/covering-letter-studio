package com.mosta.coveringletter.generation

import tools.jackson.databind.JsonNode

data class JobEligibilityAssessment(
	val locationRequired: Boolean? = null,
	val sponsorshipUnavailable: Boolean? = null
) {
	companion object {
		internal fun fromJson(generated: JsonNode): JobEligibilityAssessment {
			val assessment = generated.path("eligibilityAssessment")
			return JobEligibilityAssessment(
				locationRequired = assessment.path("locationRequired")
					.takeIf { it.isBoolean }?.asBoolean(),
				sponsorshipUnavailable = assessment.path("sponsorshipUnavailable")
					.takeIf { it.isBoolean }?.asBoolean()
			)
		}
	}
}