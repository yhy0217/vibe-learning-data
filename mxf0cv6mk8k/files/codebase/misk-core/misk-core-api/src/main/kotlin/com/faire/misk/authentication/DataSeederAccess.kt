package com.faire.misk.authentication

/**
 * Allows the data-seeder service to access protected persistence admin endpoints.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class DataSeederAccess
