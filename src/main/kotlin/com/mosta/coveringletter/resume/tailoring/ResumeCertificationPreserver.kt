package com.mosta.coveringletter.resume.tailoring

internal object ResumeCertificationPreserver {
	private data class SupportingDocumentText(val filename: String?, val text: String)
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
	private val certificateIdLabel = Regex(
		"""^certificate\s+(?:id|number|no\.?)\s*:?\s*(.*?)\s*$""",
		RegexOption.IGNORE_CASE
	)
	private val certificateIdValue = Regex("^[A-Fa-f0-9]{32,}$")
	private val supportingIssuer = Regex(
		"""^(?:issuer|issuing\s+organization|issuing\s+organisation|issued\s+by|awarded\s+by|provided\s+by|organization|organisation|provider)\s*:?\s*(.+?)\s*$""",
		RegexOption.IGNORE_CASE
	)
	private val supportingCompletionYear = Regex(
		"""^(?:(?:year\s+of\s+)?completion(?:\s+(?:date|year))?|(?:year\s+)?completed(?:\s+on)?|date\s+of\s+(?:completion|issue)|issued(?:\s+on)?|date\s+issued)\s*:?\s*.*?\b((?:19|20)\d{2})\b.*$""",
		RegexOption.IGNORE_CASE
	)
	private val supportingInlineCredential = Regex("""^(.+?)\s*\((.+),\s*((?:19|20)\d{2})\)$""")
	private val certificateCompletionStatement = Regex(
		"has successfully completed|following certification|certificate of completion",
		RegexOption.IGNORE_CASE
	)
	private val ocrPrefix = Regex("^[?¿�]\\s*")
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
		val sourceCredentials = (extractCredentials(resume) + extractSupportingDocumentCredentials(supportingDocuments))
			.distinctBy(::normalized)
		val lines = cleanedResume.lines().toMutableList()
		val headerIndex = lines.indexOfFirst { isCertificationHeading(it) }
		val sectionEnd = if (headerIndex >= 0) {
			((headerIndex + 1) until lines.size).firstOrNull { isOtherSectionHeading(lines[it]) } ?: lines.size
		} else {
			lines.size
		}
		val credentialLines = sourceCredentials.map { "- $it" }
		if (headerIndex < 0) {
			if (credentialLines.isEmpty()) return cleanedResume
			return cleanedResume.trimEnd() + "\n\nCERTIFICATIONS\n" + credentialLines.joinToString("\n")
		}

		if (credentialLines.isEmpty()) {
			return (lines.take(headerIndex) + lines.drop(sectionEnd))
				.joinToString("\n")
				.replace(Regex("\\n{3,}"), "\n\n")
				.trimEnd()
		}

		val replacement = lines.take(headerIndex + 1) + credentialLines +
			(if (sectionEnd < lines.size) listOf("") else emptyList()) + lines.drop(sectionEnd)
		return replacement.joinToString("\n")
	}

	fun cleanGeneratedCertifications(generatedResume: String): String {
		val lines = generatedResume.lines()
		val headerIndex = lines.indexOfFirst { isCertificationHeading(it) }
		if (headerIndex < 0) return generatedResume
		val sectionEnd = ((headerIndex + 1) until lines.size)
			.firstOrNull { isOtherSectionHeading(lines[it]) } ?: lines.size

		var awaitingCertificateIdValue = false
		return lines.mapIndexedNotNull { index, line ->
			if (index <= headerIndex || index >= sectionEnd || line.isBlank()) {
				line
			} else {
				val idLabel = certificateIdLabelValue(line)
				if (idLabel != null) {
					awaitingCertificateIdValue = idLabel.isBlank()
					null
				} else {
					val cleaned = cleanCertificateLine(line)
					if (awaitingCertificateIdValue) {
						awaitingCertificateIdValue = false
						if (cleaned != null && certificateIdValue.matches(withoutBulletPrefix(cleaned))) null else cleaned
					} else {
						cleaned
					}
				}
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

	private fun extractSupportingDocumentCredentials(source: String): List<String> =
		splitSupportingDocuments(source)
			.flatMap(::parseSupportingDocumentCredentials)
			.distinctBy(::normalized)

	private fun splitSupportingDocuments(source: String): List<SupportingDocumentText> {
		val documents = mutableListOf<SupportingDocumentText>()
		val current = mutableListOf<String>()
		var currentFilename: String? = null
		var foundFileHeader = false

		source.lineSequence().forEach { line ->
			if (sourceFileHeader.matches(cleanLine(line))) {
				foundFileHeader = true
				if (current.any(String::isNotBlank)) {
					documents += SupportingDocumentText(currentFilename, current.joinToString("\n"))
				}
				current.clear()
				currentFilename = cleanLine(line).removeSuffix(":").trim()
			} else {
				current += line
			}
		}
		if (current.any(String::isNotBlank)) {
			documents += SupportingDocumentText(currentFilename, current.joinToString("\n"))
		}
		return if (foundFileHeader) documents else listOf(SupportingDocumentText(null, source))
	}

	private fun parseSupportingDocumentCredentials(document: SupportingDocumentText): List<String> {
		val lines = document.text.lineSequence().map(::cleanLine).filter(String::isNotBlank).toList()
		val credentials = linkedSetOf<String>()
		val hasCertificateContext = document.filename?.let {
			Regex("certificate|certification|credential", RegexOption.IGNORE_CASE).containsMatchIn(it)
		} == true || lines.any { line ->
			certificateCompletionStatement.containsMatchIn(line) ||
			sectionHeading(line) in certificationHeadings
		}
		val inlineCredentials = lines.map { line -> line to parseInlineSupportingCredential(line, hasCertificateContext) }.toMap()
		inlineCredentials.values.filterNotNull().forEach(credentials::add)

		var inCertificationSection = false
		var expectingSubject = false
		val subjects = linkedSetOf<String>()
		val issuers = linkedSetOf<String>()
		val completionYears = linkedSetOf<String>()

		lines.forEach { line ->
			if (inlineCredentials[line] != null) return@forEach

			val heading = sectionHeading(line)
			if (heading != null) {
				inCertificationSection = heading in certificationHeadings
				return@forEach
			}

			val issuer = supportingIssuer.matchEntire(line)?.groupValues?.get(1)?.trim()?.trimEnd('.', ',')
			if (!issuer.isNullOrBlank()) {
				issuers += issuer
				return@forEach
			}

			val year = supportingCompletionYear.matchEntire(line)?.groupValues?.get(1)
			if (year != null) {
				completionYears += year
				return@forEach
			}

			if (certificateCompletionStatement.containsMatchIn(line)) {
				expectingSubject = true
				val inlineSubject = line.substringAfterLast(':', "").trim()
				if (inlineSubject.isNotBlank()) addSupportingSubject(inlineSubject, subjects)
				return@forEach
			}

			val cleaned = cleanCertificateLine(line) ?: return@forEach
			val subject = withoutBulletPrefix(cleaned)
			if (expectingSubject || inCertificationSection || credentialIndicator.containsMatchIn(subject)) {
				addSupportingSubject(subject, subjects)
				expectingSubject = false
			}
		}

		if (subjects.size == 1 && issuers.size == 1 && completionYears.size == 1) {
			credentials += "${subjects.single()} (${issuers.single()}, ${completionYears.single()})"
		}
		return credentials.toList()
	}

	private fun parseInlineSupportingCredential(line: String, hasCertificateContext: Boolean): String? {
		val cleaned = cleanCertificateLine(line) ?: return null
		val match = supportingInlineCredential.matchEntire(withoutBulletPrefix(cleaned)) ?: return null
		val subject = match.groupValues[1].trim()
		val issuer = match.groupValues[2].trim()
		val year = match.groupValues[3]
		if (subject.isBlank() || issuer.isBlank() ||
			(!hasCertificateContext && !credentialIndicator.containsMatchIn(subject))
		) return null
		return "$subject ($issuer, $year)"
	}

	private fun addSupportingSubject(value: String, subjects: MutableSet<String>) {
		val subject = value
			.replace(Regex("^(?:certification|certificate(?: of completion)?)\\s*[:–—-]\\s*", RegexOption.IGNORE_CASE), "")
			.replace(trailingCertificateArtifact, "")
			.trim()
		if (subject.isNotBlank() && !isCertificateArtifact(subject)) subjects += subject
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
		certificateIdLabel.matches(line) ||
		certificateIdValue.matches(line) ||
		line.equals("English Certificate", ignoreCase = true) ||
		line.contains("has successfully completed", ignoreCase = true) ||
		line.contains("has earned level", ignoreCase = true) ||
		line.startsWith("Certificate of Completion", ignoreCase = true)

	private fun certificateIdLabelValue(line: String): String? {
		val withoutPrefix = withoutBulletPrefix(line.trim()).replace(ocrPrefix, "").trim()
		return certificateIdLabel.matchEntire(withoutPrefix)?.groupValues?.get(1)
	}

	private fun withoutBulletPrefix(line: String): String = line.removePrefix(bulletPrefix.find(line)?.value.orEmpty()).trim()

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

	private fun normalized(value: String): String = value.lowercase().filter(Char::isLetterOrDigit)
}