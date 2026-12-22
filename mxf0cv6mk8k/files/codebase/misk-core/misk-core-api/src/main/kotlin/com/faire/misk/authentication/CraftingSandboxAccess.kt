package com.faire.misk.authentication

/**
 * Allow Crafting Sandboxes to access this endpoint
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class CraftingSandboxAccess
