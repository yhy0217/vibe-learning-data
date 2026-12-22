package com.faire.layout_compiler.product_tiles.producers

import com.faire.brand.promos.BrandPromoDescriptions.BrandPromoDescriptionsRetailer
import com.faire.brand.promos.LayoutBrandPromoCollectionService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BrandPromoCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutCatalogPromoCollectionsProducer @Inject constructor(
    private val brandPromoCollectionService: LayoutBrandPromoCollectionService,
) : Producer {
    @Produces
    fun produces(
        brandTokens: Set<Token<BRAND>>,
        brandPromoRetailer: BrandPromoDescriptionsRetailer?,
    ): Map<Token<BRAND>, List<BrandPromoCollection>> {
        return brandPromoCollectionService.getCatalogPromoCollectionsFromCache(brandPromoRetailer?.token, brandTokens)
    }
}
