package com.faire.misk.authentication

/**
 * Allow `layout` service to call this endpoint
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class LayoutAccess
