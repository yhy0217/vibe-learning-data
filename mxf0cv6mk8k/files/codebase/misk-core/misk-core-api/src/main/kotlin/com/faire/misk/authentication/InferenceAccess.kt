package com.faire.misk.authentication

/**
 * Allow `inference` service to access this endpoint.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class InferenceAccess
