package com.faire.shop_integration.syncpos.shopify.webhook

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLClient
import com.faire.shop_integration.syncpos.shopify.product.JobSource
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
import com.faire.shop_integration.util.toInstantFromIso8601
import com.faire.shop_integration.util.toJavaInstant
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorQueries
import com.graphql.client.shopify.generated.GetProductUpdatedAt
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
private const val SECONDS_TO_DELAY_FOR_BATCHING = 10

/**
 * Queues a store-wide product pull for a product listing add or update, then saves the listed product itself when it
 * is missing or soft-deleted locally, so a re-listed product shows up in the Product Linking picker without waiting
 * for that pull. The pull stays queued as the backstop, and repairs a product that was unlisted while the fetch was
 * in flight.
 *
 * The product fetch also runs when the webhook is skipped as stale, for two reasons:
 * - The pull cursor is already past the update. A pull only reads products updated at or after its cursor, so it
 *   would never revisit this product, and the fetch is the only way it gets saved.
 * - A pull is already queued for a later request time. It would cover the product, but the queue can delay it by
 *   hours.
 *
 * Both cases cost at most one by-id fetch, within the per-POS-link cap and with a single attempt at Shopify. A failed
 * Shopify call or local read leaves the product to the store-wide pull, and a product that is not published to the
 * Faire channel is not undeleted.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
internal class ShopifyWebhookProductListingAddOrUpdateJobHandler @Inject internal constructor(
    private val clock: Clock,
    private val dbWebhookBatchSyncRecordFactory: DbWebhookBatchSyncRecord.Factory,
    private val jobPublisher: JobPublisher,
    private val productFetcher: ShopifyListingWebhookProductFetcher,
    private val shopifyGraphQLClient: ShopifyGraphQLClient,
) : AbstractShopifyWebhookJobHandler<ShopifyWebhookProductListingAddOrUpdateJob>() {
    override fun handleForPosLink(job: ShopifyWebhookProductListingAddOrUpdateJob): JobRun {
        val posSource = linkScoping.posSource
        if (posSource != PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND) {
            return JobRun.skip("Skip for non SHOPIFY_SALES_CHANNEL_BRAND")
        }

        val productListing = job.event.productListing ?: return JobRun.abort("Malformed product listing webhook body.")
        val productListingUpdatedAt = productListing.updatedAt?.toInstantFromIso8601()
            ?: return JobRun.abort("Missing the date and time when the product was last modified.")

        val preWriteTimestamps = transactor.callPrimaryReadOnly { session ->
            val shopifyPullJobLastUpdatedAt = TimestampIteratorQueries.nextMinTimeByIdentifierTokenAndName(
                session = session,
                token = linkScoping.posLinkToken,
                name = ShopifyProductPullerConfig.uniqueIdentifierName,
            )
            val dbWebhookBatchSyncRecord = WebhookBatchSyncRecordQueries.findByPosLinkToken(session, linkScoping.posLinkToken)
            val lastSyncRequestedAt = dbWebhookBatchSyncRecord?.lastSyncRequestedAt?.toJavaInstant()
            PreWriteTimestamps(
                shopifyPullJobLastUpdatedAt = shopifyPullJobLastUpdatedAt,
                lastSyncRequestedAt = lastSyncRequestedAt,
            )
        }

        val webhookTimestampIsStale =
            (
                preWriteTimestamps.shopifyPullJobLastUpdatedAt != null &&
                    productListingUpdatedAt < preWriteTimestamps.shopifyPullJobLastUpdatedAt
                ) ||
                (
                    preWriteTimestamps.lastSyncRequestedAt != null &&
                        productListingUpdatedAt < preWriteTimestamps.lastSyncRequestedAt
                    )

        val graphqlUpdatedAt = if (webhookTimestampIsStale) {
            productListing.productId?.let { fetchProductUpdatedAtFromGraphQL(it) }
        } else {
            null
        }
        val effectiveUpdatedAt = graphqlUpdatedAt ?: productListingUpdatedAt

        val storeWidePullJobRun = transactor.callPrimary { session ->
            val shopifyPullJobLastUpdatedAt = TimestampIteratorQueries.nextMinTimeByIdentifierTokenAndName(
                session = session,
                token = linkScoping.posLinkToken,
                name = ShopifyProductPullerConfig.uniqueIdentifierName,
            )
            if (shopifyPullJobLastUpdatedAt != null && effectiveUpdatedAt < shopifyPullJobLastUpdatedAt) {
                logger.info(
                    "Skipping product listing webhook: effectiveUpdatedAt=$effectiveUpdatedAt " +
                        "(graphqlUpdatedAt=$graphqlUpdatedAt, productListingUpdatedAt=$productListingUpdatedAt) " +
                        "is before shopifyPullJobLastUpdatedAt=$shopifyPullJobLastUpdatedAt " +
                        "for productId=${productListing.productId}",
                )
                return@callPrimary JobRun.skip()
            }

            val dbWebhookBatchSyncRecord = WebhookBatchSyncRecordQueries.singleOrNullByPosLinkTokenForUpdate(
                session,
                linkScoping.posLinkToken,
            )
            val lastSyncRequestedAt = dbWebhookBatchSyncRecord?.lastSyncRequestedAt?.toJavaInstant()
            if (lastSyncRequestedAt != null && effectiveUpdatedAt < lastSyncRequestedAt) {
                logger.info(
                    "Skipping product listing webhook: effectiveUpdatedAt=$effectiveUpdatedAt " +
                        "(graphqlUpdatedAt=$graphqlUpdatedAt, productListingUpdatedAt=$productListingUpdatedAt) " +
                        "is before lastSyncRequestedAt=$lastSyncRequestedAt " +
                        "for productId=${productListing.productId}",
                )
                return@callPrimary JobRun.skip()
            }

            val requestSyncAt = clock.currentDateTime().plusSeconds(SECONDS_TO_DELAY_FOR_BATCHING)
            jobPublisher.delayedPublish(
                job = ShopifyProductPullerJob(identifierToken = linkScoping.posLinkToken, source = JobSource.WEBHOOK),
                publishAt = requestSyncAt,
            )

            if (dbWebhookBatchSyncRecord == null) {
                dbWebhookBatchSyncRecordFactory.create(
                    session = session,
                    posLinkToken = linkScoping.posLinkToken,
                    lastSyncRequestedAt = requestSyncAt,
                )
            } else {
                dbWebhookBatchSyncRecord.lastSyncRequestedAt = requestSyncAt
            }
            return@callPrimary JobRun.done()
        }

        val productId = productListing.productId
        if (productId != null) {
            productFetcher.fetchIfMissingOrDeleted(
                posLinkId = linkScoping.posLinkId,
                posLinkToken = linkScoping.posLinkToken,
                productId = productId,
            )
        }

        return storeWidePullJobRun
    }

    private fun fetchProductUpdatedAtFromGraphQL(productId: Long): Instant? {
        return try {
            shopifyGraphQLClient.execute(
                posCredentials = linkScoping.posCredentials,
                query = GetProductUpdatedAt(
                    variables = GetProductUpdatedAt.Variables(
                        id = ShopifyGid.toGidString(ShopifyGid.Type.PRODUCT, productId),
                    ),
                ),
            ).product?.updatedAt?.toInstantFromIso8601()
        } catch (e: Exception) {
            logger.warn(
                throwable = e,
                message = "Failed to fetch Shopify product.updatedAt from GraphQL for productId=$productId",
            )
            null
        }
    }

    private data class PreWriteTimestamps(
        val shopifyPullJobLastUpdatedAt: Instant?,
        val lastSyncRequestedAt: Instant?,
    )
}
