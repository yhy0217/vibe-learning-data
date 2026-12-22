package com.faire.misk.authentication

/**
 * Allow backend-monolith to access this endpoint.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class BackendAccess
