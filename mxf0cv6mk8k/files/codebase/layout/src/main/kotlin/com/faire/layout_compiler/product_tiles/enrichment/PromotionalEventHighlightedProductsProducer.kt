package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.protos.strictSingleBrandFundedShopwidePromoOrNull
import com.faire.enrichment.products.ProductPreorderabilityInfo
import com.faire.enrichment.products.producers.LeanProductTileProducer.IncludeMarketBadge
import com.faire.enrichment.products.producers.LeanProductTileProducer.PromotionalBrands
import com.faire.enrichment.products.producers.MarketHighlightedProductResolver
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.BrandPromoCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class PromotionalEventHighlightedProductsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        productPreorderabilityInfo: List<ProductPreorderabilityInfo>,
        catalogPromotionsByBrandToken: Map<Token<BRAND>, List<BrandPromoCollection>>,
        @PromotionalBrands highlightedForEventBrandTokens: Set<Token<BRAND>>,
        @IncludeMarketBadge shouldIncludeMarketBadge: Boolean,
    ): Set<Token<PRODUCT>> {
        return productPreorderabilityInfo
            .filter { preorderability ->
                MarketHighlightedProductResolver.isHighlightedProductForMarkets(
                    brandToken = preorderability.brandToken,
                    brandFundedPromo = catalogPromotionsByBrandToken[preorderability.brandToken]
                        ?.strictSingleBrandFundedShopwidePromoOrNull(),
                    preorderability = preorderability,
                    highlightedForEventBrandTokens = highlightedForEventBrandTokens,
                    shouldIncludeMarketBadge = shouldIncludeMarketBadge,
                )
            }
            .mapTo(mutableSetOf()) { it.token }
    }
}
