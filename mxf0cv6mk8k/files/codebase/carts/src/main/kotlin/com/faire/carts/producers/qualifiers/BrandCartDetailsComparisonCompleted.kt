package com.faire.carts.producers.qualifiers

import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
internal annotation class BrandCartDetailsComparisonCompleted
