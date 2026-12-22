package com.faire.misk.authentication

/**
 * Allow Terraform to access this endpoint
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class TerraformAccess
