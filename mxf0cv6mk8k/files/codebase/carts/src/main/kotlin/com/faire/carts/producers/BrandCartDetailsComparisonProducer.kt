package com.faire.carts.producers

import com.faire.carts.BrandCartDetails
import com.faire.carts.producers.BrandCartDetailsDarkReadComparisonMetric.Labels.FIELD
import com.faire.carts.producers.BrandCartDetailsDarkReadComparisonMetric.Labels.RESULT
import com.faire.carts.producers.BrandCartDetailsDarkReadComparisonMetric.Labels.SOURCE
import com.faire.carts.producers.BrandCartDetailsDarkReadComparisonMetric.ResultValues
import com.faire.carts.producers.BrandCartDetailsDiscrepancyCheckConfig.Enabled
import com.faire.carts.producers.qualifiers.BrandCartDetailsDiscrepancyCheck
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class BrandCartDetailsComparisonProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        @PersistedBrandCartDetails persistedDetailsByToken: Map<Token<BRAND_CART>, BrandCartDetails>,
        @ComputedBrandCartDetails computedBrandCartDetailsByToken: Map<Token<BRAND_CART>, BrandCartDetails>,
        @BrandCartDetailsDiscrepancyCheck discrepancyCheckMode: BrandCartDetailsDiscrepancyCheckConfig,
    ): Boolean {
        if (computedBrandCartDetailsByToken.isEmpty()) return false

        val mode = discrepancyCheckMode as? Enabled ?: return false

        for ((brandCartToken, computed) in computedBrandCartDetailsByToken) {
            val persisted = persistedDetailsByToken[brandCartToken]
            compareAndRecordMetrics(brandCartToken, computed, persisted, mode.source, mode.logDiscrepancies)
        }

        return true
    }

    private fun compareAndRecordMetrics(
        brandCartToken: Token<BRAND_CART>,
        computed: BrandCartDetails,
        persisted: BrandCartDetails?,
        source: String,
        logDiscrepancies: Boolean,
    ) {
        val discrepanciesMetadata = mutableMapOf<String, Any>("brandCartToken" to brandCartToken.id)

        if (persisted == null) {
            if (logDiscrepancies) {
                logger.warn("BrandCartDetails dark read: no persisted record found", discrepanciesMetadata)
            }
            recordMissingPersistedMetrics(source)
            return
        }

        fun <T : Any> compareField(field: String, computedValue: T?, persistedValue: T?) {
            val isMatch = computedValue == persistedValue
            val result = if (isMatch) ResultValues.CORRECT else ResultValues.INCORRECT
            BrandCartDetailsDarkReadComparisonMetric.increment(FIELD withValue field, RESULT withValue result, SOURCE withValue source)
            if (!isMatch) {
                discrepanciesMetadata["$field.persisted"] = persistedValue ?: "null"
                discrepanciesMetadata["$field.computed"] = computedValue ?: "null"
            }
        }

        compareField("containsSale", computed.containsSale, persisted.containsSale)
        compareField("hasActiveTieredPromo", computed.hasActiveTieredPromo, persisted.hasActiveTieredPromo)
        compareField("hasOpenEndedPromo", computed.hasOpenEndedPromo, persisted.hasOpenEndedPromo)
        compareField(
            "earliestPromoEndAt",
            computed.earliestPromoEndAt?.withMillisOfSecond(0),
            persisted.earliestPromoEndAt?.withMillisOfSecond(0),
        )
        compareField(
            "latestPromoEndAt",
            computed.latestPromoEndAt?.withMillisOfSecond(0),
            persisted.latestPromoEndAt?.withMillisOfSecond(0),
        )
        compareField(
            "latestPromoStartAt",
            computed.latestPromoStartAt?.withMillisOfSecond(0),
            persisted.latestPromoStartAt?.withMillisOfSecond(0),
        )

        if (logDiscrepancies && discrepanciesMetadata.size > 1) {
            logger.warn("BrandCartDetails dark read discrepancies found", discrepanciesMetadata)
        }
    }

    private fun recordMissingPersistedMetrics(source: String) {
        val sourceLabel = SOURCE withValue source
        val resultLabel = RESULT withValue ResultValues.MISSING
        BrandCartDetailsDarkReadComparisonMetric.increment(FIELD withValue "containsSale", resultLabel, sourceLabel)
        BrandCartDetailsDarkReadComparisonMetric.increment(FIELD withValue "hasActiveTieredPromo", resultLabel, sourceLabel)
        BrandCartDetailsDarkReadComparisonMetric.increment(FIELD withValue "hasOpenEndedPromo", resultLabel, sourceLabel)
        BrandCartDetailsDarkReadComparisonMetric.increment(FIELD withValue "earliestPromoEndAt", resultLabel, sourceLabel)
        BrandCartDetailsDarkReadComparisonMetric.increment(FIELD withValue "latestPromoEndAt", resultLabel, sourceLabel)
        BrandCartDetailsDarkReadComparisonMetric.increment(FIELD withValue "latestPromoStartAt", resultLabel, sourceLabel)
    }
}
