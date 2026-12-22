package com.faire.carts.producers

import com.faire.carts.BrandCartDetails
import com.faire.carts.producers.BrandCartDetailsDarkReadComparisonMetric.Labels.FIELD
import com.faire.carts.producers.BrandCartDetailsDarkReadComparisonMetric.Labels.RESULT
import com.faire.carts.producers.BrandCartDetailsDarkReadComparisonMetric.Labels.SOURCE
import com.faire.carts.producers.BrandCartDetailsDarkReadComparisonMetric.ResultValues
import com.faire.carts.producers.BrandCartDetailsDarkReadComparisonMetric.SourceValues
import com.faire.carts.producers.BrandCartDetailsDiscrepancyCheckConfig.Enabled
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.CART)
@ExtendWith(TestMetricsExtension::class)
internal class BrandCartDetailsComparisonProducerTest {

    private val producer = BrandCartDetailsComparisonProducer()

    private val brandCartToken = Token.generate<BRAND_CART>()
    private val cartToken = Token.generate<CART>()
    private val brandToken = Token.generate<BRAND>()
    private val lastComputedAt = DateTime(0)

    @Test
    fun `comparison records correct metrics when computed and persisted values match`() {
        val details = BrandCartDetails(
            brandCartToken = brandCartToken,
            cartToken = cartToken,
            brandToken = brandToken,
            containsSale = true,
            hasActiveTieredPromo = true,
            hasOpenEndedPromo = false,
            earliestPromoEndAt = lastComputedAt.plusDays(3),
            latestPromoEndAt = lastComputedAt.plusDays(5),
            latestPromoStartAt = lastComputedAt.minusDays(1),
            lastComputedAt = lastComputedAt,
        )

        producer.produce(
            persistedDetailsByToken = mapOf(brandCartToken to details),
            computedBrandCartDetailsByToken = mapOf(brandCartToken to details),
            discrepancyCheckMode = Enabled(source = SourceValues.CART_LIST, logDiscrepancies = true),
        )

        assertAllFieldsHaveResult(ResultValues.CORRECT, SourceValues.CART_LIST)
    }

    @Test
    fun `comparison ignores sub-second differences on TIMESTAMP(0) promo timestamps`() {
        val persisted = BrandCartDetails(
            brandCartToken = brandCartToken,
            cartToken = cartToken,
            brandToken = brandToken,
            containsSale = true,
            hasActiveTieredPromo = true,
            hasOpenEndedPromo = false,
            earliestPromoEndAt = lastComputedAt.plusDays(3).withMillisOfSecond(0),
            latestPromoEndAt = lastComputedAt.plusDays(5).withMillisOfSecond(0),
            latestPromoStartAt = lastComputedAt.minusDays(1).withMillisOfSecond(0),
            lastComputedAt = lastComputedAt,
        )
        val computed = persisted.copy(
            earliestPromoEndAt = persisted.earliestPromoEndAt!!.withMillisOfSecond(987),
            latestPromoEndAt = persisted.latestPromoEndAt!!.withMillisOfSecond(654),
            latestPromoStartAt = persisted.latestPromoStartAt!!.withMillisOfSecond(321),
        )

        producer.produce(
            persistedDetailsByToken = mapOf(brandCartToken to persisted),
            computedBrandCartDetailsByToken = mapOf(brandCartToken to computed),
            discrepancyCheckMode = Enabled(source = SourceValues.CART_LIST, logDiscrepancies = true),
        )

        assertAllFieldsHaveResult(ResultValues.CORRECT, SourceValues.CART_LIST)
    }

    @Test
    fun `comparison records missing metrics when persisted record does not exist`() {
        val computed = BrandCartDetails(
            brandCartToken = brandCartToken,
            cartToken = cartToken,
            brandToken = brandToken,
            containsSale = false,
            lastComputedAt = lastComputedAt,
        )

        producer.produce(
            persistedDetailsByToken = mapOf(),
            computedBrandCartDetailsByToken = mapOf(brandCartToken to computed),
            discrepancyCheckMode = Enabled(source = SourceValues.CART_LIST, logDiscrepancies = true),
        )

        assertAllFieldsHaveResult(ResultValues.MISSING, SourceValues.CART_LIST)
    }

    @Test
    fun `comparison records incorrect metrics when persisted values differ from computed`() {
        val persisted = BrandCartDetails(
            brandCartToken = brandCartToken,
            cartToken = cartToken,
            brandToken = brandToken,
            containsSale = true,
            hasActiveTieredPromo = false,
            hasOpenEndedPromo = true,
            earliestPromoEndAt = lastComputedAt.plusDays(2),
            latestPromoEndAt = lastComputedAt.plusDays(4),
            latestPromoStartAt = lastComputedAt.minusDays(2),
            lastComputedAt = lastComputedAt,
        )

        val computed = BrandCartDetails(
            brandCartToken = brandCartToken,
            cartToken = cartToken,
            brandToken = brandToken,
            containsSale = false,
            hasActiveTieredPromo = true,
            hasOpenEndedPromo = false,
            earliestPromoEndAt = lastComputedAt.plusDays(3),
            latestPromoEndAt = lastComputedAt.plusDays(4),
            latestPromoStartAt = lastComputedAt.minusDays(1),
            lastComputedAt = lastComputedAt,
        )

        producer.produce(
            persistedDetailsByToken = mapOf(brandCartToken to persisted),
            computedBrandCartDetailsByToken = mapOf(brandCartToken to computed),
            discrepancyCheckMode = Enabled(source = SourceValues.CART_LIST, logDiscrepancies = true),
        )

        assertFieldResult("containsSale", ResultValues.INCORRECT, SourceValues.CART_LIST)
        assertFieldResult("hasActiveTieredPromo", ResultValues.INCORRECT, SourceValues.CART_LIST)
        assertFieldResult("hasOpenEndedPromo", ResultValues.INCORRECT, SourceValues.CART_LIST)
        assertFieldResult("earliestPromoEndAt", ResultValues.INCORRECT, SourceValues.CART_LIST)
        assertFieldResult("latestPromoEndAt", ResultValues.CORRECT, SourceValues.CART_LIST)
        assertFieldResult("latestPromoStartAt", ResultValues.INCORRECT, SourceValues.CART_LIST)
    }

    @Test
    fun `no comparison when discrepancy check is disabled`() {
        val computed = BrandCartDetails(
            brandCartToken = brandCartToken,
            cartToken = cartToken,
            brandToken = brandToken,
            containsSale = false,
            lastComputedAt = lastComputedAt,
        )

        producer.produce(
            persistedDetailsByToken = mapOf(),
            computedBrandCartDetailsByToken = mapOf(brandCartToken to computed),
            discrepancyCheckMode = BrandCartDetailsDiscrepancyCheckConfig.Disabled,
        )

        assertThatMetric(BrandCartDetailsDarkReadComparisonMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    @Test
    fun `comparison records metrics with refresh source`() {
        val details = BrandCartDetails(
            brandCartToken = brandCartToken,
            cartToken = cartToken,
            brandToken = brandToken,
            containsSale = false,
            lastComputedAt = lastComputedAt,
        )

        producer.produce(
            persistedDetailsByToken = mapOf(brandCartToken to details),
            computedBrandCartDetailsByToken = mapOf(brandCartToken to details),
            discrepancyCheckMode = Enabled(source = SourceValues.REFRESH, logDiscrepancies = false),
        )

        assertAllFieldsHaveResult(ResultValues.CORRECT, SourceValues.REFRESH)
    }

    private fun assertFieldResult(field: String, result: String, source: String) {
        assertThatMetric(BrandCartDetailsDarkReadComparisonMetric)
            .withLabels(FIELD withValue field, RESULT withValue result, SOURCE withValue source)
            .hasCountOf(1)
    }

    private fun assertAllFieldsHaveResult(result: String, source: String) {
        listOf(
            "containsSale",
            "hasActiveTieredPromo",
            "hasOpenEndedPromo",
            "earliestPromoEndAt",
            "latestPromoEndAt",
            "latestPromoStartAt",
        ).forEach { assertFieldResult(it, result, source) }
    }
}
