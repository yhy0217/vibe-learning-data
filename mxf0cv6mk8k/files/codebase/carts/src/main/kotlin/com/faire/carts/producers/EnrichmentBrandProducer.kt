package com.faire.carts.producers

import com.faire.carts.v2.CartBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.enrichment.brands.EnrichmentBrand
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class EnrichmentBrandProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(cartBrands: Map<Token<BRAND>, CartBrand>): Map<Token<BRAND>, EnrichmentBrand> {
        return cartBrands.mapValues { (_, cartBrand) -> cartBrand.toEnrichmentBrand() }
    }
}
