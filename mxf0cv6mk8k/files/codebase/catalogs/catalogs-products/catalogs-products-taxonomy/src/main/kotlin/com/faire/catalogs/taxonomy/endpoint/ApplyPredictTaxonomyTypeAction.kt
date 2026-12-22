package com.faire.catalogs.taxonomy.endpoint

import com.faire.catalogs.products.taxonomy_predictor.service.ProductTaxonomyTypeUpdater
import com.faire.catalogs.proto.ApplyPredictedTaxonomyTypeRequest
import com.faire.catalogs.proto.ApplyPredictedTaxonomyTypeResponse
import com.faire.catalogs.proto.CatalogsRPCServiceMigratingApisApplyPredictedTaxonomyTypeBlockingServer
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.product.ProductCreationSource
import com.faire.products.taxonomy_predictor.TaxonomyTypePredictionProduct
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
@OpenForTesting
internal class ApplyPredictTaxonomyTypeAction @Inject constructor(
    private val productTaxonomyTypeUpdater: ProductTaxonomyTypeUpdater,
) : WebAction, CatalogsRPCServiceMigratingApisApplyPredictedTaxonomyTypeBlockingServer {
    @BackendAccess
    @LogRequest
    override fun ApplyPredictedTaxonomyType(
        request: ApplyPredictedTaxonomyTypeRequest,
    ): ApplyPredictedTaxonomyTypeResponse {
        return ApplyPredictedTaxonomyTypeResponse(
            retry = productTaxonomyTypeUpdater.applyPredictedTaxonomyType(
                product = TaxonomyTypePredictionProduct(
                    token = request.productToken?.toToken(),
                    name = request.name,
                    description = request.description,
                    taxonomyType = request.taxonomyType,
                    brandToken = request.brandToken!!.toToken<BRAND>(),
                    hasUserDefinedTaxonomyType = request.hasUserDefinedTaxonomyType!!,
                    imageUrl = request.imageUrl,
                ),
                productCreationSource = ProductCreationSource.fromProto(request.productCreationSource!!),
            ).retry,
        )
    }
}
