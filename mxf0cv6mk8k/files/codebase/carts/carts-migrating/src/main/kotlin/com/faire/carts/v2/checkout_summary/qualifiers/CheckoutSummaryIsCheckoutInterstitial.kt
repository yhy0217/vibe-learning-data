package com.faire.carts.v2.checkout_summary.qualifiers

import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class CheckoutSummaryIsCheckoutInterstitial
