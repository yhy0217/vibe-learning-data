package com.faire.catalogs.product_listing_quality.endpoint

import com.faire.api.common.toValidatedToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.DescriptionRecommendationService
import com.faire.catalogs.proto.CatalogsRPCServiceGetDescriptionGenerationStatusBlockingServer
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.BackendAccess
import com.faire.proto.product_listing_quality.GetRecommendationGenerationStatusRequest
import com.faire.proto.product_listing_quality.GetRecommendationGenerationStatusResponse
import com.faire.webserver.Deadline
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.actions.WebAction
import java.util.concurrent.TimeUnit

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class GetDescriptionGenerationStatusAction @Inject constructor(
    private val descriptionRecommendationService: DescriptionRecommendationService,
) : WebAction,
    CatalogsRPCServiceGetDescriptionGenerationStatusBlockingServer {

    @BackendAccess
    @Deadline(1, TimeUnit.MINUTES)
    @LogRequest
    override fun GetDescriptionGenerationStatus(
        request: GetRecommendationGenerationStatusRequest,
    ): GetRecommendationGenerationStatusResponse {
        val productToken = requireRequestNotNull(request.productToken?.toValidatedToken<PRODUCT>()) {
            "productToken"
        }
        val status = descriptionRecommendationService.getGenerationStatus(productToken)
        return GetRecommendationGenerationStatusResponse(status = status)
    }
}
