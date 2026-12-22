package com.faire.misk.authentication

/**
 * Allow Jenkins to access this endpoint
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class JenkinsAccess
