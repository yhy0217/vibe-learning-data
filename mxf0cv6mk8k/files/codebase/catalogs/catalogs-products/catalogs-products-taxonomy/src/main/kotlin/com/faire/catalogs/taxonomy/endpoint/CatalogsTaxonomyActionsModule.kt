package com.faire.catalogs.taxonomy.endpoint

import com.faire.catalogs.products.endpoint.GetProductsVariationAttributesAction
import com.faire.catalogs.products.endpoint.UpdateProductVariationAttributesAction
import com.faire.catalogs.taxonomy.endpoint.GetProductFaireCategoryPathsAction
import com.faire.core.misk.inject.KAbstractModule
import misk.web.WebActionModule

internal object CatalogsTaxonomyActionsModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<ApplyPredictTaxonomyTypeAction>())
        install(WebActionModule.create<GetProductFaireCategoryPathsAction>())
        install(WebActionModule.create<GetRequirableProductAttributesAction>())
        install(WebActionModule.create<GetProductsVariationAttributesAction>())
        install(WebActionModule.create<SubmitBulkPredictTaxonomyAction>())
        install(WebActionModule.create<UpdateProductTaxonomyAttributeValuesRPCAction>())
        install(WebActionModule.create<UpdateProductVariationAttributesAction>())
    }
}
