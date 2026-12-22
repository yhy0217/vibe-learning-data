package com.faire.core.jobqueue.annotations

/**
 * Jobs that are published by the backend but handled by external systems (like Data Science).
 * These jobs require a minimal no-op handler in the backend to satisfy SQS queue requirements,
 * but the actual processing is done by external consumers.
 */
@Target(AnnotationTarget.CLASS)
annotation class DataScienceHandledJob
