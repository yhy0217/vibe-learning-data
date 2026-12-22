package com.faire.catalogs.product_listing_quality.endpoint

import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.product_listing_quality.service.criteria_config.ProductCriteriaSnapshotBuilder
import com.faire.catalogs.product_listing_quality.service.criteria_score.ListingQualityCriteriaScorer
import com.faire.common.toToken
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.proto.product_listing_quality.ListCriteriaForProductsRequest
import com.faire.proto.product_listing_quality.ListCriteriaForProductsResponse
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ListCriteriaForProductsAction @Inject constructor(
    private val productCriteriaSnapshotBuilder: ProductCriteriaSnapshotBuilder,
    private val listingQualityCriteriaScorer: ListingQualityCriteriaScorer,
) : WebAction {
    @Docs(
        """
    Returns per-product listing quality criteria, including the overall score, per-field criteria
    status, and actionable messaging for each criterion. Analogous to list-for-products but returns
    criteria-level detail instead of issue types.
        """,
    )
    @Post("/api/catalogs/brand/products/listing-quality/list-criteria-for-products")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @LogRequest
    fun listCriteriaForProducts(
        @RequestBody request: ListCriteriaForProductsRequest,
    ): ListCriteriaForProductsResponse {
        val snapshots = request.productTokens.associate { productToken ->
            productToken to productCriteriaSnapshotBuilder.generateSnapshot(productToken.toToken())
        }
        val productCriteriaMetrics = request.productTokens.mapNotNull { productToken ->
            val snapshot = snapshots[productToken] ?: return@mapNotNull null
            listingQualityCriteriaScorer.score(productToken.toToken(), snapshot)?.productCriteriaMetrics
        }
        return ListCriteriaForProductsResponse(
            metrics = productCriteriaMetrics,
        )
    }
}
