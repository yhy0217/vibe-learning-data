package com.faire.carts.v2.checkout_summary

import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class CheckoutSummaryRecoverFromUnpaid

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class CheckoutSummaryIsFirstTimeInsiderSelected
