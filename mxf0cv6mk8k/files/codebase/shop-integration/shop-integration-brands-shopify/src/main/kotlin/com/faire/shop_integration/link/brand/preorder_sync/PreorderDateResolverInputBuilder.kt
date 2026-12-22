package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.persistence.Id
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.link.brand.preorder_sync.date.BrandLocale
import com.faire.shop_integration.link.brand.preorder_sync.date.FaireOptionPreorderDates
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderDateResolverInput
import com.faire.shop_integration.link.brand.preorder_sync.date.ProductOptionDateSourceFields
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption

internal object PreorderDateResolverInputBuilder {
    /**
     * Options come out in the order of [signalFields]' variants. Faire dates are null because options being
     * created are not on Faire yet.
     */
    fun buildFromNewProductOptions(
        signalFields: ProductPreorderSignalFields,
        preorderPosProductOptionIds: Set<Id<DbPosProductOption>>,
        preorderDateSettings: PreorderDateSettings,
        brandLocale: BrandLocale,
    ): PreorderDateResolverInput {
        return build(
            signalFields = signalFields,
            faireOptionPreorderDatesByPosProductOptionId = preorderPosProductOptionIds.associateWith { null },
            preorderDateSettings = preorderDateSettings,
            brandLocale = brandLocale,
        )
    }

    /**
     * For preorder options already on Faire. [faireOptionsByPosProductOptionId] holds every option to
     * resolve, as Faire has it now, so an option that is already a preorder there keeps its fields when Shopify has no
     * usable ship date for it. Options come out in the order of [signalFields]' variants.
     */
    fun buildFromExistingProductOptions(
        signalFields: ProductPreorderSignalFields,
        faireOptionsByPosProductOptionId: Map<Id<DbPosProductOption>, InternalProductOption>,
        preorderDateSettings: PreorderDateSettings,
        brandLocale: BrandLocale,
    ): PreorderDateResolverInput {
        return build(
            signalFields = signalFields,
            faireOptionPreorderDatesByPosProductOptionId = faireOptionsByPosProductOptionId
                .mapValues { (_, faireOption) -> FaireOptionPreorderDatesReader.read(faireOption) },
            preorderDateSettings = preorderDateSettings,
            brandLocale = brandLocale,
        )
    }

    private fun build(
        signalFields: ProductPreorderSignalFields,
        faireOptionPreorderDatesByPosProductOptionId: Map<Id<DbPosProductOption>, FaireOptionPreorderDates?>,
        preorderDateSettings: PreorderDateSettings,
        brandLocale: BrandLocale,
    ): PreorderDateResolverInput {
        return PreorderDateResolverInput(
            productOptions = signalFields.variants
                .filter { it.posProductOptionId in faireOptionPreorderDatesByPosProductOptionId }
                .map { variantSignalFields ->
                    ProductOptionDateSourceFields(
                        productSignalFields = signalFields,
                        productOptionSignalFields = variantSignalFields,
                        faireOptionPreorderDates =
                        faireOptionPreorderDatesByPosProductOptionId[variantSignalFields.posProductOptionId],
                    )
                },
            brandPreorderKeywords = preorderDateSettings.brandPreorderKeywords,
            brandLocale = brandLocale,
            missingShipWindowFallback = preorderDateSettings.missingShipWindowFallback,
            orderDeadlineRule = preorderDateSettings.orderDeadlineRule,
        )
    }
}
