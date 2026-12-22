package com.faire.carts.producers

import com.faire.brands.producers.BrandMinimumsRetailerProducer
import com.faire.carts.producers.PaginatedBrandCartsProducer.PaginatedBrandCartsData
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.CurrentUser
import com.faire.enrichment.brands.producers.BrandMinimumOrderAmountProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FaireMoney
import org.joda.money.CurrencyUnit

@Dependency(BrandMinimumOrderAmountProducer::class)
@Dependency(BrandMinimumsRetailerProducer::class)
@Dependency(CartBrandsProducer::class)
@Dependency(EnrichmentBrandProducer::class)
internal interface CompositeBrandMinimumsProducer : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
        paginatedBrandCartsData: PaginatedBrandCartsData,
        @CurrentUser currencyUnit: CurrencyUnit,
    ): Map<Token<BRAND>, FaireMoney>
}
