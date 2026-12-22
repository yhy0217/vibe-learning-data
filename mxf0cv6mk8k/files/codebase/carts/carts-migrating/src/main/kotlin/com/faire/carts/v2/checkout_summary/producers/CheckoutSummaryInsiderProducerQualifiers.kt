package com.faire.carts.v2.checkout_summary.producers

import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class CheckoutSummaryShowInsiderCheckoutUpsell

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class CheckoutSummaryInsiderCheckoutInformationMessage
