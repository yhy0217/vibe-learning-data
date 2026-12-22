package com.faire.carts.v2.checkout_summary.qualifiers

import jakarta.inject.Qualifier

/**
 * Qualifier annotation for injecting the set of brand tokens eligible for guaranteed DTF.
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class UpfrontDtfBrandTokens
