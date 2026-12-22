package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket.EXISTING_HIGH_RISK_INTEGRATIONS
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket.EXISTING_INTEGRATIONS
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket.LEGACY_HIGH_RISK_INTEGRATIONS
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket.LEGACY_LOW_RISK_INTEGRATIONS
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket.NEW_INTEGRATIONS
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket.NOT_BUCKETED
import com.faire.shop_integration.GetBrandAutoCreationAndStatusSyncReleaseStatusResponse.ReleaseStatusBucket.RELEASE_STATUS_BUCKET_UNKNOWN
import com.faire.shop_integration.faire.brand.FaireSalesChannelPublicationProvider
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.PosProductImportPreferenceState
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)

/**
 * Job handler to remove all applicable products from the Faire sales channel.
 */
@OperationalDoc(
    purpose = """
        Works out which of a brand's Shopify products must be removed from the Faire sales channel, based on their
        import preferences and release bucket, and fans the removal out as delayed chunk jobs that respect Shopify
        rate limits. Part of the Shopify Sales Channel auto-sync migration.
    """,
    failureImpact = """
        The job is retried by the queue. Until it succeeds, products the brand chose not to import stay published on
        the Faire sales channel in Shopify. An abort means the Faire sales channel publication was not found for the
        shop. When Shopify denies access to the removal in a published chunk job, that chunk is skipped rather than
        retried, and its products keep their requested "do not import" preferences until a later removal succeeds.
        No Faire catalog data is changed by this job.
    """,
)
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class RemoveFaireSalesChannelsForShopifyProductsJobHandler @Inject internal constructor(
    private val posLinkScoping: PosLinkScoping,
    private val releaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
    private val posProductImportPreferenceService: PosProductImportPreferenceService,
    private val jobPublisher: JobPublisher,
    @Named("legacyProductsToRemoveSalesChannelChunkSize")
    private val legacyProductsToRemoveSalesChannelChunkSize: Int,
    private val faireSalesChannelPublicationProvider: FaireSalesChannelPublicationProvider,
) : TokenScopedJobHandler<RETAILER_POS_LINK, RemoveFaireSalesChannelsForShopifyProductsJob>() {
    override fun handleInTokenScope(job: RemoveFaireSalesChannelsForShopifyProductsJob): JobRun {
        val releaseStatusBucket = releaseHelper.getBucketForBrand(job.faireBrandToken)
        val allApplicableExternalIds = fetchApplicableExternalIdsToRemoveSalesChannel(
            releaseStatusBucket = releaseStatusBucket,
            isScheduledSalesChannelRemoval = job.isScheduledSalesChannelRemoval,
        )
        if (allApplicableExternalIds.isEmpty()) {
            // Mark all product import preferences as `PROCESSED`. This will prevent products from being removed if the job
            // runs again with isScheduledSalesChannelRemoval = true.
            // When this job runs with isScheduledSalesChannelRemoval = true, it will remove the sales channel from all
            // products with an import preference with state `REQUESTED`, which we only want to happen if the job did not
            // run already. To ensure the second run doesn't find any products to remove, we mark all products as processed.
            posProductImportPreferenceService.updateRequestedImportToProductPreferencesState(
                posLinkId = posLinkScoping.posLinkId,
                state = PosProductImportPreferenceState.PROCESSED,
                isScheduledSalesChannelRemoval = job.isScheduledSalesChannelRemoval,
            )
            return JobRun.done(
                "No shopify products to remove from Faire Sales Channel for [posLinkToken=${job.posLinkToken}]",
            )
        }

        logger.filteredInfo(job.faireBrandToken) {
            "Removing Faire Sales Channel for Shopify products for [posLinkToken=${job.posLinkToken}] " +
                "with release status bucket [$releaseStatusBucket]"
        }

        return runRemoveSalesChannelJobs(
            applicableExternalIds = allApplicableExternalIds,
            releaseStatusBucket = releaseStatusBucket,
            isScheduledSalesChannelRemoval = job.isScheduledSalesChannelRemoval,
        )
    }

    private fun fetchApplicableExternalIdsToRemoveSalesChannel(
        releaseStatusBucket: ReleaseStatusBucket,
        isScheduledSalesChannelRemoval: Boolean,
    ): Set<String> {
        return when (releaseStatusBucket) {
            EXISTING_INTEGRATIONS,
            LEGACY_LOW_RISK_INTEGRATIONS,
            -> {
                posProductImportPreferenceService.fetchAllNotToImportProducts(
                    posLinkId = posLinkScoping.posLinkId,
                    isScheduledSalesChannelRemoval = isScheduledSalesChannelRemoval,
                )
            }

            LEGACY_HIGH_RISK_INTEGRATIONS,
            EXISTING_HIGH_RISK_INTEGRATIONS,
            NEW_INTEGRATIONS,
            RELEASE_STATUS_BUCKET_UNKNOWN,
            NOT_BUCKETED,
            -> {
                logger.info(
                    "Sales channel v2 migration is not enabled " +
                        "for [posLinkToken=${posLinkScoping.posLinkToken}]",
                )
                setOf()
            }
        }
    }

    private fun runRemoveSalesChannelJobs(
        applicableExternalIds: Set<String>,
        releaseStatusBucket: ReleaseStatusBucket,
        isScheduledSalesChannelRemoval: Boolean,
    ): JobRun {
        val faireSalesChannelPublicationId = faireSalesChannelPublicationProvider.get(posLinkScoping.posCredentials)?.id
            ?: return JobRun.abort(
                "Faire Sales Channel is not found for posLinkToken ${posLinkScoping.posLinkToken}",
            )

        val removeFaireSalesChannelForProductChunkJobs = RemoveSalesChannelChunkJobScheduler.plan(
            applicableExternalIds = applicableExternalIds,
            releaseStatusBucket = releaseStatusBucket,
            legacyChunkSize = legacyProductsToRemoveSalesChannelChunkSize,
            posLinkToken = posLinkScoping.posLinkToken,
            salesChannelPublicationId = faireSalesChannelPublicationId,
            isScheduledSalesChannelRemoval = isScheduledSalesChannelRemoval,
        )

        jobPublisher.publishBatch(removeFaireSalesChannelForProductChunkJobs)

        return JobRun.done()
    }
}
