package com.faire.layout.brand_page.producers.qualifiers

import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class ReturnRetrievalAndRankingDebugInfo
