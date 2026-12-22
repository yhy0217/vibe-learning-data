package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.inventory_signals.service.ForecastShadowComparisonBuilder
import com.faire.catalogs.products.inventory_signals.service.InventoryDaysOfSupplyShadowKinesisRecorder
import com.faire.catalogs.products.inventory_signals.service.MaybeRecomputeProductInventorySignalsJob
import com.faire.catalogs.products.inventory_signals.service.OptionForecastLoader
import com.faire.catalogs.products.inventory_signals.service.OptionInventorySignalRecomputer
import com.faire.catalogs.products.service.ProductBrandAvailabilityManager
import com.faire.catalogs.products.sync.jobs.RecomputeBrandInventorySignalsPageJob
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Product.BrandAvailability
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Recomputes option signals for one [RecomputeBrandInventorySignalsPageJob] page, then publishes a
 * single [MaybeRecomputeProductInventorySignalsJob] carrying the distinct products touched on that
 * page. The Maybe-job handler funnels into [com.faire.core.jobqueue.DebouncerJobHandler] which dedups
 * across SQS messages via Redis.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class RecomputeBrandInventorySignalsPageJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val computationService: InventorySignalComputationService,
    private val settings: Settings,
    private val productBrandAvailabilityManager: ProductBrandAvailabilityManager,
    private val shadowComparisonBuilder: ForecastShadowComparisonBuilder,
    private val shadowRecorder: InventoryDaysOfSupplyShadowKinesisRecorder,
    private val optionInventorySignalRecomputer: OptionInventorySignalRecomputer,
    private val forecastLoader: OptionForecastLoader,
) : JobHandler<RecomputeBrandInventorySignalsPageJob> {

    override fun handle(job: RecomputeBrandInventorySignalsPageJob): JobRun {
        val forecasts = forecastLoader.load(job.productOptionTokens)
        val distinctProductTokens = mutableSetOf<Token<PRODUCT>>()
        val recomputedSignals = transactor.callPrimary { session ->
            val dbProductOptions = ProductOptionQueries.findByTokens(session, job.productOptionTokens)
            val signalSources = optionInventorySignalRecomputer.readSignalSources(
                session = session,
                productOptionTokens = dbProductOptions.mapToSet { it.token },
            )
            // Options of one product share a verdict map; the page job routinely carries siblings.
            val optionAvailabilitiesByProduct =
                mutableMapOf<Token<PRODUCT>, Map<Token<PRODUCT_OPTION>, BrandAvailability>>()
            val signals = mutableListOf<OptionInventorySignalRecomputer.RecomputedSignal>()
            for (dbProductOption in dbProductOptions) {
                if (dbProductOption.states.isDeleted) continue
                val dbProduct = dbProductOption.product ?: continue
                signals += optionInventorySignalRecomputer.recomputeAndUpsert(
                    session = session,
                    dbProductOption = dbProductOption,
                    dbProduct = dbProduct,
                    computationService = computationService,
                    settings = settings,
                    isOrderable = optionAvailabilitiesByProduct
                        .getOrPut(dbProduct.token) {
                            productBrandAvailabilityManager.computeOptionAvailabilities(session, dbProduct)
                        }[dbProductOption.token] == IN_STOCK,
                    forecast = forecasts.getValue(dbProductOption.token),
                    sources = signalSources,
                )
                distinctProductTokens += dbProduct.token
            }
            if (distinctProductTokens.isNotEmpty()) {
                jobPublisher.publish(
                    MaybeRecomputeProductInventorySignalsJob(productTokens = distinctProductTokens),
                )
            }
            signals
        }
        for (recomputed in recomputedSignals) {
            optionInventorySignalRecomputer.recordAfterCommit(
                recomputed = recomputed,
                shadowComparisonBuilder = shadowComparisonBuilder,
                shadowRecorder = shadowRecorder,
            )
        }
        return JobRun.done()
    }
}
