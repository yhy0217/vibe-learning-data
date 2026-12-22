package com.faire.misk.authentication

/**
 * Allow `shipping` service to access this endpoint.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class ShippingAccess
