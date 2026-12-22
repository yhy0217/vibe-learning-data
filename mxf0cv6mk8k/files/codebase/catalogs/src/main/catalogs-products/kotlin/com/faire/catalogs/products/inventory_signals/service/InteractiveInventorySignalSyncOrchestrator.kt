package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.inventory.api.InventorySignalSyncOrchestrator
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_INLINE_RECOMPUTE_BULK_THRESHOLD
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.inventory_signals.metrics.InventoryAlertTransitionRecordedMetric
import com.faire.catalogs.products.inventory_signals.metrics.InventorySignalInlineRecomputeMetric
import com.faire.catalogs.products.inventory_signals.metrics.InventorySignalInlineRecomputeMetric.Outcome
import com.faire.catalogs.products.service.ProductBrandAvailabilityManager
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.deadline.DeadlineProvider
import com.faire.persistence.Transactor
import com.faire.product.BrandFacingProductSearchSettings.ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product.BrandAvailability.IN_STOCK
import com.faire.settings.Settings
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.INVENTORY)

/**
 * Recomputes inventory signals inline for interactive brand-user edits, gated by source whitelist
 * and bulk-size threshold. Runs in its OWN short transaction AFTER the caller's
 * write transaction commits, so it never lengthens the write txn's lock-hold window and a failure
 * never rolls back the user's inventory change. Non-interactive / oversized / empty edits, and edits whose
 * request deadline has already passed, no-op and fall through to the async listener path. Tokens that are
 * not non-deleted options on the product are silently skipped — the async listener already covers those.
 */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class InteractiveInventorySignalSyncOrchestrator @Inject constructor(
    private val computationService: InventorySignalComputationService,
    private val settings: Settings,
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
    private val productBrandAvailabilityManager: ProductBrandAvailabilityManager,
    private val shadowComparisonBuilder: ForecastShadowComparisonBuilder,
    private val shadowRecorder: InventoryDaysOfSupplyShadowKinesisRecorder,
    private val optionInventorySignalRecomputer: OptionInventorySignalRecomputer,
    private val transitionRecorder: InventoryAlertTransitionRecorder,
    private val forecastLoader: OptionForecastLoader,
    private val deadlineProvider: DeadlineProvider,
) : InventorySignalSyncOrchestrator {
    @Trace
    override fun maybeRecomputeAfterCommit(
        productToken: Token<PRODUCT>,
        touchedOptionTokens: Set<Token<PRODUCT_OPTION>>,
        changeSource: ProductCreationSource?,
    ): Boolean {
        // Wrap the entire body — including the setting/metric gate checks — so the method honors its
        // documented "never throws" contract. The caller invokes this after its own write has committed
        // and does not guard the call, so a thrown gate-check exception would otherwise surface as a 500
        // for what is a best-effort recompute.
        return try {
            val createdWith = changeSource?.createdWith
            val whitelisted = settings.get(ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES)
            if (createdWith == null || createdWith !in whitelisted) {
                InventorySignalInlineRecomputeMetric.record(Outcome.SKIPPED_SOURCE)
                return false
            }

            if (touchedOptionTokens.size > settings.get(INVENTORY_SIGNAL_INLINE_RECOMPUTE_BULK_THRESHOLD)) {
                InventorySignalInlineRecomputeMetric.record(Outcome.SKIPPED_BULK)
                return false
            }

            if (touchedOptionTokens.isEmpty()) {
                InventorySignalInlineRecomputeMetric.record(Outcome.SKIPPED_EMPTY)
                return false
            }

            if (deadlineProvider.getRemainingTimeUntilDeadline()?.isNegative == true) {
                InventorySignalInlineRecomputeMetric.record(Outcome.SKIPPED_DEADLINE)
                return false
            }

            val forecasts = forecastLoader.load(touchedOptionTokens)
            val (applied, recomputedSignals, recordedTransitionToStatus) = transactor.callPrimary { session ->
                val dbProduct = productFetcher.findMutableByTokenOrNull(session, productToken)
                    ?: return@callPrimary Triple(
                        false,
                        listOf<OptionInventorySignalRecomputer.RecomputedSignal>(),
                        null,
                    )

                val optionsByToken = dbProduct.getNonDeletedOptions()
                    .filter { it.token in touchedOptionTokens }
                    .associateBy { it.token }

                val optionAvailabilities =
                    productBrandAvailabilityManager.computeOptionAvailabilities(session, dbProduct)
                val signalSources = optionInventorySignalRecomputer.readSignalSources(session, optionsByToken.keys)

                val signals = mutableListOf<OptionInventorySignalRecomputer.RecomputedSignal>()
                for (token in touchedOptionTokens) {
                    val dbOption = optionsByToken[token] ?: continue
                    signals += optionInventorySignalRecomputer.recomputeAndUpsert(
                        session = session,
                        dbProductOption = dbOption,
                        dbProduct = dbProduct,
                        computationService = computationService,
                        settings = settings,
                        isOrderable = optionAvailabilities[dbOption.token] == IN_STOCK,
                        forecast = forecasts.getValue(token),
                        sources = signalSources,
                    )
                }

                val recordedToStatus = ProductInventorySignalRecomputer.recomputeAndUpsert(
                    session = session,
                    dbProduct = dbProduct,
                    computationService = computationService,
                    transitionRecorder = transitionRecorder,
                )

                Triple(true, signals, recordedToStatus)
            }

            for (recomputed in recomputedSignals) {
                optionInventorySignalRecomputer.recordAfterCommit(
                    recomputed = recomputed,
                    shadowComparisonBuilder = shadowComparisonBuilder,
                    shadowRecorder = shadowRecorder,
                )
            }

            // Record APPLIED only after the transaction commits. Recording inside the lambda would
            // double-count when a commit fails (the catch below records FAILED), and `callPrimary`
            // defaults to RETRY_TWICE, so a single failing call could otherwise emit several APPLIEDs.
            if (applied) {
                InventorySignalInlineRecomputeMetric.record(Outcome.APPLIED)
                if (recordedTransitionToStatus != null) {
                    InventoryAlertTransitionRecordedMetric.record(recordedTransitionToStatus)
                }
            }
            applied
        } catch (e: Exception) {
            logger.error(
                throwable = e,
                message = "Failed to recompute inventory signals after commit",
                metadata = mapOf("product_token" to productToken),
            )
            InventorySignalInlineRecomputeMetric.record(Outcome.FAILED)
            false
        }
    }
}
