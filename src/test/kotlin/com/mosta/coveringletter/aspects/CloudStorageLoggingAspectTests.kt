package com.mosta.coveringletter.aspects

import org.aspectj.lang.ProceedingJoinPoint
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy

class CloudStorageLoggingAspectTests {
	@Test
	fun `aspect handles cloud storage shutdown upload failures`() {
		val joinPoint = Proxy.newProxyInstance(
			ProceedingJoinPoint::class.java.classLoader,
			arrayOf(ProceedingJoinPoint::class.java)
		) { _, method, _ ->
			if (method.name == "proceed") throw IllegalStateException("upload failed")
			null
		} as ProceedingJoinPoint

		assertNull(CloudStorageLoggingAspect().logUploadFailure(joinPoint))
	}

	@Test
	fun `aspect advice targets cloud storage shutdown`() {
		val method = CloudStorageLoggingAspect::class.java.getDeclaredMethod(
			"logUploadFailure", ProceedingJoinPoint::class.java
		)
		val around = method.getAnnotation(org.aspectj.lang.annotation.Around::class.java)

		assertTrue(around.value.contains("CloudStorageSyncService.onShutdown"))
	}
}