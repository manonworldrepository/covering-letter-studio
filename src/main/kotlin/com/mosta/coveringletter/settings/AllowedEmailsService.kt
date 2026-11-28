package com.mosta.coveringletter.settings

import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption

@Service
class AllowedEmailsService(
	@Value("\${coverletter.security.allowed-emails:}") private val configuredEmailsProperty: String,
	@Value("\${coverletter.security.admin-email:}") private val configuredAdminEmailProperty: String = "",
	@Value("\${coverletter.security.admin-emails:}") private val configuredAdminEmailsProperty: String = ""
) {
	internal var envFile: Path = Paths.get(".env").toAbsolutePath().normalize()
	private val defaultEnvFile = Paths.get(".env").toAbsolutePath().normalize()
	private val setupLock = Any()

	fun allowedEmails(): Set<String> = config().emails

	fun adminEmails(): Set<String> = config().adminEmails

	fun adminEmail(): String? = adminEmails().firstOrNull()

	fun isAdmin(email: String): Boolean = email.trim().lowercase() in adminEmails()

	fun requireAdmin(email: String) {
		if (!isAdmin(email)) throw ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator access is required.")
	}

	private fun config(): AllowedAccountConfig {
		val stored = readAccessConfig()
		if (stored != null) return stored
		val env = readEnv()
		val emails = parseEmails(configuredEmailsProperty)
			.ifEmpty { parseEmails(env["ALLOWED_EMAILS"].orEmpty()) }
		val admins = env["ADMIN_EMAILS"]?.takeIf(String::isNotBlank)
			?: env["ADMIN_EMAIL"]?.takeIf(String::isNotBlank)
			?: configuredAdminEmailsProperty.takeIf(String::isNotBlank)
			?: configuredAdminEmailProperty.takeIf(String::isNotBlank)
			?: System.getenv("ADMIN_EMAILS")
			?: System.getenv("ADMIN_EMAIL")
		return AllowedAccountConfig(emails, normalizeAdmins(admins, emails))
	}

	private fun parseEmails(value: String): Set<String> = value.split(',')
			.map { it.trim().lowercase() }
			.filter { it.isNotBlank() && it != PLACEHOLDER_EMAIL }
			.toSet()

	fun isConfigured(): Boolean = allowedEmails().isNotEmpty()

	fun allows(email: String): Boolean = email.trim().lowercase() in allowedEmails()

	fun save(requestedEmails: String, requestedAdminEmails: String? = null) {
		synchronized(setupLock) {
			if (isConfigured()) {
				throw ResponseStatusException(HttpStatus.NOT_FOUND)
			}

			persist(requestedEmails, requestedAdminEmails)
		}
	}

	fun update(
		requestedEmails: String,
		requestedAdminEmails: String? = null
	): Set<String> {
		synchronized(setupLock) {
			ensureConfiguredForUpdate()

			return persist(requestedEmails, requestedAdminEmails).emails
		}
	}

	fun validateUpdate(
		requestedEmails: String,
		requestedAdminEmails: String? = null
	): Set<String> = synchronized(setupLock) {
		ensureConfiguredForUpdate()
		normalizeConfig(requestedEmails, requestedAdminEmails).emails
	}

	fun reset(preservedModel: String) {
		synchronized(setupLock) {
			val currentValues = readEnv()
			val lines = listOf("GOOGLE_CLIENT_ID", "GOOGLE_CLIENT_SECRET")
				.mapNotNull { name -> currentValues[name]?.let { "$name=$it" } }
				.toMutableList()
			lines.add("GEMINI_MODEL=$preservedModel")
			writeEnv(lines)
			val emptyConfig = AllowedAccountConfig(emptySet(), emptySet())
			writeAccessConfig(emptyConfig)
		}
	}

	private fun persist(
		requestedEmails: String,
		requestedAdminEmails: String?
	): AllowedAccountConfig {
		val config = normalizeConfig(requestedEmails, requestedAdminEmails)
		writeEnv(config.emails.joinToString(","), config.adminEmails.joinToString(","))
		writeAccessConfig(config)
		return config
	}

	private fun normalizeConfig(
		requestedEmails: String,
		requestedAdminEmails: String?
	): AllowedAccountConfig {
		val emails = requestedEmails.split(',').map { it.trim().lowercase() }
		if (requestedEmails.length > MAX_EMAILS_LENGTH || emails.isEmpty() || emails.size > MAX_EMAIL_COUNT ||
			emails.any { !EMAIL_PATTERN.matches(it) }
		) {
			throw ResponseStatusException(
				HttpStatus.BAD_REQUEST,
				"Enter one or more valid email addresses, separated by commas."
			)
		}

		val distinctEmails = emails.distinct().toSet()
		val admins = normalizeAdmins(requestedAdminEmails, distinctEmails)
		if (admins.isEmpty() || admins.any { it !in distinctEmails }) {
			throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Select at least one allowed email address as an admin.")
		}
		return AllowedAccountConfig(distinctEmails, admins)
	}

	private fun normalizeAdmins(requestedAdminEmails: String?, emails: Set<String>): Set<String> {
		if (requestedAdminEmails == null) return emails.firstOrNull()?.let(::setOf).orEmpty()
		return requestedAdminEmails.split(',').map { it.trim().lowercase() }.filter(String::isNotBlank).toSet()
	}

	private fun ensureConfiguredForUpdate() {
		if (!isConfigured()) {
			throw ResponseStatusException(HttpStatus.NOT_FOUND)
		}
	}

	private fun readEnv(): Map<String, String> {
		if (!Files.exists(envFile)) return emptyMap()
		return Files.readAllLines(envFile).mapNotNull { line ->
			val match = ENV_LINE.matchEntire(line.removePrefix("\uFEFF")) ?: return@mapNotNull null
			val value = match.groupValues[2].trim().removeSurrounding("\"").removeSurrounding("'")
			match.groupValues[1] to value
		}.toMap()
	}

	private fun accessConfigFile(): Path = if (envFile == defaultEnvFile) {
		Paths.get(".data", ".account-access").toAbsolutePath().normalize()
	} else {
		(envFile.parent ?: Paths.get(".data")).resolve(".account-access")
	}

	private fun readAccessConfig(): AllowedAccountConfig? {
		val file = accessConfigFile()
		if (!Files.isRegularFile(file)) return null
		val values = Files.readAllLines(file).mapNotNull { line ->
			val match = ENV_LINE.matchEntire(line) ?: return@mapNotNull null
			match.groupValues[1] to match.groupValues[2].trim()
		}.toMap()
		val emails = parseEmails(values["ALLOWED_EMAILS"].orEmpty())
		val configuredAdmins = values["ADMIN_EMAILS"]?.takeIf(String::isNotBlank) ?: values["ADMIN_EMAIL"]
		val admins = normalizeAdmins(configuredAdmins, emails).intersect(emails)
		return AllowedAccountConfig(emails, admins.ifEmpty { emails.firstOrNull()?.let(::setOf).orEmpty() })
	}

	private fun writeEnv(value: String, adminEmails: String) {
		val lines = if (Files.exists(envFile)) Files.readAllLines(envFile).toMutableList() else mutableListOf()
		setEnvValue(lines, "ALLOWED_EMAILS", value)
		setEnvValue(lines, "ADMIN_EMAILS", adminEmails)
		setEnvValue(lines, "ADMIN_EMAIL", adminEmails.substringBefore(','))
		writeEnv(lines)
	}

	private fun writeAccessConfig(config: AllowedAccountConfig) {
		val file = accessConfigFile()
		Files.createDirectories(file.parent)
		val lines = mutableListOf("ALLOWED_EMAILS=${config.emails.joinToString(",")}")
		if (config.adminEmails.isNotEmpty()) lines.add("ADMIN_EMAILS=${config.adminEmails.joinToString(",")}")
		config.adminEmails.firstOrNull()?.let { lines.add("ADMIN_EMAIL=$it") }
		val temporary = Files.createTempFile(file.parent, ".account-access-", ".tmp")
		try {
			Files.write(temporary, lines)
			try {
				Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
			} catch (_: java.nio.file.AtomicMoveNotSupportedException) {
				Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING)
			}
		} finally {
			Files.deleteIfExists(temporary)
		}
	}

	private fun setEnvValue(lines: MutableList<String>, name: String, value: String) {
		val index = lines.indexOfFirst { ENV_LINE.matchEntire(it.removePrefix("\uFEFF"))?.groupValues?.get(1) == name }
		val line = "$name=$value"
		if (index >= 0) lines[index] = line else lines.add(line)
	}

	private fun removeEnvValue(lines: MutableList<String>, name: String) {
		lines.removeAll { ENV_LINE.matchEntire(it.removePrefix("\uFEFF"))?.groupValues?.get(1) == name }
	}

	private fun writeEnv(lines: List<String>) {
		Files.createDirectories(envFile.parent)
		val temporary = Files.createTempFile(envFile.parent, ".env-", ".tmp")
		try {
			Files.write(temporary, lines)
			try {
				Files.move(
					temporary,
					envFile,
					java.nio.file.StandardCopyOption.REPLACE_EXISTING,
					java.nio.file.StandardCopyOption.ATOMIC_MOVE
				)
			} catch (_: java.nio.file.AtomicMoveNotSupportedException) {
				Files.move(temporary, envFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
			}
		} finally {
			Files.deleteIfExists(temporary)
		}
	}

	private companion object {
		const val PLACEHOLDER_EMAIL = "your.email@gmail.com"
		const val MAX_EMAIL_COUNT = 50
		const val MAX_EMAILS_LENGTH = 4096
		val ENV_LINE = Regex("^\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*(.*)\\s*$")
		val EMAIL_PATTERN = Regex(
			"^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+$"
		)
	}
}

private data class AllowedAccountConfig(val emails: Set<String>, val adminEmails: Set<String>)