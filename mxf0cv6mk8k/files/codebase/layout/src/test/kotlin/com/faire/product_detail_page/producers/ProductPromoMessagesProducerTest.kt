package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.brand.BrandMinimums
import com.faire.brand.LayoutBrandMinimumsMapper
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.CoreUserSessionCurrencyProvider
import com.faire.core.session.RetailerSessionData
import com.faire.layout.brands.LayoutBrandMinimumsRetailerFetcher
import com.faire.layout.exclusivity.LayoutExclusivityInfoTextResolver
import com.faire.layout.exclusivity.metrics.PdpExclusivityStateMetric
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.product_promo_messages.ProductPromoMessagesAssembly
import com.faire.product_promo_messages.ProductPromoMessagesService
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.Retailer
import com.faire.proto.data.RetailerOrderMinimumOverride
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val BRAND_TOKEN = Token.generate<BRAND>()
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val RETAILER_TOKEN = Token.generate<RETAILER>()

@TagProductArea(ProductArea.PRODUCT_PAGE)
@ExtendWith(TestMetricsExtension::class)
internal class ProductPromoMessagesProducerTest {
    private val brandMinimums = mockk<BrandMinimums>()
    private val layoutBrandMinimumsRetailerFetcher = mockk<LayoutBrandMinimumsRetailerFetcher>()
    private val productPromoMessagesService = mockk<ProductPromoMessagesService>()
    private val settings = mockk<Settings>()
    private val userSessionCurrencyProvider = mockk<CoreUserSessionCurrencyProvider>()

    private val producer = ProductPromoMessagesProducer(
        brandMinimums = brandMinimums,
        layoutBrandMinimumsRetailerFetcher = layoutBrandMinimumsRetailerFetcher,
        productPromoMessagesService = productPromoMessagesService,
        settings = settings,
        userSessionCurrencyProvider = userSessionCurrencyProvider,
    )

    private val brand = Brand(token = BRAND_TOKEN.id)
    private val retailer = Retailer(token = RETAILER_TOKEN.id, country = "USA")
    private val sessionData = mockk<RetailerSessionData>(relaxed = true)

    private val brandMinimumsRetailer = BrandMinimums.BrandMinimumsRetailer(
        token = RETAILER_TOKEN,
        orderMinimumOverrides = listOf(RetailerOrderMinimumOverride(brandToken = BRAND_TOKEN.id)),
        country = Country.USA,
        state = null,
        lastOrderAt = null,
        prioritizeReorderMin = false,
    )
    private val brandMinimum = moneyOf(250_00, USD)

    private val messages = listOf(
        InformationMessage(style = InformationMessage.Style.PROMO, text = "20% off first order"),
    )

    @BeforeEach
    fun setUp() {
        every { settings.get(sessionData, PDP_INFO_HIERARCHY_REDESIGN_ATF_260810) } returns true
    }

    // The overrides only reach the minimum when the fetcher is asked about this brand, and the minimum only
    // reaches the service if it is threaded through, so both stubs match exact arguments rather than any().
    @Test
    fun `produces the promo messages the service builds, from the fetched brand minimum`() {
        stubBrandMinimum()
        stubService(brandMinimum = brandMinimum)

        assertThat(producer.produces(PRODUCT_TOKEN, retailer, brand, sessionData)).isEqualTo(messages)
    }

    // Both flags are cross-producer coupling: ProductHeaderTagBadgesProducer re-parses these messages into
    // badges, so suppressing them here would remove the badges. Stubbing on the exact values means flipping
    // either one leaves the call unstubbed and fails.
    @Test
    fun `keeps the banner-suppression and free-shipping flags the badges depend on`() {
        stubBrandMinimum()
        every {
            productPromoMessagesService.getProductPromoMessages(
                retailer = retailer,
                productToken = PRODUCT_TOKEN,
                brand = brand,
                brandMinimum = brandMinimum,
                hideBrandPromoFreeShipping = true,
                suppressBannersUnderAboveTheFoldRedesign = false,
            )
        } returns ProductPromoMessagesAssembly(messages = messages)

        assertThat(producer.produces(PRODUCT_TOKEN, retailer, brand, sessionData)).isEqualTo(messages)
    }

    @Test
    fun `does not record the exclusivity state metric for the badge path`() {
        stubBrandMinimum()
        stubService(
            brandMinimum = brandMinimum,
            assembly = ProductPromoMessagesAssembly(
                messages = messages,
                exclusivity = LayoutExclusivityInfoTextResolver.Resolution(state = State.BLOCKED, message = null),
            ),
        )

        producer.produces(PRODUCT_TOKEN, retailer, brand, sessionData)

        assertThatMetric(PdpExclusivityStateMetric).withAnyLabels().recordedNoMetrics()
    }

    // The monolith computes no minimum for a logged-out retailer, so the service receives a null rather than a
    // zero. The fetcher is a strict mock, so reaching it without a retailer would throw.
    @Test
    fun `produces messages with no brand minimum for a logged-out session`() {
        stubService(brandMinimum = null, retailer = null)

        assertThat(producer.produces(PRODUCT_TOKEN, retailer = null, brand = brand, sessionData = sessionData))
            .isEqualTo(messages)
    }

    // The redesign gate is the producer's first line; off means the whole list is empty and the service is never
    // consulted. The service is a strict mock, so a producer that skipped the gate would throw here.
    @Test
    fun `produces nothing when the above-the-fold redesign is off`() {
        every { settings.get(sessionData, PDP_INFO_HIERARCHY_REDESIGN_ATF_260810) } returns false

        assertThat(producer.produces(PRODUCT_TOKEN, retailer, brand, sessionData)).isEmpty()
    }

    private fun stubBrandMinimum() {
        every { userSessionCurrencyProvider.get() } returns USD
        every {
            layoutBrandMinimumsRetailerFetcher.get(retailer, listOf(BRAND_TOKEN))
        } returns brandMinimumsRetailer
        every {
            brandMinimums.getEffectiveBrandMinimum(
                brandMinimumsRetailer,
                LayoutBrandMinimumsMapper.toBrandMinimumsBrand(brand),
                USD,
            )
        } returns brandMinimum
    }

    private fun stubService(
        brandMinimum: FaireMoney?,
        retailer: Retailer? = this.retailer,
        assembly: ProductPromoMessagesAssembly = ProductPromoMessagesAssembly(messages = messages),
    ) {
        every {
            productPromoMessagesService.getProductPromoMessages(
                retailer = retailer,
                productToken = PRODUCT_TOKEN,
                brand = brand,
                brandMinimum = brandMinimum,
                hideBrandPromoFreeShipping = true,
                suppressBannersUnderAboveTheFoldRedesign = false,
            )
        } returns assembly
    }
}
