package com.mosta.coveringletter.appliedjobs

import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException

object AppliedJobsPdfPageSelection {
	private val supportedPageSizes = setOf(10, 25, 50, 100)

	fun select(jobs: List<AppliedJob>, page: Int?, pageSize: Int?): List<AppliedJob> {
		if (page == null && pageSize == null) return jobs
		if (page == null || pageSize == null || page < 1 || pageSize !in supportedPageSizes) {
			throw ResponseStatusException(HttpStatus.BAD_REQUEST, "A valid page and page size are required")
		}

		val pageCount = ((jobs.size + pageSize - 1) / pageSize).coerceAtLeast(1)
		val selectedPage = page.coerceAtMost(pageCount)
		return jobs.drop((selectedPage - 1) * pageSize).take(pageSize)
	}
}