package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.shop_integration.SearchShopifyMissingDraftsRequest
import com.faire.shop_integration.SearchShopifyMissingDraftsResponse
import com.faire.shop_integration.ShopifyMissingDraftsSummaryResponse
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries.MissingDraftProductOptionRow
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid.Type
import com.faire.shop_integration.syncpos.shopify.collection.ShopifyCollectionProductRankQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.Duration

private const val MAX_MISSING_DRAFT_OPTION_ROWS = 2000
private const val MAX_THUMBNAIL_URLS = 3
private const val THUMBNAIL_LOOKUP_CHUNK_SIZE = 500
private val KEEP_DISMISSAL_RESURFACE_WINDOW: Duration = Duration.standardDays(14)

@Singleton
@TagProductArea(ProductArea.SHOPIFY_BESTSELLER_NUDGE)
internal class ShopifyMissingDraftsService @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) {
    fun search(
        brandToken: Token<BRAND>,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        brandLinkId: Id<DbBrandLink>,
        nameQuery: String?,
        sortBy: SearchShopifyMissingDraftsRequest.SortBy?,
        pageNumber: Int,
        pageSize: Int,
    ): SearchShopifyMissingDraftsResponse {
        return transactor.callPrimaryReadOnly { session ->
            val rows = loadMissingDraftProductOptionRows(session, brandToken, brandLinkId)
            val positionByExternalId = loadRankPositionsByExternalId(session, brandLinkToken)

            MissingDraftProductsPageAssembler.assemble(
                rows = rows,
                positionByExternalId = positionByExternalId,
                nameQuery = nameQuery,
                sortBy = sortBy,
                pageNumber = pageNumber,
                pageSize = pageSize,
            )
        }
    }

    fun summary(
        brandToken: Token<BRAND>,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        brandLinkId: Id<DbBrandLink>,
    ): ShopifyMissingDraftsSummaryResponse {
        return transactor.callPrimaryReadOnly { session ->
            val positionByExternalId = loadRankPositionsByExternalId(session, brandLinkToken)
            val keepDismissalCutoff = keepDismissalCutoff()

            val totalProductCount = BrandProductOptionMatchQueries
                .countMatchedDraftProductsForMissingDraftsNudge(
                    session = session,
                    brandToken = brandToken,
                    brandLinkId = brandLinkId,
                    keepDismissalCutoff = keepDismissalCutoff,
                )

            val bestsellerExternalIds = positionByExternalId
                .filterValues { it < MissingDraftProductsPageAssembler.BESTSELLER_RANK_THRESHOLD }
                .keys
            val bestsellerCount = BrandProductOptionMatchQueries
                .countMatchedDraftProductsForMissingDraftsNudge(
                    session = session,
                    brandToken = brandToken,
                    brandLinkId = brandLinkId,
                    keepDismissalCutoff = keepDismissalCutoff,
                    posProductExternalIds = bestsellerExternalIds,
                )

            ShopifyMissingDraftsSummaryResponse(
                totalProductCount = totalProductCount.toInt(),
                bestsellerCount = bestsellerCount.toInt(),
                productThumbnailUrls = topRankedThumbnailUrls(
                    session = session,
                    brandToken = brandToken,
                    brandLinkId = brandLinkId,
                    keepDismissalCutoff = keepDismissalCutoff,
                    positionByExternalId = positionByExternalId,
                ),
            )
        }
    }

    /**
     * Resolves up to [MAX_THUMBNAIL_URLS] thumbnails from the top-ranked qualifying draft products. External ids are
     * walked in ascending rank order and resolved in chunks so we only load as many products as needed to fill the
     * thumbnails, rather than the brand's full draft catalog.
     */
    private fun topRankedThumbnailUrls(
        session: ReadSession,
        brandToken: Token<BRAND>,
        brandLinkId: Id<DbBrandLink>,
        keepDismissalCutoff: DateTime,
        positionByExternalId: Map<String, Int>,
    ): List<String> {
        if (positionByExternalId.isEmpty()) {
            return listOf()
        }

        val externalIdsByRank = positionByExternalId.entries.sortedBy { it.value }.map { it.key }
        val thumbnailUrls = mutableListOf<String>()
        val seenProductTokens = mutableSetOf<Token<PRODUCT>>()

        for (externalIdChunk in externalIdsByRank.chunked(THUMBNAIL_LOOKUP_CHUNK_SIZE)) {
            val imageByExternalId = BrandProductOptionMatchQueries
                .findMatchedDraftProductImagesByPosExternalIds(
                    session = session,
                    brandToken = brandToken,
                    brandLinkId = brandLinkId,
                    keepDismissalCutoff = keepDismissalCutoff,
                    posProductExternalIds = externalIdChunk,
                )
                .groupBy { it.posProductExternalId }

            for (externalId in externalIdChunk) {
                val imageRow = imageByExternalId[externalId]?.firstOrNull() ?: continue
                if (!seenProductTokens.add(imageRow.faireProductToken)) {
                    continue
                }
                val imageUrl = imageRow.imageUrl ?: continue
                thumbnailUrls.add(imageUrl)
                if (thumbnailUrls.size >= MAX_THUMBNAIL_URLS) {
                    return thumbnailUrls
                }
            }
        }

        return thumbnailUrls
    }

    private fun loadMissingDraftProductOptionRows(
        session: ReadSession,
        brandToken: Token<BRAND>,
        brandLinkId: Id<DbBrandLink>,
    ): List<MissingDraftProductOptionRow> {
        return BrandProductOptionMatchQueries.findMatchedDraftProductOptionRowsForMissingDraftsNudge(
            session = session,
            brandToken = brandToken,
            brandLinkId = brandLinkId,
            keepDismissalCutoff = keepDismissalCutoff(),
            maxResults = MAX_MISSING_DRAFT_OPTION_ROWS,
        )
    }

    private fun keepDismissalCutoff(): DateTime {
        return clock.currentDateTime().minus(KEEP_DISMISSAL_RESURFACE_WINDOW)
    }

    /**
     * [DbShopifyCollectionProductRank.shopifyProductExternalId] is stored as the raw Shopify GraphQL product GID (see
     * [ShopifyCollectionForPerformanceTrackingPullerJob]), while [DbPosProduct.external_id] — what the missing-drafts
     * queries filter and join on — is the parsed numeric Shopify product id. Normalize to the latter format here so rank
     * lookups actually match.
     */
    private fun loadRankPositionsByExternalId(
        session: ReadSession,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    ): Map<String, Int> {
        val collectionId = BrandLinkQueries.findByToken(session, brandLinkToken)
            .shopifyPerformanceTrackingSetting
            ?.takeIf { it.shareShopifyPerformanceDataWithFaire }
            ?.shopifyCollection
            ?.id
            ?: return mapOf()

        return ShopifyCollectionProductRankQueries.findByCollectionId(session, collectionId)
            .associate { ShopifyGid.parseSafeAndGetId(Type.PRODUCT, it.shopifyProductExternalId) to it.position }
    }
}
