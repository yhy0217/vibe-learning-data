package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.ProductCustomizationData
import com.faire.brand.promos.ProductData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.LegacyCustomizationSupport
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.money.FakeMoneyChanger
import com.faire.product.CustomizationClientSupportResolver
import com.faire.product.GeoSpecificPriceRetriever
import com.faire.product.PricesMap
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ItemPromoPrice
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductCustomizationsV2
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.geo.PriceGeoConstraint
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CUSTOMIZATION_TOKEN = "pc_customization"

private val BRAND_TOKEN = Token.generate<BRAND>()
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()
private val RETAILER_TOKEN = Token.generate<RETAILER>()

private val USA_CHARGE = moneyOf(2_00L, CurrencyUnit.USD)
private val GBR_CHARGE = moneyOf(3_00L, CurrencyUnit.GBP)
private val ADDITIONAL_CHARGES = listOf(
    ProductCustomizationAdditionalCharge(
        geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
        additionalCharge = USA_CHARGE,
    ),
    ProductCustomizationAdditionalCharge(
        geoConstraint = GeoConstraint(country = Country.GBR.iso3166alpha3),
        additionalCharge = GBR_CHARGE,
    ),
)
private val CHARGES_BY_GEO = PricesMap(
    brandToken = BRAND_TOKEN,
    prices = mapOf(
        PriceGeoConstraint(country = Country.USA.iso3166alpha3) to USA_CHARGE,
        PriceGeoConstraint(country = Country.GBR.iso3166alpha3) to GBR_CHARGE,
    ),
)
private val NO_CHARGES = PricesMap<FaireMoney>(brandToken = BRAND_TOKEN, prices = mapOf())
private val PRODUCT_DATA = ProductData(brandToken = BRAND_TOKEN, productToken = PRODUCT_TOKEN, testerPrice = null)
private val CHARGED_CUSTOMIZATION = ProductCustomization(
    token = CUSTOMIZATION_TOKEN,
    brandToken = BRAND_TOKEN.id,
    additionalCharges = ADDITIONAL_CHARGES,
)
private val CHARGED_CUSTOMIZATIONS_V2 = ProductCustomizationsV2(
    brandToken = BRAND_TOKEN.id,
    additionalCharges = ADDITIONAL_CHARGES,
)
private val TEXT_CUSTOMIZATION = ProductCustomization(
    token = "pc_text",
    type = CustomizationType.TEXT,
    active = true,
    instructions = "Name to engrave",
    brandToken = BRAND_TOKEN.id,
)
private val LIST_CUSTOMIZATION = ProductCustomization(
    token = "pc_list",
    type = CustomizationType.LIST,
    active = true,
    instructions = "Pick a colour",
    brandToken = BRAND_TOKEN.id,
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductCustomizationsProducerTest {
    private val brandProductPromoPriceCalculatorFactory = mockk<BrandProductPromoPriceCalculator.Factory>()
    private val customizationClientSupportResolver = mockk<CustomizationClientSupportResolver>()
    private val geoSpecificPriceRetriever = mockk<GeoSpecificPriceRetriever>()
    private val userSessionCurrencyProvider = mockk<UserSessionCurrencyProvider>()
    private val calculator = mockk<BrandProductPromoPriceCalculator>()
    private val moneyChanger = FakeMoneyChanger()

    private val producer = ProductCustomizationsProducer(
        brandProductPromoPriceCalculatorFactory = brandProductPromoPriceCalculatorFactory,
        customizationClientSupportResolver = customizationClientSupportResolver,
        geoSpecificPriceRetriever = geoSpecificPriceRetriever,
        moneyChanger = moneyChanger,
        userSessionCurrencyProvider = userSessionCurrencyProvider,
    )

    @BeforeEach
    fun setUp() {
        every { customizationClientSupportResolver.customizationsForClient(any()) } answers { firstArg() }
        every { customizationClientSupportResolver.customizationsV2ForClient(listOf(CHARGED_CUSTOMIZATION)) } returns
            CHARGED_CUSTOMIZATIONS_V2
        every { customizationClientSupportResolver.customizationsV2ForClient(neq(listOf(CHARGED_CUSTOMIZATION))) } returns
            null
        every { calculator.isEmpty() } returns true
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.GBP
        every { geoSpecificPriceRetriever.get(NO_CHARGES, null, null) } returns null
        every { geoSpecificPriceRetriever.get(CHARGES_BY_GEO, null, null) } returns GBR_CHARGE
    }

    @Test
    fun `serves the session's geo charge on both customization shapes`() {
        val result = produce(FakeRetailerSessionData(RETAILER_TOKEN))

        assertThat(result.customizations.single().additionalCharge).isEqualTo(GBR_CHARGE)
        assertThat(result.customizationsV2!!.additionalCharge).isEqualTo(GBR_CHARGE)
    }

    @Test
    fun `converts the geo charge into the session currency`() {
        every { geoSpecificPriceRetriever.get(CHARGES_BY_GEO, null, null) } returns USA_CHARGE
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.CAD

        val result = produce(FakeRetailerSessionData(RETAILER_TOKEN))

        val expected = moneyChanger.convert(USA_CHARGE, CurrencyUnit.CAD)
        assertThat(expected.amountCents).isEqualTo(2_60L)
        assertThat(result.customizations.single().additionalCharge).isEqualTo(expected)
        assertThat(result.customizationsV2!!.additionalCharge).isEqualTo(expected)
    }

    @Test
    fun `discounts the unconverted geo charge and converts the promo charge`() {
        every { geoSpecificPriceRetriever.get(CHARGES_BY_GEO, null, null) } returns USA_CHARGE
        every { userSessionCurrencyProvider.get() } returns CurrencyUnit.CAD
        every { calculator.isEmpty() } returns false
        stubPromoCharge(charge = USA_CHARGE, promoCharge = promoCharge(moneyOf(1_00L, CurrencyUnit.USD)))

        val result = produce(FakeRetailerSessionData(RETAILER_TOKEN))

        val expected = promoCharge(moneyChanger.convert(moneyOf(1_00L, CurrencyUnit.USD), CurrencyUnit.CAD))
        assertThat(expected.discountedItemPrice!!.amountCents).isEqualTo(1_30L)
        assertThat(result.customizations.single().additionalPromoCharge).isEqualTo(expected)
        assertThat(result.customizationsV2!!.additionalPromoCharge).isEqualTo(expected)
    }

    @Test
    fun `fetches promos without a retailer when the shared calculator skipped the logged-out session`() {
        every { calculator.isEmpty() } returns false
        every {
            brandProductPromoPriceCalculatorFactory.createForProducts(products = setOf(PRODUCT_DATA), retailerToken = null)
        } returns calculator
        stubPromoCharge(charge = GBR_CHARGE, promoCharge = promoCharge(moneyOf(1_50L, CurrencyUnit.GBP)))

        val result = produce(FakeLoggedOutSessionData, sharedCalculator = null)

        assertThat(result.customizations.single().additionalPromoCharge)
            .isEqualTo(promoCharge(moneyOf(1_50L, CurrencyUnit.GBP)))
    }

    @Test
    fun `leaves the promo charge unset when no promo applies`() {
        val result = produce(FakeRetailerSessionData(RETAILER_TOKEN))

        assertThat(result.customizations.single().additionalPromoCharge).isNull()
        assertThat(result.customizationsV2!!.additionalPromoCharge).isNull()
    }

    @Test
    fun `keeps the rest of the customization`() {
        val result = produce(FakeRetailerSessionData(RETAILER_TOKEN))

        assertThat(result.customizations.single().token).isEqualTo(CUSTOMIZATION_TOKEN)
    }

    @Test
    fun `serves no customizations for a product without any`() {
        val result = produce(FakeRetailerSessionData(RETAILER_TOKEN), customizations = listOf())

        assertThat(result.customizations).isEmpty()
        assertThat(result.customizationsV2).isNull()
    }

    @Test
    fun `serves a single text field to an app build without full customization support`() {
        onLegacyCustomizationClient()

        val result = produce(FakeRetailerSessionData(RETAILER_TOKEN), customizations = listOf(TEXT_CUSTOMIZATION))

        assertThat(result.customizations).containsExactly(TEXT_CUSTOMIZATION)
    }

    @Test
    fun `withholds a list field from an app build without full customization support`() {
        onLegacyCustomizationClient()

        val result = produce(
            FakeRetailerSessionData(RETAILER_TOKEN),
            customizations = listOf(TEXT_CUSTOMIZATION, LIST_CUSTOMIZATION),
        )

        assertThat(result.customizations).isEmpty()
    }

    @Test
    fun `serves every customization to web`() {
        val customizations = listOf(TEXT_CUSTOMIZATION, LIST_CUSTOMIZATION)

        val result = produce(FakeRetailerSessionData(RETAILER_TOKEN), customizations = customizations)

        assertThat(result.customizations).isEqualTo(customizations)
    }

    private fun onLegacyCustomizationClient() {
        every { customizationClientSupportResolver.customizationsForClient(any()) } answers {
            LegacyCustomizationSupport.customizationsForLegacyClient(firstArg())
        }
    }

    private fun stubPromoCharge(charge: FaireMoney, promoCharge: ItemPromoPrice) {
        every {
            calculator.calculateCustomizationPromoPrice(
                product = PRODUCT_DATA,
                customization = ProductCustomizationData(additionalCharge = charge),
                targetCurrency = null,
            )
        } returns promoCharge
    }

    private fun promoCharge(discountedItemPrice: FaireMoney): ItemPromoPrice =
        ItemPromoPrice(discountBps = 50_00L, discountedItemPrice = discountedItemPrice)

    private fun produce(
        sessionData: SessionData,
        sharedCalculator: BrandProductPromoPriceCalculator? = calculator,
        customizations: List<ProductCustomization> = listOf(CHARGED_CUSTOMIZATION),
    ): ProductCustomizationsProducer.ProductCustomizations {
        return producer.produces(
            product = Product(token = PRODUCT_TOKEN.id, brandToken = BRAND_TOKEN.id, customizations = customizations),
            sessionData = sessionData,
            brandProductPromoPriceCalculator = sharedCalculator,
        )
    }
}
