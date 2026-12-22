package com.faire.misk.authentication

/**
 * Allow `shop-integration` service to access this endpoint.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class ShopIntegrationAccess
