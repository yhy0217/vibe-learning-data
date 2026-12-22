package com.faire.catalogs.product_listing_quality.endpoint

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.Docs
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.service.criteria_config.ProductCriteriaSnapshotBuilder
import com.faire.catalogs.product_listing_quality.service.criteria_score.ListingQualityCriteriaScorer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.persistence.Transactor
import com.faire.proto.data.UserRole
import com.faire.proto.product_listing_quality.GetBrandListingQualityScoreResponse
import com.faire.webserver.ExtraMediaTypes
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class GetBrandListingQualityScoreAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val transactor: Transactor,
    private val productCriteriaSnapshotBuilder: ProductCriteriaSnapshotBuilder,
    private val listingQualityCriteriaScorer: ListingQualityCriteriaScorer,
) : WebAction {
    @Docs(
        """
    Returns the overall listing quality score for a brand and the number of products benefiting from
    improvement. Used to populate the summary header in the listing quality dashboard.
        """,
    )
    @Get("/api/catalogs/brand/products/listing-quality/{brand_token}/score")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, ExtraMediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.MAKER, UserRole.MAKER_EDITOR])
    @RequiredCapabilities([CapabilityEnum.MANAGE_CATALOG_PRODUCTS])
    fun getScore(
        @PathParam("brand_token") brandToken: String,
    ): GetBrandListingQualityScoreResponse {
        val sessionBrandToken = sessionDataProvider.getOrThrow().brandToken ?: throw unauthorized()
        if (sessionBrandToken.id != brandToken) throw unauthorized()
        val brandProducts = transactor.callReplicaReadOnly { session ->
            ProductQueries.findAllPublishedBrandProducts(session, sessionBrandToken)
        }
        val snapshots = brandProducts.associateWith { productCriteriaSnapshotBuilder.generateSnapshot(it) }
        return listingQualityCriteriaScorer.scoreBrand(snapshots)
    }
}
