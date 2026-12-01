package com.mosta.coveringletter.aspects

import org.aspectj.lang.ProceedingJoinPoint
import org.aspectj.lang.annotation.Around
import org.aspectj.lang.annotation.Aspect
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

private val logger = LoggerFactory.getLogger(CloudStorageLoggingAspect::class.java)

@Aspect
@Component
class CloudStorageLoggingAspect {
	@Around("execution(* com.mosta.coveringletter.persistence.CloudStorageSyncService.onShutdown(..))")
	fun logUploadFailure(joinPoint: ProceedingJoinPoint): Any? {
		return try {
			joinPoint.proceed()
		} catch (exception: Exception) {
			logger.error("Cloud Storage archive upload failed during shutdown.", exception)
			null
		}
	}
}