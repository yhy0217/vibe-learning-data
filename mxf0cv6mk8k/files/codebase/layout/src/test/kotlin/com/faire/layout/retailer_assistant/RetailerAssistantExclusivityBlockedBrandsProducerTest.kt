package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.FakeRetailerSessionData
import com.faire.exclusivity.ExclusivityAreaBlockCalculator
import com.faire.exclusivity.ExclusivityAreaBlockCalculator.BlockedBrands
import com.faire.layout.exclusivity.metrics.ExclusivityAreaBlockUnresolvedMetric
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.layout.LayoutRetailer
import com.faire.settings.ExclusivitySetting.ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val AREA_BLOCKED_BRAND = Token.generate<BRAND>()
private val ZIP_BLOCKED_BRAND = Token.generate<BRAND>()

@TagProductArea(ProductArea.AI_TOOLS)
@ExtendWith(TestMetricsExtension::class)
internal class RetailerAssistantExclusivityBlockedBrandsProducerTest {
    private val calculator = mockk<ExclusivityAreaBlockCalculator>()
    private val settings = mockk<Settings>()
    private val producer = RetailerAssistantExclusivityBlockedBrandsProducer(calculator, settings)

    @Test
    fun `returns blocked brands from calculator`() {
        val blocked = BlockedBrands(
            areaBlocked = setOf(AREA_BLOCKED_BRAND),
            zipCodeBlocked = setOf(ZIP_BLOCKED_BRAND),
        )
        every { settings.get(RETAILER_TOKEN, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915) } returns true
        every { calculator.getBlockedBrandsForRetailer(RETAILER_TOKEN) } returns blocked

        val result = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(),
            sessionData = FakeRetailerSessionData(RETAILER_TOKEN),
            layoutRetailer = LayoutRetailer(token = RETAILER_TOKEN.id, isOnlineOnly = false),
        )

        assertThat(result).isEqualTo(blocked)
        MetricAssert.assertThatMetric(ExclusivityAreaBlockUnresolvedMetric).recordedNoMetrics()
    }

    @Test
    fun `skips settings and calculator when includeBrands is false`() {
        val result = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(includeBrands = false),
            sessionData = FakeRetailerSessionData(RETAILER_TOKEN),
            layoutRetailer = LayoutRetailer(token = RETAILER_TOKEN.id, isOnlineOnly = false),
        )

        assertThat(result).isEqualTo(BlockedBrands.EMPTY)
        MetricAssert.assertThatMetric(ExclusivityAreaBlockUnresolvedMetric).recordedNoMetrics()
    }

    @Test
    fun `skips calculator when exclusivity agreements setting is disabled`() {
        every { settings.get(RETAILER_TOKEN, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915) } returns false

        val result = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(),
            sessionData = FakeRetailerSessionData(RETAILER_TOKEN),
            layoutRetailer = LayoutRetailer(token = RETAILER_TOKEN.id, isOnlineOnly = false),
        )

        assertThat(result).isEqualTo(BlockedBrands.EMPTY)
    }

    @Test
    fun `skips settings and calculator for online-only retailers`() {
        val result = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(),
            sessionData = FakeRetailerSessionData(RETAILER_TOKEN),
            layoutRetailer = LayoutRetailer(token = RETAILER_TOKEN.id, isOnlineOnly = true),
        )

        assertThat(result).isEqualTo(BlockedBrands.EMPTY)
    }

    @Test
    fun `returns null without calling calculator when layout retailer is null`() {
        every { settings.get(RETAILER_TOKEN, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915) } returns true

        val result = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(),
            sessionData = FakeRetailerSessionData(RETAILER_TOKEN),
            layoutRetailer = null,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `returns null and records unresolved metric when calculator returns null`() {
        every { settings.get(RETAILER_TOKEN, ENABLE_EXCLUSIVITY_AGREEMENTS_FOR_RETAILERS_230915) } returns true
        every { calculator.getBlockedBrandsForRetailer(RETAILER_TOKEN) } returns null

        val result = producer.produces(
            request = BatchFetchRetailerAssistantProductsAndBrandsRequest(),
            sessionData = FakeRetailerSessionData(RETAILER_TOKEN),
            layoutRetailer = LayoutRetailer(token = RETAILER_TOKEN.id, isOnlineOnly = false),
        )

        assertThat(result).isNull()
        MetricAssert.assertThatMetric(ExclusivityAreaBlockUnresolvedMetric).hasCountOf(1)
    }
}
