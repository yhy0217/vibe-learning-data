package com.faire.brand.header.producer_qualifiers

import jakarta.inject.Qualifier
import kotlin.annotation.AnnotationRetention.RUNTIME

@Qualifier
@Retention(RUNTIME)
annotation class HasCurrentOrUpcomingMarketPromotion
