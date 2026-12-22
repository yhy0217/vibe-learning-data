package com.faire.shop_integration.link.brand.preorder_sync.date

import com.faire.core.time.Clock
import com.faire.shop_integration.link.brand.preorder_sync.PreorderMissingShipWindowFallback
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadlineRule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.LocalDate
import java.time.ZoneOffset

@Singleton
internal class ShopifyPreorderDateResolver @Inject internal constructor(
    private val clock: Clock,
    private val dateKeywordBuilder: PreorderDateKeywordsBuilder,
) {
    /** One resolution per product option of [input], in the same order. */
    fun resolve(input: PreorderDateResolverInput): List<PreorderDateResolution> {
        val today = LocalDate.ofInstant(clock.currentInstant(), ZoneOffset.UTC)
        val dateKeywords = dateKeywordBuilder.buildWithDefaultDateAndBrandPreorderKeywords(input.brandPreorderKeywords)
        val numericDateOrder = NumericDateOrderResolver.resolve(input.brandLocale)
        return input.productOptions.map { preorderSignals ->
            resolveDateForProductOption(
                preorderSignals = preorderSignals,
                missingShipWindowFallback = input.missingShipWindowFallback,
                orderDeadlineRule = input.orderDeadlineRule,
                dateKeywords = dateKeywords,
                numericDateOrder = numericDateOrder,
                today = today,
            )
        }
    }

    private fun resolveDateForProductOption(
        preorderSignals: ProductOptionDateSourceFields,
        missingShipWindowFallback: PreorderMissingShipWindowFallback,
        orderDeadlineRule: PreorderOrderDeadlineRule,
        dateKeywords: PreorderDateKeywords,
        numericDateOrder: NumericDateOrder,
        today: LocalDate,
    ): PreorderDateResolution {
        val preorderSignalDates = PreorderSignalDateReader.read(
            preorderSignals = preorderSignals,
            dateKeywords = dateKeywords,
            numericDateOrder = numericDateOrder,
            today = today,
        )
        val shipWindowResolution = PreorderShipWindowResolver.resolve(
            shipWindows = preorderSignalDates.shipWindows,
            today = today,
        )
        val skippedDates = preorderSignalDates.skippedDates + shipWindowResolution.skippedDates
        return when (val outcome = shipWindowResolution.outcome) {
            is ShipWindowOutcome.Found -> combineWithOrderDeadlineIfExists(
                preorderSignals = preorderSignals,
                shipWindow = outcome.shipWindow,
                preorderSignalDates = preorderSignalDates,
                orderDeadlineRule = orderDeadlineRule,
                skippedDates = skippedDates,
                today = today,
            )
            ShipWindowOutcome.None -> resolveWithoutShipWindowOnProductOption(
                preorderSignals = preorderSignals,
                missingShipWindowFallback = missingShipWindowFallback,
                orderDeadlineRule = orderDeadlineRule,
                preorderSignalDates = preorderSignalDates,
                skippedDates = skippedDates,
                today = today,
            )
        }
    }

    private fun resolveWithoutShipWindowOnProductOption(
        preorderSignals: ProductOptionDateSourceFields,
        missingShipWindowFallback: PreorderMissingShipWindowFallback,
        orderDeadlineRule: PreorderOrderDeadlineRule,
        preorderSignalDates: PreorderSignalDates,
        skippedDates: List<SkippedPreorderDate>,
        today: LocalDate,
    ): PreorderDateResolution {
        val posProductOptionId = preorderSignals.posProductOptionId
        if (preorderSignals.faireOptionPreorderDates != null) {
            return PreorderDateResolution.KeepFairePreorderDates(posProductOptionId)
        }
        return when (missingShipWindowFallback) {
            PreorderMissingShipWindowFallback.ImportAsDraft -> PreorderDateResolution.NeedsBrandReview(
                posProductOptionId = posProductOptionId,
                reason = BrandReviewReason.NO_FUTURE_SHIP_WINDOW,
                skippedDates = skippedDates,
            )
            PreorderMissingShipWindowFallback.FallbackNotConfigured -> PreorderDateResolution.NeedsBrandReview(
                posProductOptionId = posProductOptionId,
                reason = BrandReviewReason.FALLBACK_NOT_CONFIGURED,
                skippedDates = skippedDates,
            )
            is PreorderMissingShipWindowFallback.DefaultShipWindow -> {
                val defaultShipWindow = ParsedPreorderShipWindow(
                    source = PreorderDateSource.BRAND_DEFAULT,
                    interval = missingShipWindowFallback.shipWindowStartingFrom(today),
                    textMatch = null,
                )
                combineWithOrderDeadlineIfExists(
                    preorderSignals = preorderSignals,
                    shipWindow = defaultShipWindow,
                    preorderSignalDates = preorderSignalDates,
                    orderDeadlineRule = orderDeadlineRule,
                    skippedDates = skippedDates,
                    today = today,
                )
            }
        }
    }

    /**
     * An option whose order deadline has passed goes to brand review, unless it already has preorder dates on Faire,
     * which it keeps.
     */
    private fun combineWithOrderDeadlineIfExists(
        preorderSignals: ProductOptionDateSourceFields,
        shipWindow: ParsedPreorderShipWindow,
        preorderSignalDates: PreorderSignalDates,
        orderDeadlineRule: PreorderOrderDeadlineRule,
        skippedDates: List<SkippedPreorderDate>,
        today: LocalDate,
    ): PreorderDateResolution {
        val textOrderDeadline = preorderSignalDates.orderDeadline
        val deadlineResolution = PreorderOrderDeadlineResolver.resolve(
            textOrderDeadline = textOrderDeadline,
            shipWindow = shipWindow.interval,
            brandOrderDeadline = orderDeadlineRule.orderDeadlineFor(shipWindow.interval),
        )
        val posProductOptionId = preorderSignals.posProductOptionId
        val skippedTextOrderDeadline = deadlineResolution.skipReason?.let { skipReason ->
            SkippedPreorderDate(
                source = checkNotNull(textOrderDeadline).source,
                dateType = PreorderDateType.ORDER_DEADLINE,
                reason = skipReason,
                candidate = DateInterval.ofDay(textOrderDeadline.date),
            )
        }
        val allSkippedDates = skippedDates + listOfNotNull(skippedTextOrderDeadline)
        val orderDeadline = deadlineResolution.orderDeadline
        if (orderDeadline != null && orderDeadline.date.isBefore(today)) {
            if (preorderSignals.faireOptionPreorderDates != null) {
                return PreorderDateResolution.KeepFairePreorderDates(posProductOptionId)
            }
            return PreorderDateResolution.NeedsBrandReview(
                posProductOptionId = posProductOptionId,
                reason = BrandReviewReason.ORDER_DEADLINE_PASSED,
                skippedDates = allSkippedDates,
            )
        }
        return PreorderDateResolution.Preorder(
            posProductOptionId = posProductOptionId,
            shipWindow = shipWindow,
            orderDeadline = orderDeadline,
            skippedDates = allSkippedDates,
        )
    }
}
