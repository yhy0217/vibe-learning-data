package com.faire.carts.v2.checkout_summary.qualifiers

import jakarta.inject.Qualifier

/**
 * Qualifier annotation for injecting the set of brands in the cart that are DDP-whitelisted and whose shipment would
 * otherwise incur import duties, i.e. the brands for which we show an explicit $0 duties line in the order summary.
 */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class DdpCoveredDutiesBrandTokens
