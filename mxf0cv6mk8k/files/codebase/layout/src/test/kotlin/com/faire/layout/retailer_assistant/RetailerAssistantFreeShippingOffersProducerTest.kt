package com.faire.layout.retailer_assistant

import com.faire.api.RuntimeTimeoutException
import com.faire.brand.promos.FaireFundedPromo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.retailer_assistant.RetailerAssistantFreeShippingOffersResolver.RetailerContext
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Labels.LOADER
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Labels.REASON
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Loader
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Reason
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.RetailerAssistantBrand.ShippingAndBenefits.FreeShippingOffer
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.retailers.free_shipping.DetailedFreeShippingReason
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

private val BRAND_TOKEN = Token.generate<BRAND>()
private val RETURNED_BRAND = LayoutBrand(token = BRAND_TOKEN.id, active = true, name = "Keramik Studio")
private val FIRST_ORDER_OFFER = FreeShippingOffer(reason = FreeShippingReason.FIRST_ORDER_FREE_SHIPPING)

@TagProductArea(ProductArea.AI_TOOLS)
@ExtendWith(TestMetricsExtension::class)
internal class RetailerAssistantFreeShippingOffersProducerTest {
    private val retailerContext = mockk<RetailerContext>()
    private val resolver = mockk<RetailerAssistantFreeShippingOffersResolver>()
    private val producer = RetailerAssistantFreeShippingOffersProducer(resolver)

    @Test
    fun `resolves free-shipping offers when all upstream lookups succeed`() {
        val expected = mapOf(BRAND_TOKEN to listOf(FIRST_ORDER_OFFER))
        every { resolver.resolve(retailerContext, any(), any()) } returns expected

        val result = produce()

        assertThat(result).isEqualTo(expected)
        MetricAssert.assertThatMetric(RetailerAssistantLoaderUnavailableMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `returns empty offers without recording loader metrics when there are no returned brands`() {
        val result = produce(
            returnedBrands = listOf(),
            retailerContext = Result.failure(RuntimeTimeoutException("retailer context timed out")),
            promoCollectionsByBrand = Result.failure(IllegalStateException("promo collections unavailable")),
        )

        assertThat(result).isEmpty()
        verify(exactly = 0) { resolver.resolve(any(), any(), any()) }
        MetricAssert.assertThatMetric(RetailerAssistantLoaderUnavailableMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `returns empty offers when retailer context is absent`() {
        val result = produce(retailerContext = Result.success(null))

        assertThat(result).isEmpty()
        verify(exactly = 0) { resolver.resolve(any(), any(), any()) }
        MetricAssert.assertThatMetric(RetailerAssistantLoaderUnavailableMetric).withAnyLabels().recordedNoMetrics()
    }

    @ParameterizedTest
    @MethodSource("stageOneLoaderFailures")
    fun `records the failing stage-one loader and returns null`(loader: Loader, reason: Reason, failure: Throwable) {
        val result = when (loader) {
            Loader.FREE_SHIPPING_RETAILER_CONTEXT -> produce(retailerContext = Result.failure(failure))
            Loader.BRAND_PROMO_COLLECTIONS -> produce(promoCollectionsByBrand = Result.failure(failure))
            Loader.FAIRE_FUNDED_PROMOS -> produce(faireFundedPromosByBrand = Result.failure(failure))
            Loader.GUARANTEED_FREE_SHIPPING_THRESHOLDS ->
                produce(guaranteedFreeShippingThresholdsByBrand = Result.failure(failure))
            Loader.INSIDER_FREE_SHIPPING_REASONS ->
                produce(insiderFreeShippingReasonsByBrandToken = Result.failure(failure))
            Loader.INSIDER_BENEFITS,
            Loader.FREE_SHIPPING_OFFERS,
            Loader.PRODUCT_BADGES,
            Loader.PRODUCT_BI_SIGNALS,
            -> error("Unexpected loader $loader")
        }

        assertThat(result).isNull()
        verify(exactly = 0) { resolver.resolve(any(), any(), any()) }
        MetricAssert.assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue loader, REASON withValue reason)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `records all failing stage-one loaders when multiple lookups fail in the same request`() {
        val result = produce(
            promoCollectionsByBrand = Result.failure(RuntimeTimeoutException("promo collections timed out")),
            faireFundedPromosByBrand = Result.failure(IllegalStateException("promos unavailable")),
        )

        assertThat(result).isNull()
        verify(exactly = 0) { resolver.resolve(any(), any(), any()) }
        MetricAssert.assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue Loader.BRAND_PROMO_COLLECTIONS, REASON withValue Reason.TIMEOUT)
            .hasCountOf(1)
        MetricAssert.assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue Loader.FAIRE_FUNDED_PROMOS, REASON withValue Reason.FAILURE)
            .hasCountOf(1)
        assertThat(Loader.entries - setOf(Loader.BRAND_PROMO_COLLECTIONS, Loader.FAIRE_FUNDED_PROMOS))
            .allSatisfy { otherLoader ->
                MetricAssert.assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
                    .withAnyLabels()
                    .withLabels(LOADER withValue otherLoader)
                    .recordedNoMetrics()
            }
    }

    @Test
    fun `returns null without recording a duplicate metric when applicable Insider benefits failed`() {
        val result = produce(applicableBenefitsByBrandToken = Result.failure(RuntimeTimeoutException("insider")))

        assertThat(result).isNull()
        verify(exactly = 0) { resolver.resolve(any(), any(), any()) }
        MetricAssert.assertThatMetric(RetailerAssistantLoaderUnavailableMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun produce(
        returnedBrands: List<LayoutBrand> = listOf(RETURNED_BRAND),
        retailerContext: Result<RetailerContext?> = Result.success(this.retailerContext),
        promoCollectionsByBrand: Result<Map<Token<BRAND>, List<BrandPromoCollection>>> = Result.success(mapOf()),
        faireFundedPromosByBrand: Result<Map<Token<BRAND>, FaireFundedPromo>> = Result.success(mapOf()),
        guaranteedFreeShippingThresholdsByBrand: Result<Map<Token<BRAND>, FaireMoney?>> = Result.success(mapOf()),
        applicableBenefitsByBrandToken: Result<Map<Token<BRAND>, ApplicableMembershipBenefits>> =
            Result.success(mapOf()),
        insiderFreeShippingReasonsByBrandToken: Result<Map<Token<BRAND>, DetailedFreeShippingReason>?> =
            Result.success(null),
    ): Map<Token<BRAND>, List<FreeShippingOffer>>? {
        return producer.produces(
            retailerContext = retailerContext,
            returnedBrands = returnedBrands,
            promoCollectionsByBrand = promoCollectionsByBrand,
            faireFundedPromosByBrand = faireFundedPromosByBrand,
            guaranteedFreeShippingThresholdsByBrand = guaranteedFreeShippingThresholdsByBrand,
            applicableBenefitsByBrandToken = applicableBenefitsByBrandToken,
            insiderFreeShippingReasonsByBrandToken = insiderFreeShippingReasonsByBrandToken,
        )
    }

    companion object {
        @JvmStatic
        fun stageOneLoaderFailures(): Stream<Arguments> {
            val loaders = listOf(
                Loader.FREE_SHIPPING_RETAILER_CONTEXT,
                Loader.BRAND_PROMO_COLLECTIONS,
                Loader.FAIRE_FUNDED_PROMOS,
                Loader.GUARANTEED_FREE_SHIPPING_THRESHOLDS,
                Loader.INSIDER_FREE_SHIPPING_REASONS,
            )
            return loaders.flatMap { loader ->
                listOf(
                    Arguments.of(loader, Reason.TIMEOUT, RuntimeTimeoutException("$loader timed out")),
                    Arguments.of(loader, Reason.FAILURE, IllegalStateException("$loader failed")),
                )
            }.stream()
        }
    }
}
