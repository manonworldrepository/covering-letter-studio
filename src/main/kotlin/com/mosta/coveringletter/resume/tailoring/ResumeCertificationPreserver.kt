package com.mosta.coveringletter.resume.tailoring

internal object ResumeCertificationPreserver {
	private val credentialIndicator = Regex(
		"""\b(certified|certification|certifications|certificate|certificates|credential|credentials|licen[cs]e|licensed)\b|\bspring\s+professional\s+developer\b""",
		RegexOption.IGNORE_CASE
	)
	private val sourceFileHeader = Regex("""^[^:\n]+\.(?:pdf|docx|txt|text|md|csv|log):?$""", RegexOption.IGNORE_CASE)
	private val markdownHeading = Regex("^#{1,6}\\s+(.+?)\\s*#*\\s*$")
	private val bulletPrefix = Regex("^(?:[-*•●▪–]\\s*|[0-9]+[.)]\\s*)")
	private val certificateIdLine = Regex(
		"""^(?:[A-Za-z]+\s+\d{1,2},?\s+\d{4}\s+)?certificate\s*:\s*[A-Z0-9-]+$""",
		RegexOption.IGNORE_CASE
	)
	private val ocrPrefix = Regex("^[?¿]\\s*")
	private val trailingCertificateArtifact = Regex("""\s*[-–—]?\s*CERTIFICATE OF\s*$""", RegexOption.IGNORE_CASE)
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
		val cleanedResume = cleanGeneratedCertifications(generatedResume)
		val sourceCredentials = (extractCredentials(resume) + extractCredentials(supportingDocuments))
			.distinctBy(::normalized)
		if (sourceCredentials.isEmpty()) return cleanedResume

		val lines = cleanedResume.lines().toMutableList()
		val headerIndex = lines.indexOfFirst { isCertificationHeading(it) }
		val sectionEnd = if (headerIndex >= 0) {
			((headerIndex + 1) until lines.size).firstOrNull { isOtherSectionHeading(lines[it]) } ?: lines.size
		} else {
			-1
		}
		val existingSection = if (headerIndex >= 0) lines.subList(headerIndex + 1, sectionEnd).joinToString("\n") else ""
		val missingCredentials = sourceCredentials.filterNot { existingSection.containsNormalized(it) }
		if (missingCredentials.isEmpty()) return cleanedResume

		val credentialLines = missingCredentials.map { "- $it" }
		if (headerIndex < 0) {
			return cleanedResume.trimEnd() + "\n\nCERTIFICATIONS\n" + credentialLines.joinToString("\n")
		}

		lines.addAll(sectionEnd, credentialLines)
		return lines.joinToString("\n")
	}

	private fun cleanGeneratedCertifications(generatedResume: String): String {
		val lines = generatedResume.lines()
		val headerIndex = lines.indexOfFirst { isCertificationHeading(it) }
		if (headerIndex < 0) return generatedResume
		val sectionEnd = ((headerIndex + 1) until lines.size)
			.firstOrNull { isOtherSectionHeading(lines[it]) } ?: lines.size

		return lines.mapIndexedNotNull { index, line ->
			if (index <= headerIndex || index >= sectionEnd || line.isBlank()) {
				line
			} else {
				cleanCertificateLine(line)
			}
		}.joinToString("\n")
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
				cleanCertificateLine(line)?.let(credentials::add)
			}
		}

		return credentials.toList()
	}

	private fun cleanCertificateLine(line: String): String? {
		val trimmed = line.trim()
		val prefix = bulletPrefix.find(trimmed)?.value.orEmpty()
		val credential = trimmed.removePrefix(prefix)
			.replace(ocrPrefix, "")
			.replace(trailingCertificateArtifact, "")
			.trim()
		if (credential.isBlank() || isCertificateArtifact(credential)) return null
		return prefix + credential
	}

	private fun isCertificateArtifact(line: String): Boolean =
		certificateIdLine.matches(line) ||
		line.equals("English Certificate", ignoreCase = true) ||
		line.contains("has successfully completed", ignoreCase = true) ||
		line.contains("has earned level", ignoreCase = true) ||
		line.startsWith("Certificate of Completion", ignoreCase = true)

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