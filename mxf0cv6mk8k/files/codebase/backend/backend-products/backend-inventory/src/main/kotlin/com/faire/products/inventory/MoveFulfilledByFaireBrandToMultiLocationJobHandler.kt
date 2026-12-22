// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.brand.DbBrandTable
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.InternalFindOrCreateFaireInventoryLocationRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.toToken
import com.faire.core.http.executeCatching
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.inventory.InventoryLocationQueries
import com.faire.products.inventory.metrics.FulfilledByFaireMultiLocationBrandMetric
import com.faire.products.inventory.metrics.FulfilledByFaireMultiLocationBrandMetric.BrandResult
import com.faire.products.inventory.metrics.FulfilledByFaireMultiLocationFaireLocationCreatedMetric
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.Settings
import com.faire.shipments.service.ShippingProfileService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

private val RELOCK_DELAY: Duration = Duration.ofMinutes(10)

private val FAIRE_LOCATION_WAIT_DELAY: Duration = Duration.ofMinutes(10)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class MoveFulfilledByFaireBrandToMultiLocationJobHandler @Inject constructor(
    private val jobLocker: JobLocker,
    private val settings: Settings,
    private val transactor: Transactor,
    private val catalogsInventoryRPCServiceClient: CatalogsInventoryRPCServiceClient,
    private val fulfilledByFaireMultiLocationProductMigrator: FulfilledByFaireMultiLocationProductMigrator,
    private val fulfilledByFaireMultiLocationOpenOrderMigrator: FulfilledByFaireMultiLocationOpenOrderMigrator,
    private val shippingProfileService: ShippingProfileService,
) : JobHandler<MoveFulfilledByFaireBrandToMultiLocationJob> {
    override fun handle(job: MoveFulfilledByFaireBrandToMultiLocationJob): JobRun {
        // A retried job, or a duplicate enqueue, could otherwise work the same brand twice at once, and the open-order
        // step would then add committed units at the Faire location twice. The migrators refresh the lock before each
        // product and order because a large brand can take longer than the lock's duration.
        return jobLocker.getLockAndDoWork(
            lockName = "MoveFulfilledByFaireBrandToMultiLocationJob::${job.brandToken.id}",
            handleNotAcquired = { reason ->
                FulfilledByFaireMultiLocationBrandMetric.increment(BrandResult.LOCK_HELD, job.dryRun)
                JobRun.tryLater(message = reason, duration = RELOCK_DELAY)
            },
        ) { lockRefresher -> migrateBrand(job, lockRefresher) }
    }

    private fun migrateBrand(
        job: MoveFulfilledByFaireBrandToMultiLocationJob,
        lockRefresher: JobLocker.LockRefresher,
    ): JobRun {
        val brandToken = job.brandToken
        if (!settings.get(brandToken, ENABLE_FBF_MULTI_LOCATION_261026)) {
            logger.info(
                "Skipping brand without multi-location inventory enabled",
                mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id),
            )
            FulfilledByFaireMultiLocationBrandMetric.increment(BrandResult.SKIPPED_MULTI_LOCATION_DISABLED, job.dryRun)
            return JobRun.skip("Multi-location inventory is not enabled for $brandToken")
        }
        val brandLocationToken = findLocationToken(brandToken, InventoryLocationManagedBy.BRAND)
            ?: return skipMissingLocation(job, "$brandToken has no BRAND inventory location")
        val faireLocationToken = if (job.dryRun) {
            val existingFaireLocationToken = findLocationToken(brandToken, InventoryLocationManagedBy.FAIRE)
            if (existingFaireLocationToken == null) {
                logger.info(
                    "Dry run would create FAIRE inventory location for brand",
                    mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id),
                )
            }
            existingFaireLocationToken
        } else {
            try {
                findOrCreateFaireLocationToken(job)
            } catch (e: Exception) {
                return failed(job, e)
            } ?: return waitForFaireLocation(job)
        }

        logger.info(
            "Started moving brand to multi-location inventory",
            mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id) +
                CustomLogDetails.metadata("dryRun" to job.dryRun),
        )
        try {
            fulfilledByFaireMultiLocationProductMigrator.migrateBrand(
                brandToken = brandToken,
                brandLocationToken = brandLocationToken,
                dryRun = job.dryRun,
                lockRefresher = lockRefresher,
            )
            fulfilledByFaireMultiLocationOpenOrderMigrator.migrateBrand(
                brandToken = brandToken,
                faireLocationToken = faireLocationToken,
                brandLocationToken = brandLocationToken,
                dryRun = job.dryRun,
                lockRefresher = lockRefresher,
            )
        } catch (e: Exception) {
            return failed(job, e)
        }
        logger.info(
            "Finished moving brand to multi-location inventory",
            mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id) +
                CustomLogDetails.metadata("dryRun" to job.dryRun),
        )
        FulfilledByFaireMultiLocationBrandMetric.increment(BrandResult.FINISHED, job.dryRun)
        return JobRun.done()
    }

    private fun waitForFaireLocation(job: MoveFulfilledByFaireBrandToMultiLocationJob): JobRun {
        FulfilledByFaireMultiLocationBrandMetric.increment(BrandResult.WAITING_FOR_FAIRE_LOCATION, job.dryRun)
        return JobRun.tryLater(
            message = "${job.brandToken} has no FAIRE inventory location yet",
            duration = FAIRE_LOCATION_WAIT_DELAY,
        )
    }

    private fun skipMissingLocation(job: MoveFulfilledByFaireBrandToMultiLocationJob, message: String): JobRun {
        FulfilledByFaireMultiLocationBrandMetric.increment(BrandResult.SKIPPED_MISSING_LOCATION, job.dryRun)
        return JobRun.skip(message)
    }

    private fun failed(job: MoveFulfilledByFaireBrandToMultiLocationJob, e: Exception): JobRun {
        logger.error(
            e,
            "Failed to move brand to multi-location inventory",
            mapOf(LogMetadataKeys.BRAND_TOKEN to job.brandToken.id) +
                CustomLogDetails.metadata("dryRun" to job.dryRun),
        )
        FulfilledByFaireMultiLocationBrandMetric.increment(BrandResult.FAILED, job.dryRun)
        return JobRun.retry(e)
    }

    private fun findOrCreateFaireLocationToken(
        job: MoveFulfilledByFaireBrandToMultiLocationJob,
    ): Token<INVENTORY_LOCATION>? {
        val brandToken = job.brandToken
        val existingFaireLocationToken = findLocationToken(brandToken, InventoryLocationManagedBy.FAIRE)
        if (existingFaireLocationToken != null) {
            return existingFaireLocationToken
        }
        ensureFaireWarehouseOrigin(brandToken)
        val faireLocationToken = catalogsInventoryRPCServiceClient.InternalFindOrCreateFaireInventoryLocation()
            .executeCatching(InternalFindOrCreateFaireInventoryLocationRequest(brandToken = brandToken.id))
            .getOrThrow()
            .inventoryLocationToken
            ?.toToken<INVENTORY_LOCATION>()
        if (faireLocationToken != null) {
            FulfilledByFaireMultiLocationFaireLocationCreatedMetric.increment()
            logger.info(
                "Created FAIRE inventory location for brand",
                mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id) +
                    CustomLogDetails.metadata("faireLocationToken" to faireLocationToken.id),
            )
        }
        return faireLocationToken
    }

    /**
     * Catalogs creates the FAIRE location only from a live default FAIRE shipping origin. Enrolling creates that origin,
     * but a pre-enrolled brand doesn't have one yet, so the job creates it here.
     */
    private fun ensureFaireWarehouseOrigin(brandToken: Token<BRAND>) {
        val fulfilledByFaireStatus = transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandTable) { brands ->
                addEq(brands.token, brandToken)
                project(brands.fulfilledByFaireStatus)
            }.uniqueResult()
        }
        if (
            fulfilledByFaireStatus == null ||
            !FaireFulfillmentEligibilityChecker.isFbfEnrolledOrPreEnrolledStatusType(fulfilledByFaireStatus)
        ) {
            return
        }
        val warehouseAddressToken = shippingProfileService.createFaireWarehouseAddressIfMissing(brandToken)
        shippingProfileService.ensureFaireWarehouseDefaultOrigin(brandToken, warehouseAddressToken)
    }

    private fun findLocationToken(
        brandToken: Token<BRAND>,
        managedBy: InventoryLocationManagedBy,
    ): Token<INVENTORY_LOCATION>? {
        return transactor.callPrimaryReadOnly { session ->
            InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
                session = session,
                brandToken = brandToken,
                managedBy = managedBy,
            )?.token
        }
    }
}
