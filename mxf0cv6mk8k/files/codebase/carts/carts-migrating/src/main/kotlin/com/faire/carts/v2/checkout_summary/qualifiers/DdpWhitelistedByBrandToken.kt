package com.faire.carts.v2.checkout_summary.qualifiers

import jakarta.inject.Qualifier

/**
 * Qualifier annotation for injecting the map of brand token to whether the brand is DDP-whitelisted.
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class DdpWhitelistedByBrandToken
