package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.service.ProductOptionInventorySignalsWriter
import com.faire.catalogs.products.inventory_signals.service.ForecastShadowComparisonBuilder
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowKinesisRecorder
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeProductInventorySignalsJob
import com.faire.catalogs.products.inventory_signals.service.OptionForecastLoader
import com.faire.catalogs.products.inventory_signals.service.OptionInventorySignalRecomputer
import com.faire.catalogs.products.service.ProductBrandAvailabilityManager
import com.faire.catalogs.products.sync.jobs.RecomputeOptionInventorySignalsJob
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.StaleObjectStateException
import org.hibernate.exception.ConstraintViolationException

private val logger = Logger.getLogger(ProductArea.INVENTORY)

/** Recomputes the option-level inventory signal and, on change, enqueues a follow-up product rollup. */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class RecomputeOptionInventorySignalsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val computationService: InventorySignalComputationService,
    private val settings: Settings,
    private val jobPublisher: JobPublisher,
    private val productBrandAvailabilityManager: ProductBrandAvailabilityManager,
    private val shadowComparisonBuilder: ForecastShadowComparisonBuilder,
    private val shadowRecorder: InventoryDaysOfSupplyShadowKinesisRecorder,
    private val optionInventorySignalRecomputer: OptionInventorySignalRecomputer,
    private val forecastLoader: OptionForecastLoader,
) : JobHandler<RecomputeOptionInventorySignalsJob> {

    override fun handle(job: RecomputeOptionInventorySignalsJob): JobRun {
        val forecast = forecastLoader.load(listOf(job.productOptionToken)).getValue(job.productOptionToken)
        try {
            val recomputed = transactor.callPrimary { session ->
                val dbProductOption = ProductOptionQueries.findByTokenOrNull(session, job.productOptionToken)
                    ?: return@callPrimary null
                if (dbProductOption.states.isDeleted) return@callPrimary null
                val dbProduct = dbProductOption.product ?: return@callPrimary null

                val result = optionInventorySignalRecomputer.recomputeAndUpsert(
                    session = session,
                    dbProductOption = dbProductOption,
                    dbProduct = dbProduct,
                    computationService = computationService,
                    settings = settings,
                    isOrderable = productBrandAvailabilityManager.computeOptionAvailability(
                        session = session,
                        dbProduct = dbProduct,
                        dbProductOption = dbProductOption,
                    ) == IN_STOCK,
                    forecast = forecast,
                    sources = optionInventorySignalRecomputer.readSignalSources(
                        session = session,
                        productOptionTokens = setOf(dbProductOption.token),
                    ),
                )

                if (result.changed) {
                    jobPublisher.publish(
                        MaybeRecomputeProductInventorySignalsJob(productTokens = setOf(dbProduct.token)),
                    )
                }
                result
            }
            if (recomputed != null) {
                optionInventorySignalRecomputer.recordAfterCommit(
                    recomputed = recomputed,
                    shadowComparisonBuilder = shadowComparisonBuilder,
                    shadowRecorder = shadowRecorder,
                )
            }
        } catch (e: Exception) {
            val cv = e as? ConstraintViolationException
                ?: e.cause as? ConstraintViolationException
            if (cv?.constraintName == ProductOptionInventorySignalsWriter.PRODUCT_OPTION_INVENTORY_SIGNALS_PKEY) {
                logger.info(
                    message = "PK race on RecomputeOptionInventorySignalsJob; retrying via SQS",
                    metadata = mapOf("productOptionToken" to job.productOptionToken.id),
                )
                return JobRun.retry(cause = cv)
            }
            val ole = e as? StaleObjectStateException ?: e.cause as? StaleObjectStateException
            if (ole != null) {
                logger.info(
                    message = "Optimistic lock failure on RecomputeOptionInventorySignalsJob; retrying via SQS",
                    metadata = mapOf("productOptionToken" to job.productOptionToken.id),
                )
                return JobRun.retry(cause = ole)
            }
            throw e
        }
        return JobRun.done()
    }
}
