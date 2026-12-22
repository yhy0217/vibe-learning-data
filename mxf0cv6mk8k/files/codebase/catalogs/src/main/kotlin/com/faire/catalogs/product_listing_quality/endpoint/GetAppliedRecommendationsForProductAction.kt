package com.faire.catalogs.product_listing_quality.endpoint

import com.faire.api.Docs
import com.faire.api.common.toValidatedRequiredToken
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.proto.CatalogsRPCServiceGetAppliedRecommendationsForProductBlockingServer
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.persistence.Transactor
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.product.ProductOwnershipChecker
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.OFFLINE
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource.REAL_TIME
import com.faire.proto.data.UserRole
import com.faire.proto.product_listing_quality.GetAppliedRecommendationsForProductRequest
import com.faire.proto.product_listing_quality.GetAppliedRecommendationsForProductResponse
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.Source
import com.faire.testing.OpenForTesting
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@OpenForTesting
internal class GetAppliedRecommendationsForProductAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val productOwnershipChecker: ProductOwnershipChecker,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : WebAction,
    CatalogsRPCServiceGetAppliedRecommendationsForProductBlockingServer {

    @Docs("Returns all recommendations that have been applied to the product.")
    @Get(
        "/api/catalogs/brands/{brand_token}/product-listing-quality-recommendations/" +
            "products/{product_token}/applied-recommendations",
    )
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(Priority.NORMAL)
    fun getAppliedRecommendationsForProduct(
        @PathParam("brand_token") brandTokenString: String,
        @PathParam("product_token") productTokenString: String,
        // If set, only recommendations from this source will be returned
        @QueryParam("source") source: Source?,
        // If set, only recommendations of this type will be returned
        @QueryParam("type") type: ProductListingQualityRecommendation.Type?,
    ): GetAppliedRecommendationsForProductResponse {
        val brandToken = brandTokenString.toValidatedRequiredToken<BRAND>()
        val productToken = productTokenString.toValidatedRequiredToken<PRODUCT>()
        val sessionData = sessionDataProvider.getOrThrow()
        sessionData.checkUserOfBrand(brandToken)
        productOwnershipChecker.checkProductOwner(sessionData, productToken)

        val recommendations = transactor.callReplicaReadOnly { session ->
            ProductListingQualityRecommendationQueries.findAppliedByProductToken(
                session = session,
                productToken = productToken,
                type = type,
                source = source?.toInternal(),
            ).map { wireAdapter.toWire(it) }
        }
        return GetAppliedRecommendationsForProductResponse(recommendations = recommendations)
    }

    @BackendAccess
    @UserSession(allowedRoles = [UserRole.MAKER])
    @EndpointPriority(Priority.NORMAL)
    @LogRequest
    override fun GetAppliedRecommendationsForProduct(
        request: GetAppliedRecommendationsForProductRequest,
    ): GetAppliedRecommendationsForProductResponse {
        return getAppliedRecommendationsForProduct(
            brandTokenString = requireRequestNotNull(request.brandToken) { "brandToken" },
            productTokenString = requireRequestNotNull(request.productToken) { "productToken" },
            source = request.source,
            type = request.type,
        )
    }
}

private fun Source.toInternal(): ProductListingQualityRecommendationCreationSource? {
    return when (this) {
        Source.SOURCE_UNKNOWN -> null
        Source.OFFLINE -> OFFLINE
        Source.REAL_TIME -> REAL_TIME
    }
}
