package com.faire.misk.authentication

/**
 * Allow `carts` service to call this endpoint
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class CartsAccess
