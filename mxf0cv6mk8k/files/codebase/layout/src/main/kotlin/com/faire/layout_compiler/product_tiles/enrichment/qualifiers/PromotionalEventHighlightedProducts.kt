package com.faire.layout_compiler.product_tiles.enrichment.qualifiers

import jakarta.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class PromotionalEventHighlightedProducts
