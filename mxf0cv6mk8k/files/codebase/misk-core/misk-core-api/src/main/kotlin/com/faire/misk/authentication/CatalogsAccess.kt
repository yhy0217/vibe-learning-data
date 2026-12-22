package com.faire.misk.authentication

/**
 * Allow `catalogs` service to call this endpoint
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class CatalogsAccess
