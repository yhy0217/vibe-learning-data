package com.faire.layout.retailer_assistant

import com.faire.api.RuntimeTimeoutException
import com.faire.brand.reviews.BrandRatingFormatter
import com.faire.common.Descriptions
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.time.TestClock
import com.faire.exclusivity.ExclusivityAreaBlockCalculator.BlockedBrands
import com.faire.layout.retailer_assistant.RetailerAssistantBrandMinimumsLoader.BrandMinimumAmounts
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Labels.LOADER
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Labels.REASON
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Loader
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Reason
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason
import com.faire.proto.data.RetailerAssistantBrand
import com.faire.proto.data.RetailerAssistantBrand.ShippingAndBenefits
import com.faire.proto.data.RetailerAssistantBrand.ShippingAndBenefits.FreeShippingOffer
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.layout.LayoutBrand
import com.faire.settings.CoreBrandTagSetting
import com.faire.settings.Settings
import com.faire.settings.definitions.RetailerOrBrandOrSessionIdentifier
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource

private val BRAND_TOKEN = Token.generate<BRAND>()
private val RETAILER_TOKEN = Token.generate<RETAILER>()
private const val ENGLISH_DESCRIPTION = "Hand-thrown ceramics from our Berlin studio."
private val BRAND_WRITTEN_DESCRIPTION = "Handgemachte Keramik aus unserem Berliner Atelier. ".repeat(40)
private val INSIDER_BENEFITS = ApplicableMembershipBenefits(
    benefits = listOf(ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING),
)
private val FIRST_ORDER_OFFER = FreeShippingOffer(reason = FreeShippingReason.FIRST_ORDER_FREE_SHIPPING)
private val MINIMUMS = BrandMinimumAmounts(
    firstOrderMinimumAmount = FaireMoney(amountCents = 15_000, currency = "USD"),
    reorderMinimumAmount = FaireMoney(amountCents = 10_000, currency = "USD"),
    effectiveMinimumOrderAmount = FaireMoney(amountCents = 15_000, currency = "USD"),
    faireSourceMinimumOrderAmount = null,
)

@TagProductArea(ProductArea.AI_TOOLS)
@ExtendWith(TestMetricsExtension::class)
internal class RetailerAssistantBrandsProducerTest {
    private val producer = RetailerAssistantBrandsProducer(
        brandRatingFormatter = mockk<BrandRatingFormatter> {
            every { getUnformattedBrandRating(null) } returns null
        },
        deliveryEstimator = mockk {
            every { estimateBrand(any(), any()) } returns RetailerAssistantBrand.DeliveryEstimate()
        },
        clock = TestClock(DateTime(2026, 11, 17, 12, 0, DateTimeZone.UTC)),
        settings = mockk<Settings> {
            every {
                get(
                    identifier = any<RetailerOrBrandOrSessionIdentifier>(),
                    setting = CoreBrandTagSetting.ALLOWED_BRAND_TAG_DEFINITIONS,
                )
            } returns setOf()
        },
    )

    @Test
    fun `returns the brand's localized description`() {
        val brand = produce(localizedDescriptionsByBrandToken = mapOf(BRAND_TOKEN to ENGLISH_DESCRIPTION))

        assertThat(brand.description).isEqualTo(ENGLISH_DESCRIPTION)
    }

    @Test
    fun `falls back to the truncated brand-written description without a localized description`() {
        val brand = produce()

        assertThat(brand.description).isEqualTo(
            Descriptions.truncate(BRAND_WRITTEN_DESCRIPTION, Descriptions.MAX_BRAND_DESCRIPTION_LENGTH),
        )
    }

    @Test
    fun `sets insider benefits and free-shipping offers when both lookups succeed`() {
        val brand = produce(
            insiderBenefits = Result.success(mapOf(BRAND_TOKEN to INSIDER_BENEFITS)),
            freeShippingOffers = Result.success(mapOf(BRAND_TOKEN to listOf(FIRST_ORDER_OFFER))),
        )

        assertThat(brand.insiderBenefits).isEqualTo(INSIDER_BENEFITS)
        assertThat(brand.shippingAndBenefits)
            .isEqualTo(ShippingAndBenefits(freeShippingOffers = listOf(FIRST_ORDER_OFFER)))
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `defaults a brand without insider benefits or offers to empty benefits and no offers`() {
        val brand = produce()

        assertThat(brand.insiderBenefits).isEqualTo(ApplicableMembershipBenefits())
        assertThat(brand.shippingAndBenefits).isEqualTo(ShippingAndBenefits(freeShippingOffers = listOf()))
    }

    @Test
    fun `leaves insider benefits unset and records a timeout when the insider lookup times out`() {
        val brand = produce(insiderBenefits = Result.failure(RuntimeTimeoutException("insider timed out")))

        assertThat(brand.insiderBenefits).isNull()
        assertThat(brand.shippingAndBenefits).isNotNull()
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue Loader.INSIDER_BENEFITS, REASON withValue Reason.TIMEOUT)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `leaves shipping and benefits unset and records a failure when the free-shipping lookup fails`() {
        val brand = produce(freeShippingOffers = Result.failure(IllegalStateException("retailers-web unavailable")))

        assertThat(brand.shippingAndBenefits).isNull()
        assertThat(brand.insiderBenefits).isNotNull()
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue Loader.FREE_SHIPPING_OFFERS, REASON withValue Reason.FAILURE)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `leaves shipping and benefits unset without recording a failure when an upstream lookup was unavailable`() {
        val brand = produce(freeShippingOffers = Result.success(null))

        with(brand) {
            assertThat(shippingAndBenefits).isNull()
            assertThat(insiderBenefits).isNotNull()
        }
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `sets the loaded minimums on the brand`() {
        val brand = produce(minimumsByBrandToken = mapOf(BRAND_TOKEN to MINIMUMS))

        assertThat(brand.firstOrderMinimumAmount).isEqualTo(MINIMUMS.firstOrderMinimumAmount)
        assertThat(brand.reorderMinimumAmount).isEqualTo(MINIMUMS.reorderMinimumAmount)
        assertThat(brand.minimumOrderAmount).isEqualTo(MINIMUMS.effectiveMinimumOrderAmount)
    }

    @Test
    fun `returns the brand without minimums when none were loaded for it`() {
        val brand = produce(minimumsByBrandToken = mapOf())

        assertThat(brand.brandToken).isEqualTo(BRAND_TOKEN.id)
        assertThat(brand.firstOrderMinimumAmount).isNull()
        assertThat(brand.reorderMinimumAmount).isNull()
        assertThat(brand.minimumOrderAmount).isNull()
        assertThat(brand.faireSourceMinimumOrderAmount).isNull()
    }

    @Test
    fun `returns empty without recording loader metrics when there are no returned brands`() {
        val brands = producer.produces(
            sessionData = FakeRetailerSessionData(RETAILER_TOKEN),
            returnedBrandsByToken = mapOf(),
            minimumsByBrandToken = mapOf(),
            reviewSummariesByBrandToken = mapOf(),
            localizedDescriptionsByBrandToken = mapOf(),
            orderedBrandTokens = setOf(),
            deliveryContext = RetailerAssistantDeliveryContext(
                retailerToken = RETAILER_TOKEN,
                shipsTo = null,
                shipsFromByAddressToken = mapOf(),
            ),
            insiderBenefits = Result.failure(IllegalStateException("insider unavailable")),
            freeShippingOffers = Result.failure(IllegalStateException("free shipping unavailable")),
            exclusivityBlockedBrands = BlockedBrands.EMPTY,
        )

        assertThat(brands).isEmpty()
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `sets BLOCKED exclusivity blocking state when brand is area blocked`() {
        val brand = produce(
            exclusivityBlockedBrands = BlockedBrands(
                areaBlocked = setOf(BRAND_TOKEN),
                zipCodeBlocked = setOf(BRAND_TOKEN),
            ),
        )

        assertThat(brand.exclusivity).isEqualTo(
            RetailerAssistantBrand.Exclusivity(blockingState = ExclusivityAvailabilityState.State.BLOCKED),
        )
    }

    @Test
    fun `sets ZIPCODE_BLOCKED when brand is only zipcode blocked`() {
        val brand = produce(
            exclusivityBlockedBrands = BlockedBrands(
                areaBlocked = setOf(),
                zipCodeBlocked = setOf(BRAND_TOKEN),
            ),
        )

        assertThat(brand.exclusivity).isEqualTo(
            RetailerAssistantBrand.Exclusivity(blockingState = ExclusivityAvailabilityState.State.ZIPCODE_BLOCKED),
        )
    }

    @Test
    fun `sets empty exclusivity when resolved as not blocked and leaves exclusivity unset when unresolved`() {
        val notBlockedBrand = produce(
            exclusivityBlockedBrands = BlockedBrands.EMPTY,
        )
        val unresolvedBrand = produce(exclusivityBlockedBrands = null)

        assertThat(notBlockedBrand.exclusivity).isEqualTo(RetailerAssistantBrand.Exclusivity(blockingState = null))
        assertThat(unresolvedBrand.exclusivity).isNull()
    }

    @Test
    fun `sets isTopShop to true when LayoutBrand isTopShop is true`() {
        val brand = produce(isTopShop = true)

        assertThat(brand.isTopShop).isTrue()
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = [false])
    fun `sets isTopShop to false when LayoutBrand isTopShop is false or null`(isTopShop: Boolean?) {
        val brand = produce(isTopShop = isTopShop)

        assertThat(brand.isTopShop).isFalse()
    }

    @Test
    fun `sets madeInCountry from LayoutBrand madeInCountry`() {
        val withCountry = produce(madeInCountry = "FRA")
        val withoutCountry = produce(madeInCountry = null)

        assertThat(withCountry.madeInCountry).isEqualTo(ISO3166Alpha3.FRA)
        assertThat(withoutCountry.madeInCountry).isNull()
    }

    private fun produce(
        localizedDescriptionsByBrandToken: Map<Token<BRAND>, String> = mapOf(),
        minimumsByBrandToken: Map<Token<BRAND>, BrandMinimumAmounts> = mapOf(BRAND_TOKEN to MINIMUMS),
        insiderBenefits: Result<Map<Token<BRAND>, ApplicableMembershipBenefits>> = Result.success(mapOf()),
        freeShippingOffers: Result<Map<Token<BRAND>, List<FreeShippingOffer>>?> = Result.success(mapOf()),
        exclusivityBlockedBrands: BlockedBrands? = BlockedBrands.EMPTY,
        isTopShop: Boolean? = null,
        madeInCountry: String? = null,
    ): RetailerAssistantBrand {
        val brand = LayoutBrand(
            token = BRAND_TOKEN.id,
            active = true,
            name = "Keramik Studio",
            description = BRAND_WRITTEN_DESCRIPTION,
            isTopShop = isTopShop,
            madeInCountry = madeInCountry,
        )
        return producer.produces(
            sessionData = FakeRetailerSessionData(RETAILER_TOKEN),
            returnedBrandsByToken = mapOf(BRAND_TOKEN to brand),
            minimumsByBrandToken = minimumsByBrandToken,
            reviewSummariesByBrandToken = mapOf(),
            localizedDescriptionsByBrandToken = localizedDescriptionsByBrandToken,
            orderedBrandTokens = setOf(),
            deliveryContext = RetailerAssistantDeliveryContext(
                retailerToken = RETAILER_TOKEN,
                shipsTo = null,
                shipsFromByAddressToken = mapOf(),
            ),
            insiderBenefits = insiderBenefits,
            freeShippingOffers = freeShippingOffers,
            exclusivityBlockedBrands = exclusivityBlockedBrands,
        ).getValue(BRAND_TOKEN)
    }
}
