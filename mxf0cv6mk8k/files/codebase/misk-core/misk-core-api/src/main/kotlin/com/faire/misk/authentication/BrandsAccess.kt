package com.faire.misk.authentication

/**
 * Allow `brands` service to access this endpoint.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class BrandsAccess
