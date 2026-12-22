package com.faire.misk.authentication

/**
 * Allow `crm` service to access this endpoint.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class CrmAccess
