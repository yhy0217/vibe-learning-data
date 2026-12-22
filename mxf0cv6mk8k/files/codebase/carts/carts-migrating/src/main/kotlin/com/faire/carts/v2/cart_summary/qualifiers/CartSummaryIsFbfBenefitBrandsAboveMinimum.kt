package com.faire.carts.v2.cart_summary.qualifiers

import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class CartSummaryIsFbfBenefitBrandsAboveMinimum
