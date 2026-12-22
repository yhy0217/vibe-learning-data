package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.catalog.sync.ShopifySalesChannelRemovalSkippedMetric.Job
import com.faire.shop_integration.faire.brand.catalog.sync.ShopifySalesChannelRemovalSkippedMetric.SkipReason
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState
import com.faire.shop_integration.syncpos.shopify.client.GraphQLError
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLClient
import com.faire.shop_integration.syncpos.shopify.client.ShopifyMissingAccessScopeResolver
import com.faire.shop_integration.syncpos.shopify.client.ShopifySearchQuery
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import com.graphql.client.shopify.generated.GetProductsThatExist
import com.graphql.client.shopify.generated.ID
import com.graphql.client.shopify.generated.UpdatePublication
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

/**
 * Takes one chunk of a brand's Shopify products off the Faire sales channel publication.
 *
 * The migration fan-out and the Faire product deletion flow both publish this job. On the deletion path nothing else
 * records the removal, so the job must not drop one. When Shopify denies access (links whose install predates the
 * `write_publications` scope), a retry cannot succeed, so the job records each product as a REQUESTED
 * "do not import" preference and skips. That row stays REQUESTED until a later removal succeeds.
 */
@OperationalDoc(
    purpose = """
        Removes the Faire sales channel publication from one chunk of a brand's Shopify products through the Shopify
        GraphQL API, then marks their import preferences as processed or skipped. Part of the Shopify Sales Channel
        auto-sync migration.
    """,
    failureImpact = """
        Most failures are retried by the queue. Until the job succeeds, the products in the chunk stay published on the
        Faire sales channel in Shopify and their import preferences stay requested. When Shopify denies access to the
        publication update (links missing the write_publications scope), the job is skipped instead of retried or
        dead-lettered, and the removal stays recorded as a requested "do not import" preference until a later removal
        succeeds. A Shopify user error aborts the chunk. No Faire catalog data is changed by this job.
    """,
)
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class RemoveFaireSalesChannelForShopifyProductChunkJobHandler @Inject internal constructor(
    private val shopifyGraphQLClient: ShopifyGraphQLClient,
    private val importPreferenceService: PosProductImportPreferenceService,
    private val posLinkScoping: PosLinkScoping,
) : TokenScopedJobHandler<RETAILER_POS_LINK, RemoveFaireSalesChannelForShopifyProductChunkJob>() {
    override fun handleInTokenScope(job: RemoveFaireSalesChannelForShopifyProductChunkJob): JobRun {
        val availableExternalIds = validatePosProductsWithExternalIdsExist(
            externalIds = job.posProductExternalIds,
            salesChannelPublicationId = job.salesChannelPublicationId,
        )

        return removeSalesChannelFromProducts(
            salesChannelPublicationId = job.salesChannelPublicationId,
            posProductExternalIds = availableExternalIds,
            isScheduledSalesChannelRemoval = job.isScheduledSalesChannelRemoval,
        )
    }

    private fun validatePosProductsWithExternalIdsExist(
        externalIds: Set<String>,
        salesChannelPublicationId: ID,
    ): Set<String> {
        val getProductsThatExistQuery = GetProductsThatExist(
            variables = GetProductsThatExist.Variables(
                query = ShopifySearchQuery.Builder()
                    .addEqAnyOf(ShopifySearchQuery.Field.Id, externalIds.map { it.toLong() })
                    .build()
                    .toString(),
                publicationId = salesChannelPublicationId,
            ),
        )

        val products = shopifyGraphQLClient.execute(
            posCredentials = posLinkScoping.posCredentials,
            query = getProductsThatExistQuery,
        ).products

        val availableExternalIdToCurrentPublication = products.nodes
            .associate { product ->
                product.id.let { ShopifyGid.parse(it).objectId.toString() } to product.publishedOnPublication
            }

        val publicationStatus = ShopifyProductPublicationStatus(
            availableExternalIds = availableExternalIdToCurrentPublication.keys,
            unavailableExternalIds = externalIds - availableExternalIdToCurrentPublication.keys,
            publishedExternalIds = availableExternalIdToCurrentPublication.filter { it.value }.keys,
            publishedExternalIdCount = availableExternalIdToCurrentPublication.count { it.value },
        )

        if (publicationStatus.unavailableExternalIds.isNotEmpty()) {
            markExternalIdsAsSkipped(publicationStatus.unavailableExternalIds)
        }

        logger.info {
            "Removing ${publicationStatus.publishedExternalIdCount}/${publicationStatus.availableExternalIds.size} " +
                "published externalIds ${publicationStatus.publishedExternalIds}"
        }

        return publicationStatus.availableExternalIds
    }

    private fun removeSalesChannelFromProducts(
        salesChannelPublicationId: ID,
        posProductExternalIds: Set<String>,
        isScheduledSalesChannelRemoval: Boolean,
    ): JobRun {
        if (posProductExternalIds.isEmpty()) {
            return JobRun.skip(
                "No available shopify products to remove from Faire Sales Channel " +
                    "[posLinkToken=${posLinkScoping.posLinkToken}]",
            )
        }

        val removeSalesChannelQuery = UpdatePublication(
            variables = UpdatePublication.Variables(
                publicationId = salesChannelPublicationId,
                publishablesToAdd = listOf(),
                publishablesToRemove = posProductExternalIds.map { ShopifyGid.toGidString(ShopifyGid.Type.PRODUCT, it) },
            ),
        )

        val response = try {
            shopifyGraphQLClient.execute(
                posCredentials = posLinkScoping.posCredentials,
                query = removeSalesChannelQuery,
            ).publicationUpdate
        } catch (e: GraphQLError) {
            if (!ShopifyMissingAccessScopeResolver.isAccessDenied(e)) throw e
            return skipAccessDeniedRemoval(posProductExternalIds, e)
        }

        val userErrors = response?.userErrors.orEmpty()
        if (userErrors.isNotEmpty()) {
            return JobRun.abort(
                "Failed to remove Faire Sales Channel " +
                    "for $posProductExternalIds [posLinkToken=${posLinkScoping.posLinkToken}]: " +
                    userErrors.joinToString { "${it.code}: ${it.message}" },
            )
        }

        markExternalIdsAsProcessed(posProductExternalIds, isScheduledSalesChannelRemoval)
        return JobRun.done()
    }

    private fun skipAccessDeniedRemoval(posProductExternalIds: Set<String>, error: GraphQLError): JobRun {
        // Write the rows before skipping: the skip acknowledges the message, so they become the only record of the
        // removal. If the write throws, the job keeps its retry path instead.
        val externalIdsWithoutPosProduct = importPreferenceService.recordPendingSalesChannelRemovals(
            posLinkId = posLinkScoping.posLinkId,
            externalIds = posProductExternalIds,
        )
        ShopifySalesChannelRemovalSkippedRecorder.recordSkippedRemoval(
            job = Job.REMOVE_SALES_CHANNEL_CHUNK,
            skipReason = SkipReason.ACCESS_DENIED,
        )

        val notRecordedDetail = if (externalIdsWithoutPosProduct.isEmpty()) {
            ""
        } else {
            " except $externalIdsWithoutPosProduct (no pos product)"
        }
        return JobRun.skip(
            "Access denied removing Faire Sales Channel for $posProductExternalIds, recorded as pending" +
                "$notRecordedDetail [posLinkToken=${posLinkScoping.posLinkToken}]: " +
                error.errors.joinToString { it.message },
        )
    }

    private fun markExternalIdsAsProcessed(externalIds: Set<String>, isScheduledSalesChannelRemoval: Boolean) {
        importPreferenceService.updateProductImportPreferencesState(
            posLinkId = posLinkScoping.posLinkId,
            externalIds = externalIds,
            state = PosProductImportPreferenceState.PROCESSED,
            isScheduledSalesChannelRemoval = isScheduledSalesChannelRemoval,
        )

        importPreferenceService.updateRequestedImportToProductPreferencesState(
            posLinkId = posLinkScoping.posLinkId,
            state = PosProductImportPreferenceState.PROCESSED,
            isScheduledSalesChannelRemoval = isScheduledSalesChannelRemoval,
        )
    }

    private fun markExternalIdsAsSkipped(externalIds: Set<String>) {
        logger.info(
            "posProductIds $externalIds are not available in Shopify: " +
                "[posLinkToken=${posLinkScoping.posLinkToken}]",
        )

        importPreferenceService.updateProductImportPreferencesState(
            posLinkId = posLinkScoping.posLinkId,
            externalIds = externalIds,
            state = PosProductImportPreferenceState.SKIPPED,
            isScheduledSalesChannelRemoval = false,
        )
    }

    private data class ShopifyProductPublicationStatus(
        val availableExternalIds: Set<String>,
        val unavailableExternalIds: Set<String>,
        val publishedExternalIds: Set<String>,
        val publishedExternalIdCount: Int,
    )
}
