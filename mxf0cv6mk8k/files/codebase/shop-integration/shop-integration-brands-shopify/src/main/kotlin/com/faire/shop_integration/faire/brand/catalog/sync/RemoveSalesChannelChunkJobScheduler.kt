package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket.LEGACY_HIGH_RISK_INTEGRATIONS
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket.LEGACY_LOW_RISK_INTEGRATIONS
import com.graphql.client.shopify.generated.ID
import java.time.Duration

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal object RemoveSalesChannelChunkJobScheduler {
    // Shopify GraphQL API publicationUpdate mutation has input limit of 50 products per request.
    // We set it to be 20 for stable GraphQL calls.
    private const val DEFAULT_CHUNK_SIZE = 20

    // For legacy integrations, chunk size is gradually ramped up to avoid flooding Shopify once the
    // Faire sales channel becomes available.
    // Also delay the first job to avoid racing with Shopify publish sales channels for products.
    private const val LEGACY_INITIAL_DELAY_SECONDS = 10L

    // Each chunk job costs ~11 GraphQL points, and the lowest rate limit is 100 points per second
    // based on [https://shopify.dev/docs/api/usage/rate-limits#compare-rate-limits-by-api].
    // Given we have other graphql queries, we delay 2 seconds between each chunk job to avoid
    // rate limiting issues.
    private const val DELAY_BETWEEN_CHUNKS_SECONDS = 2L

    private val LEGACY_RELEASE_STATUS_BUCKETS = setOf(LEGACY_HIGH_RISK_INTEGRATIONS, LEGACY_LOW_RISK_INTEGRATIONS)

    fun plan(
        applicableExternalIds: Set<String>,
        releaseStatusBucket: ReleaseStatusBucket,
        legacyChunkSize: Int,
        posLinkToken: Token<RETAILER_POS_LINK>,
        salesChannelPublicationId: ID,
        isScheduledSalesChannelRemoval: Boolean,
    ): List<JobWithDelay<RemoveFaireSalesChannelForShopifyProductChunkJob>> {
        val isLegacyIntegration = releaseStatusBucket in LEGACY_RELEASE_STATUS_BUCKETS
        val chunkSize = if (isLegacyIntegration) legacyChunkSize else DEFAULT_CHUNK_SIZE
        val initialDelaySeconds = if (isLegacyIntegration) LEGACY_INITIAL_DELAY_SECONDS else 0L

        // We need to sort and chunk the list of products to remove from the sales channel.
        return applicableExternalIds.toSortedSet()
            .chunked(chunkSize)
            .mapIndexed { idx, shopifyProductIdChunk ->
                JobWithDelay(
                    job = RemoveFaireSalesChannelForShopifyProductChunkJob(
                        posLinkToken = posLinkToken,
                        salesChannelPublicationId = salesChannelPublicationId,
                        posProductExternalIds = shopifyProductIdChunk.toSet(),
                        isScheduledSalesChannelRemoval = isScheduledSalesChannelRemoval,
                    ),
                    delay = Duration.ofSeconds(idx * DELAY_BETWEEN_CHUNKS_SECONDS + initialDelaySeconds),
                )
            }
    }
}
