package com.faire.fulfillment.jobs

import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.measurements.Measurements
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncBrandCaseMeasurementsJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.ProductVendorMatch
import com.faire.shipping.fulfillment.service.CaseMeasurementsDiffCalculator
import com.faire.shipping.fulfillment.service.CaseMeasurementsDiffCalculator.SkipReason
import com.faire.shipping.fulfillment.service.FulfillmentSyncCatalogProductsFetcher
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.RateLimitedRetryScheduler
import com.faire.shipping.fulfillment.service.VendorProductMeasurement
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSyncSettingsResolver
import com.faire.shipping.fulfillment.service.shipbob.ShipbobSyncSettingsResolver.Companion.CASE_MEASUREMENTS_SYNC_CONFIG_TYPES
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val VENDOR_MATCH_LOOKUP_CHUNK_SIZE = 500

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncBrandCaseMeasurementsJobHandler @Inject internal constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val fulfillmentVendorClient: FulfillmentVendorClient,
    private val catalogProductsFetcher: FulfillmentSyncCatalogProductsFetcher,
    private val shipbobSyncSettingsResolver: ShipbobSyncSettingsResolver,
    private val jobPublisher: JobPublisher,
    private val randoms: Randoms,
) : JobHandler<FulfillmentSyncBrandCaseMeasurementsJob> {

    override fun handle(job: FulfillmentSyncBrandCaseMeasurementsJob): JobRun {
        if (!shipbobSyncSettingsResolver.isSyncEnabled(job.brandToken, CASE_MEASUREMENTS_SYNC_CONFIG_TYPES)) {
            return JobRun.skip("MEASUREMENTS_SYNC or PRODUCT_SYNC not enabled for brand ${job.brandToken.id}")
        }
        val (writtenCount, skipCountByReason) = try {
            syncCaseMeasurementsPageByPage(job.brandToken)
        } catch (e: FulfillmentVendorClientException.RateLimited) {
            return RateLimitedRetryScheduler.deferRetry(e, randoms)
        }
        logger.info(
            message = "Synced case measurements for FBF brand",
            metadata = CustomLogDetails.metadata(
                "brandToken" to job.brandToken.id,
                "written" to writtenCount,
                "unchanged" to (skipCountByReason[SkipReason.UNCHANGED] ?: 0),
                "filtered" to (skipCountByReason[SkipReason.FILTERED] ?: 0),
                "unmatched" to (skipCountByReason[SkipReason.UNMATCHED] ?: 0),
                "conflicting" to (skipCountByReason[SkipReason.CONFLICTING] ?: 0),
            ),
        )
        return JobRun.done()
    }

    private fun syncCaseMeasurementsPageByPage(brandToken: Token<BRAND>): Pair<Int, Map<SkipReason, Int>> {
        var writtenCount = 0
        val skipCountByReason = mutableMapOf<SkipReason, Int>()
        val vendorCaseMeasurementsByOptionToken = mutableMapOf<Token<PRODUCT_OPTION>, Set<Measurements>>()
        val bundleVendorInventoryIds = fulfillmentVendorClient.fetchBundleVendorInventoryIds(brandToken)
        fulfillmentVendorClient.fetchVendorProductMeasurements(
            brandToken = brandToken,
            updatedSince = null,
        ) { vendorProductMeasurements ->
            val diffResult = calculateCaseMeasurementsDiff(
                brandToken = brandToken,
                vendorProductMeasurements = vendorProductMeasurements,
                bundleVendorInventoryIds = bundleVendorInventoryIds,
                earlierVendorCaseMeasurementsByOptionToken = vendorCaseMeasurementsByOptionToken,
            )
            diffResult.vendorCaseMeasurementsByOptionToken.forEach { (optionToken, measurements) ->
                vendorCaseMeasurementsByOptionToken.merge(optionToken, measurements, Set<Measurements>::plus)
            }
            jobPublisher.publishInBatch(diffResult.jobs)
            writtenCount += diffResult.jobs.sumOf { it.updates.size }
            diffResult.skipCountByReason.forEach { (reason, count) -> skipCountByReason.merge(reason, count, Int::plus) }
        }
        return writtenCount to skipCountByReason
    }

    private fun calculateCaseMeasurementsDiff(
        brandToken: Token<BRAND>,
        vendorProductMeasurements: List<VendorProductMeasurement>,
        bundleVendorInventoryIds: Set<String>,
        earlierVendorCaseMeasurementsByOptionToken: Map<Token<PRODUCT_OPTION>, Set<Measurements>>,
    ): CaseMeasurementsDiffCalculator.DiffResult {
        val vendorMatches = findVendorMatches(vendorProductMeasurements)
        val catalogCaseMeasurementsByOptionToken = fetchCatalogCaseMeasurementsByOptionToken(
            brandToken = brandToken,
            productTokens = vendorMatches.mapToSet { it.productToken },
        )
        return CaseMeasurementsDiffCalculator.calculate(
            brandToken = brandToken,
            vendorProductMeasurements = vendorProductMeasurements,
            vendorMatches = vendorMatches,
            catalogCaseMeasurementsByOptionToken = catalogCaseMeasurementsByOptionToken,
            bundleVendorInventoryIds = bundleVendorInventoryIds,
            earlierVendorCaseMeasurementsByOptionToken = earlierVendorCaseMeasurementsByOptionToken,
        )
    }

    private fun findVendorMatches(vendorProductMeasurements: List<VendorProductMeasurement>): List<ProductVendorMatch> {
        return transactor.callReplicaReadOnly { session ->
            vendorProductMeasurements.map { it.vendorInventoryId }
                .distinct()
                .sorted()
                .chunked(VENDOR_MATCH_LOOKUP_CHUNK_SIZE)
                .flatMap { vendorInventoryIdChunk ->
                    FulfillmentProductVendorMatchesQueries.findByVendorInventoryIds(
                        session = session,
                        vendorInventoryIds = vendorInventoryIdChunk.toSet(),
                        fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    )
                }
        }
    }

    private fun fetchCatalogCaseMeasurementsByOptionToken(
        brandToken: Token<BRAND>,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT_OPTION>, Measurements?> {
        return catalogProductsFetcher.fetchNonDeletedByTokens(brandToken, productTokens)
            .asSequence()
            .flatMap { it.options.asSequence() }
            .filter { it.lifecycleState != LifecycleState.SOFT_DELETED }
            .mapNotNull { option ->
                val optionToken = option.token?.toToken<PRODUCT_OPTION>() ?: return@mapNotNull null
                optionToken to option.caseMeasurements
            }
            .toMap()
    }
}
