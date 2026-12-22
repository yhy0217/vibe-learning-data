package com.faire.catalogs.product_listing_quality.endpoint

import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.product_listing_quality.service.criteria_config.ProductCriteriaSnapshotBuilder
import com.faire.catalogs.product_listing_quality.service.criteria_score.ListingQualityCriteriaScorer
import com.faire.common.toToken
import com.faire.core.logging.DoNotLogRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.DetectIssuesForProductRequest
import com.faire.proto.data.UserRole
import com.faire.proto.product_listing_quality.GetCriteriaForProductResponse
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.PathParam
import misk.web.Post
import misk.web.RequestBody
import misk.web.RequestContentType
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class CalculateScoreForProductAction @Inject constructor(
    private val productCriteriaSnapshotBuilder: ProductCriteriaSnapshotBuilder,
    private val listingQualityCriteriaScorer: ListingQualityCriteriaScorer,
) : WebAction {
    @Docs(
        """
    Dynamically calculates listing quality criteria for a single product given its current listing
    info (including taxonomy attribute values). Analogous to detect-issues but returns criteria-
    level detail with scores and messaging instead of raw issue types.
        """,
    )
    @Post("/api/catalogs/brand/products/listing-quality/{product_token}/calculate-score")
    @RequestContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    @DoNotLogRequest
    fun calculateScore(
        @PathParam("product_token") productToken: String,
        @RequestBody request: DetectIssuesForProductRequest,
    ): GetCriteriaForProductResponse {
        requireNotNull(request.listingInfo) { "listingInfo is required to calculate criteria scores" }
        val listingInfo = request.listingInfo!!
        val snapshot = productCriteriaSnapshotBuilder.generateSnapshot(listingInfo)
        return listingQualityCriteriaScorer.scoreListingInfo(productToken.toToken(), snapshot)
            ?: GetCriteriaForProductResponse(null)
    }
}
