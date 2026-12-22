package com.faire.layout.brand_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.BrandPageCarouselGate
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Supplies the template-only [BrandPageCarouselGate] for the control Brand Page producer graph.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
@RunOnRequestThread
internal class BrandPageTemplateCarouselGateProducer @Inject constructor() : Producer {
    @Produces
    fun produces(): BrandPageCarouselGate = BrandPageCarouselGate.TemplateOnly
}
