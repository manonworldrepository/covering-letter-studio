package com.mosta.coveringletter.resume.tailoring

internal object ResumeCertificationPreserver {
	private val credentialIndicator = Regex(
		"""\b(certified|certification|certifications|certificate|certificates|credential|credentials|licen[cs]e|licensed)\b|\bspring\s+professional\s+developer\b""",
		RegexOption.IGNORE_CASE
	)
	private val sourceFileHeader = Regex("""^[^:\n]+\.(?:pdf|docx|txt|text|md|csv|log):?$""", RegexOption.IGNORE_CASE)
	private val markdownHeading = Regex("^#{1,6}\\s+(.+?)\\s*#*\\s*$")
	private val bulletPrefix = Regex("^(?:[-*•●▪–]\\s*|[0-9]+[.)]\\s*)")
	private val certificationHeadings = setOf(
		"certification", "certifications", "certificate", "certificates", "license", "licenses",
		"licence", "licences", "professional credentials"
	)
	private val otherHeadings = setOf(
		"summary", "professional summary", "profile", "skills", "technical skills", "experience",
		"work experience", "professional experience", "employment history", "education", "projects",
		"achievements", "publications", "training", "languages", "interests"
	)

	fun preserve(generatedResume: String, resume: String, supportingDocuments: String): String {
		val sourceCredentials = (extractCredentials(resume) + extractCredentials(supportingDocuments))
			.distinctBy(::normalized)
		if (sourceCredentials.isEmpty()) return generatedResume

		val lines = generatedResume.lines().toMutableList()
		val headerIndex = lines.indexOfFirst { isCertificationHeading(it) }
		val sectionEnd = if (headerIndex >= 0) {
			((headerIndex + 1) until lines.size).firstOrNull { isOtherSectionHeading(lines[it]) } ?: lines.size
		} else {
			-1
		}
		val existingSection = if (headerIndex >= 0) lines.subList(headerIndex + 1, sectionEnd).joinToString("\n") else ""
		val missingCredentials = sourceCredentials.filterNot { existingSection.containsNormalized(it) }
		if (missingCredentials.isEmpty()) return generatedResume

		val credentialLines = missingCredentials.map { "- $it" }
		if (headerIndex < 0) {
			return generatedResume.trimEnd() + "\n\nCERTIFICATIONS\n" + credentialLines.joinToString("\n")
		}

		lines.addAll(sectionEnd, credentialLines)
		return lines.joinToString("\n")
	}

	private fun extractCredentials(source: String): List<String> {
		val credentials = linkedSetOf<String>()
		var inCertificationSection = false

		source.lineSequence().forEach { rawLine ->
			val line = cleanLine(rawLine)
			if (line.isBlank()) return@forEach
			if (sourceFileHeader.matches(line)) {
				inCertificationSection = false
				return@forEach
			}

			val heading = sectionHeading(line)
			if (heading != null) {
				inCertificationSection = heading in certificationHeadings
				return@forEach
			}

			if (inCertificationSection || credentialIndicator.containsMatchIn(line)) {
				credentials += line
			}
		}

		return credentials.toList()
	}

	private fun cleanLine(line: String): String = line.trim()
		.replace(markdownHeading, "$1")
		.replace(bulletPrefix, "")
		.replace(Regex("^\\*\\*(.+)\\*\\*$"), "$1")
		.trim()

	private fun sectionHeading(line: String): String? {
		val heading = markdownHeading.matchEntire(line)?.groupValues?.get(1)
			?: line.trim().trimEnd(':').takeIf { normalized(it) in certificationHeadings + otherHeadings }
			?: return null
		return heading.trim().trimEnd(':').trim().lowercase()
	}

	private fun isCertificationHeading(line: String): Boolean = sectionHeading(line) in certificationHeadings

	private fun isOtherSectionHeading(line: String): Boolean {
		val heading = sectionHeading(line) ?: return false
		return heading !in certificationHeadings
	}

	private fun String.containsNormalized(value: String): Boolean = normalized(this).contains(normalized(value))

	private fun normalized(value: String): String = value.lowercase().filter(Char::isLetterOrDigit)
}