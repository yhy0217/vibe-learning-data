package com.faire.shop_integration.match

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.toId
import com.faire.shop_integration.SearchPosProductSummary
import com.faire.shop_integration.SearchPosProductVariantSummary
import com.faire.shop_integration.match.BrandPosCatalogSearcher.SearchResult
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionIdAndExternalIdAndNameAndPosLinkId

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal object SearchPosProductSummaryBuilder {
    fun build(
        productToImport: SearchResult,
        imageUrlById: Map<Id<DbPosImageV2>, String>,
        productOptionsById: Map<Id<DbPosProductOption>, PosProductOptionIdAndExternalIdAndNameAndPosLinkId>,
    ): SearchPosProductSummary {
        val productOptions = productToImport.productOptionIds
            .split(",")
            .map { it.toId<DbPosProductOption>() }
        return SearchPosProductSummary(
            externalId = productToImport.productExternalId,
            name = productToImport.productName,
            imageUrl = imageUrlById[productToImport.productImageId?.toId()],
            variants = productOptions
                .map { optionId ->
                    SearchPosProductVariantSummary(
                        externalId = productOptionsById[optionId]?.externalId,
                        name = productOptionsById[optionId]?.name,
                        sku = productOptionsById[optionId]?.sku,
                    )
                }
                .sortedBy { it.name },
        )
    }
}
