package com.faire.core.jobqueue.annotations

/**
 * Jobs that are not published inside of our backend code. Datascience directly publishes these into
 * SQS. Then we handle them in backend.
 */
@Target(AnnotationTarget.CLASS)
annotation class DataSciencePublishedJob
