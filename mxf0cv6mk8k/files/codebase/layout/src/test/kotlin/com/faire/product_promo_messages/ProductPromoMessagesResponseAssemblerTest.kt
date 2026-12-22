package com.faire.product_promo_messages

import com.faire.address.Country
import com.faire.brand.BrandMinimums
import com.faire.brand.BrandMinimums.BrandMinimumsRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.CoreUserSessionCurrencyProvider
import com.faire.core.session.SessionData
import com.faire.layout.brands.LayoutBrandMinimumsRetailerFetcher
import com.faire.layout.exclusivity.LayoutExclusivityInfoTextResolver
import com.faire.layout.exclusivity.metrics.PdpExclusivityStateMetric
import com.faire.layout.exclusivity.metrics.PdpExclusivityStateMetric.Endpoint.PRODUCT_PROMO_MESSAGES
import com.faire.layout.exclusivity.metrics.PdpExclusivityStateMetric.Labels
import com.faire.layout.persistence.DbProduct
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator
import com.faire.layout.shipments.LayoutImportShipmentInfoGenerator.ProductPageShipsFromInfo
import com.faire.pdp.margin_flag.GoodMarginFlagMessageGenerator
import com.faire.product_detail_page.PdpHeaderTagBadgesFetcher
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.BRAND_PROMO
import com.faire.proto.data.InformationMessage.Type.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.PdpMarginFlag
import com.faire.proto.data.Product
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.PromoDisplayText
import com.faire.proto.data.Retailer
import com.faire.proto.exclusivity_agreement.client.ExclusivityAvailabilityState.State
import com.faire.proto.layout.shared.HeaderTag
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.APPEND_FREE_SHIPPING_THRESHOLD_TEXT_TO_INFORMATION_MESSAGE_V2
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val BRAND_TOKEN = Token.generate<BRAND>()

private const val SHIPS_FROM_TEXT = "Ships from Italy"
private const val GUARANTEED_FREE_SHIPPING_TEXT = "Free shipping over \$500"

private val BRAND_PROMO_MESSAGE = InformationMessage(type = BRAND_PROMO, text = "10% off")
private val GUARANTEED_FREE_SHIPPING_MESSAGE = InformationMessage(
    type = GUARANTEED_FREE_SHIPPING_THRESHOLD,
    text = GUARANTEED_FREE_SHIPPING_TEXT,
)
private val WRONG_FLAGS_MESSAGE = InformationMessage(type = BRAND_PROMO, text = "assembled with the badge flags")
private val FINAL_SALE_TAG = HeaderTag(ctaText = "Final sale")

@TagProductArea(ProductArea.BRAND_PROMOS)
@ExtendWith(TestMetricsExtension::class)
internal class ProductPromoMessagesResponseAssemblerTest {

    private val brand = Brand(token = BRAND_TOKEN.id, madeIn = Country.ITA.iso3166alpha3.name)
    private val retailer = Retailer(token = RETAILER_TOKEN.id)

    private val brandMinimums = mockk<BrandMinimums> {
        every { getEffectiveBrandMinimum(any(), any(), any()) } returns mockk<FaireMoney>()
    }
    private val layoutBrandMinimumsRetailerFetcher = mockk<LayoutBrandMinimumsRetailerFetcher> {
        every { get(any(), any()) } returns mockk<BrandMinimumsRetailer>()
    }
    private val layoutImportShipmentInfoGenerator = mockk<LayoutImportShipmentInfoGenerator>()
    private val pdpHeaderTagBadgesFetcher = mockk<PdpHeaderTagBadgesFetcher> {
        every { fetch(any(), any(), any(), any()) } returns listOf()
    }
    private val pdpShippingAndReturnPoliciesSectionService =
        mockk<PdpShippingAndReturnPoliciesSectionService> {
            every {
                generateProductPromoMessagesResponse(any(), any(), any(), any(), any())
            } answers {
                ProductPromoMessagesResponse(promoMessages = arg(2), importShipmentInfo = arg(3))
            }
        }
    private val productPromoMessagesService = mockk<ProductPromoMessagesService>()
    private val settings = mockk<Settings>()
    private val wireCache = mockk<WireCache>()
    private val goodMarginFlagMessageGenerator = mockk<GoodMarginFlagMessageGenerator>()
    private val sessionData = mockk<SessionData> {
        every { retailerToken } returns RETAILER_TOKEN
    }
    private val userSessionCurrencyProvider = mockk<CoreUserSessionCurrencyProvider> {
        every { get() } returns USD
    }

    private val assembler = ProductPromoMessagesResponseAssembler(
        brandMinimums = brandMinimums,
        goodMarginFlagMessageGenerator = goodMarginFlagMessageGenerator,
        layoutBrandMinimumsRetailerFetcher = layoutBrandMinimumsRetailerFetcher,
        layoutImportShipmentInfoGenerator = layoutImportShipmentInfoGenerator,
        pdpHeaderTagBadgesFetcher = pdpHeaderTagBadgesFetcher,
        pdpShippingAndReturnPoliciesSectionService = pdpShippingAndReturnPoliciesSectionService,
        productPromoMessagesService = productPromoMessagesService,
        settings = settings,
        userSessionCurrencyProvider = userSessionCurrencyProvider,
        wireCache = wireCache,
    )

    /**
     * The badge path passes the opposite of both flags, so a regression that picked up its values would return
     * [WRONG_FLAGS_MESSAGE] rather than fail to compile.
     */
    @Test
    fun `the standalone promo endpoint flag values are used for the assembly`() {
        givenAssembly(listOf(BRAND_PROMO_MESSAGE))
        givenShipsFromText(SHIPS_FROM_TEXT)
        givenGuaranteedFreeShippingAppendEnabled(false)

        val response = assemble()

        assertThat(response.promoMessages).containsExactly(BRAND_PROMO_MESSAGE)
    }

    @Test
    fun `records the computed state even when there is no exclusivity message`() {
        givenAssembly(
            messages = listOf(),
            exclusivity = LayoutExclusivityInfoTextResolver.Resolution(state = State.BLOCKED, message = null),
        )
        givenShipsFromText(SHIPS_FROM_TEXT)
        givenGuaranteedFreeShippingAppendEnabled(false)

        assemble()

        assertStateMetric("blocked")
    }

    @Test
    fun `records skipped when the assembly has no exclusivity resolution`() {
        givenAssembly(listOf(BRAND_PROMO_MESSAGE))
        givenShipsFromText(SHIPS_FROM_TEXT)
        givenGuaranteedFreeShippingAppendEnabled(false)

        assemble()

        assertStateMetric("skipped")
    }

    @Test
    fun `the guaranteed free shipping message moves into the ships-from line when appending is enabled`() {
        givenAssembly(listOf(BRAND_PROMO_MESSAGE, GUARANTEED_FREE_SHIPPING_MESSAGE))
        givenShipsFromText(SHIPS_FROM_TEXT)
        givenGuaranteedFreeShippingAppendEnabled(true)

        val response = assemble()

        assertThat(response.promoMessages).containsExactly(BRAND_PROMO_MESSAGE)
        assertThat(response.importShipmentInfo).isEqualTo("$SHIPS_FROM_TEXT, $GUARANTEED_FREE_SHIPPING_TEXT")
    }

    @Test
    fun `the guaranteed free shipping message is left in place when appending is disabled`() {
        givenAssembly(listOf(BRAND_PROMO_MESSAGE, GUARANTEED_FREE_SHIPPING_MESSAGE))
        givenShipsFromText(SHIPS_FROM_TEXT)
        givenGuaranteedFreeShippingAppendEnabled(false)

        val response = assemble()

        assertThat(response.promoMessages)
            .containsExactly(BRAND_PROMO_MESSAGE, GUARANTEED_FREE_SHIPPING_MESSAGE)
        assertThat(response.importShipmentInfo).isEqualTo(SHIPS_FROM_TEXT)
    }

    @Test
    fun `a logged out session gets neither the shipping suffix nor a margin flag for a selected option`() {
        every { sessionData.retailerToken } returns null
        givenAssembly(listOf(GUARANTEED_FREE_SHIPPING_MESSAGE))
        givenShipsFromText(SHIPS_FROM_TEXT)
        givenGuaranteedFreeShippingAppendEnabled(true)

        val response = assemble(retailer = null, optionToken = OPTION_TOKEN)

        assertThat(response.promoMessages).containsExactly(GUARANTEED_FREE_SHIPPING_MESSAGE)
        assertThat(response.importShipmentInfo).isEqualTo(SHIPS_FROM_TEXT)
        assertThat(response.marginFlag).isNull()
    }

    @Test
    fun `the brand made-in country is used when the product has none`() {
        givenAssembly(listOf(BRAND_PROMO_MESSAGE))
        givenGuaranteedFreeShippingAppendEnabled(false)
        every {
            layoutImportShipmentInfoGenerator.generateForProductPage(any(), any(), any(), Country.ITA)
        } returns shipsFromInfo("from the brand")
        every {
            layoutImportShipmentInfoGenerator.generateForProductPage(any(), any(), any(), Country.FRA)
        } returns shipsFromInfo("from the product")

        assertThat(assemble(productMadeInCountry = null).importShipmentInfo).isEqualTo("from the brand")
        assertThat(assemble(productMadeInCountry = Country.FRA).importShipmentInfo).isEqualTo("from the product")
    }

    @Test
    fun `the header tag badges for the request's product, brand and retailer are attached to the response`() {
        givenAssembly(listOf(BRAND_PROMO_MESSAGE))
        givenShipsFromText(SHIPS_FROM_TEXT)
        givenGuaranteedFreeShippingAppendEnabled(false)
        every {
            pdpHeaderTagBadgesFetcher.fetch(
                productToken = PRODUCT_TOKEN,
                brandToken = BRAND_TOKEN,
                brand = brand,
                retailer = retailer,
            )
        } returns listOf(FINAL_SALE_TAG)

        val response = assemble()

        assertThat(response.headerTagBadges).containsExactly(FINAL_SALE_TAG)
        assertThat(response.promoMessages).containsExactly(BRAND_PROMO_MESSAGE)
    }

    @Test
    fun `the brand promo modal from the assembly is attached to the response`() {
        val modalInfo = PromoDisplayText.PromoModalInfo(title = "Brand promo details")
        givenAssembly(messages = listOf(BRAND_PROMO_MESSAGE), brandPromoModalInfo = modalInfo)
        givenShipsFromText(SHIPS_FROM_TEXT)
        givenGuaranteedFreeShippingAppendEnabled(false)

        assertThat(assemble().brandPromoModalInfo).isEqualTo(modalInfo)
    }

    @Test
    fun `attaches the flag from the cached product only when an option is selected`() {
        givenAssembly(listOf(BRAND_PROMO_MESSAGE))
        givenShipsFromText(SHIPS_FROM_TEXT)
        givenGuaranteedFreeShippingAppendEnabled(false)
        val flag = PdpMarginFlag(bannerText = "margin flag banner")
        every {
            wireCache.getEntity(any(), DbProduct::class.java, LayoutProduct.ADAPTER, PRODUCT_TOKEN.id)
        } returns LayoutProduct(token = PRODUCT_TOKEN.id, options = listOf(LayoutProductOption(token = OPTION_TOKEN.id)))
        every {
            goodMarginFlagMessageGenerator.generate(OPTION_TOKEN, sessionData, retailer, any())
        } answers {
            assertThat(lastArg<() -> Product>().invoke().options.single().token).isEqualTo(OPTION_TOKEN.id)
            flag
        }

        assertThat(assemble(optionToken = null).marginFlag).isNull()
        assertThat(assemble(optionToken = OPTION_TOKEN).marginFlag).isEqualTo(flag)
    }

    private fun assemble(
        retailer: Retailer? = this.retailer,
        productMadeInCountry: Country? = null,
        optionToken: Token<PRODUCT_OPTION>? = null,
    ): ProductPromoMessagesResponse {
        return assembler.assemble(
            productToken = PRODUCT_TOKEN,
            optionToken = optionToken,
            sessionData = sessionData,
            retailer = retailer,
            brandToken = BRAND_TOKEN,
            brand = brand,
            productMadeInCountry = productMadeInCountry,
        )
    }

    private fun givenAssembly(
        messages: List<InformationMessage>,
        brandPromoModalInfo: PromoDisplayText.PromoModalInfo? = null,
        exclusivity: LayoutExclusivityInfoTextResolver.Resolution? = null,
    ) {
        every {
            productPromoMessagesService.getProductPromoMessages(
                retailer = any(),
                productToken = any(),
                brand = any(),
                brandMinimum = any(),
                hideBrandPromoFreeShipping = any(),
                suppressBannersUnderAboveTheFoldRedesign = any(),
                includeBrandPromoModalInfo = any(),
            )
        } returns ProductPromoMessagesAssembly(messages = listOf(WRONG_FLAGS_MESSAGE))
        every {
            productPromoMessagesService.getProductPromoMessages(
                retailer = any(),
                productToken = any(),
                brand = any(),
                brandMinimum = any(),
                hideBrandPromoFreeShipping = false,
                suppressBannersUnderAboveTheFoldRedesign = true,
                includeBrandPromoModalInfo = true,
            )
        } returns ProductPromoMessagesAssembly(
            messages = messages,
            brandPromoModalInfo = brandPromoModalInfo,
            exclusivity = exclusivity,
        )
    }

    private fun assertStateMetric(state: String) {
        assertThatMetric(PdpExclusivityStateMetric)
            .withLabels(Labels.ENDPOINT withValue PRODUCT_PROMO_MESSAGES, Labels.STATE withValue state)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun givenShipsFromText(text: String?) {
        every {
            layoutImportShipmentInfoGenerator.generateForProductPage(any(), any(), any(), any())
        } returns shipsFromInfo(text)
    }

    private fun givenGuaranteedFreeShippingAppendEnabled(enabled: Boolean) {
        every {
            settings.get(sessionData, APPEND_FREE_SHIPPING_THRESHOLD_TEXT_TO_INFORMATION_MESSAGE_V2)
        } returns enabled
    }

    private fun shipsFromInfo(text: String?): ProductPageShipsFromInfo {
        return ProductPageShipsFromInfo(
            message = InformationMessage(text = text),
            dutyStatus = mockk(),
        )
    }
}
