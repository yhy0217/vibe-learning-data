package com.faire.product_detail_page

import com.faire.address.Country
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.createProductCustomization
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.BrandUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.money.MoneyChanger
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.geo.GeoConstraint
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val USA_WHOLESALE_PRICE = moneyOf(10_00L, CurrencyUnit.USD)
private val USA_RETAIL_PRICE = moneyOf(20_00L, CurrencyUnit.USD)
private val CAN_WHOLESALE_PRICE = moneyOf(12_00L, CurrencyUnit.CAD)
private val CAN_RETAIL_PRICE = moneyOf(24_00L, CurrencyUnit.CAD)
private val USA_CHARGE = moneyOf(2_00L, CurrencyUnit.USD)
private val CAN_CHARGE = moneyOf(3_00L, CurrencyUnit.CAD)

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class ProductDetailPageOptionPricesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var moneyChanger: MoneyChanger

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630, true)
    }

    @Test
    fun `serves a US retailer the USA option prices`() {
        val product = createPricedProduct()

        val option = retailerUserTesterFactory.create().getProductDetailPage(product.token).singleOption()

        with(option) {
            assertThat(wholesalePrice).isEqualTo(USA_WHOLESALE_PRICE)
            assertThat(wholesalePriceCents).isEqualTo(USA_WHOLESALE_PRICE.amountCents)
            assertThat(retailPrice).isEqualTo(USA_RETAIL_PRICE)
            assertThat(retailPriceCents).isEqualTo(USA_RETAIL_PRICE.amountCents)
        }
    }

    @Test
    fun `serves a Canadian retailer the Canadian option prices`() {
        val product = createPricedProduct()

        val option = canadianRetailer().getProductDetailPage(product.token).singleOption()

        with(option) {
            assertThat(wholesalePrice).isEqualTo(CAN_WHOLESALE_PRICE)
            assertThat(retailPrice).isEqualTo(CAN_RETAIL_PRICE)
        }
    }

    @Test
    fun `converts the fallback USA option prices into a non-USD retailer's currency`() {
        val product = createPricedProduct(canPrices = false)

        val option = canadianRetailer().getProductDetailPage(product.token).singleOption()

        with(option) {
            assertThat(wholesalePrice).isEqualTo(moneyChanger.convert(USA_WHOLESALE_PRICE, CurrencyUnit.CAD))
            assertThat(retailPrice).isEqualTo(moneyChanger.convert(USA_RETAIL_PRICE, CurrencyUnit.CAD))
        }
    }

    @Test
    fun `hides the option wholesale price from a logged-out session`() {
        val product = createPricedProduct()

        val option = anonymousUserTesterFactory.create().getProductDetailPage(product.token).singleOption()

        with(option) {
            assertThat(wholesalePrice).isNull()
            assertThat(wholesalePriceCents).isNull()
            assertThat(retailPrice).isEqualTo(USA_RETAIL_PRICE)
        }
    }

    @Test
    fun `discounts the option price by the product promo the retailer qualifies for`() {
        val brandToken = testSetupHelper.createBrand(initialProductCount = 0).token
        val product = createPricedProduct(brandToken)
        testSetupHelper.createProductBrandPromo(productToken = product.token, brandToken = brandToken, discountBps = 25_00L)

        val option = retailerUserTesterFactory.create().getProductDetailPage(product.token).singleOption()

        assertThat(option.prices).isEmpty()
        with(option.wholesalePromoPrice!!) {
            assertThat(discountBps).isEqualTo(25_00L)
            assertThat(discountedItemPrice).isEqualTo(moneyOf(7_50L, CurrencyUnit.USD))
        }
    }

    @Test
    fun `discounts each option price entry in its own currency for a user of the brand`() {
        val brandToken = testSetupHelper.createBrand(initialProductCount = 0).token
        val product = createPricedProduct(brandToken)
        testSetupHelper.createProductBrandPromo(productToken = product.token, brandToken = brandToken, discountBps = 25_00L)

        val option = brandUserTesterFactory.create(brandToken).getProductDetailPage(product.token).singleOption()

        with(option.wholesalePromoPrice!!) {
            assertThat(discountBps).isEqualTo(25_00L)
            assertThat(discountedItemPrice).isEqualTo(moneyOf(7_50L, CurrencyUnit.USD))
        }
        val pricesByCountry = option.prices.associateBy { it.geoConstraint?.country }
        assertThat(pricesByCountry.keys).containsExactlyInAnyOrder(
            Country.USA.iso3166alpha3,
            Country.CAN.iso3166alpha3,
        )
        with(pricesByCountry.getValue(Country.USA.iso3166alpha3).wholesalePromoPrice!!) {
            assertThat(discountBps).isEqualTo(25_00L)
            assertThat(discountedItemPrice).isEqualTo(moneyOf(7_50L, CurrencyUnit.USD))
        }
        with(pricesByCountry.getValue(Country.CAN.iso3166alpha3).wholesalePromoPrice!!) {
            assertThat(discountBps).isEqualTo(25_00L)
            assertThat(discountedItemPrice).isEqualTo(moneyOf(9_00L, CurrencyUnit.CAD))
        }
    }

    @Test
    fun `hides the option promo price from a logged-out session`() {
        val brandToken = testSetupHelper.createBrand(initialProductCount = 0).token
        val product = createPricedProduct(brandToken)
        testSetupHelper.createProductBrandPromo(productToken = product.token, brandToken = brandToken, discountBps = 25_00L)

        val option = anonymousUserTesterFactory.create().getProductDetailPage(product.token).singleOption()

        with(option) {
            assertThat(wholesalePromoPrice).isNull()
            assertThat(prices).isEmpty()
        }
    }

    @Test
    fun `serves a Canadian retailer the Canadian customization charge`() {
        val brandToken = testSetupHelper.createBrand(initialProductCount = 0).token
        val product = createPricedProduct(brandToken)
        createCustomization(product, brandToken)

        val purchaseInformation = canadianRetailer().getProductDetailPage(product.token).product!!.purchaseInformation!!

        assertThat(purchaseInformation.customizations.single().additionalCharge).isEqualTo(CAN_CHARGE)
        assertThat(purchaseInformation.customizationsV2!!.additionalCharge).isEqualTo(CAN_CHARGE)
    }

    @Test
    fun `discounts the customization charge by the product promo the retailer qualifies for`() {
        val brandToken = testSetupHelper.createBrand(initialProductCount = 0).token
        val product = createPricedProduct(brandToken)
        createCustomization(product, brandToken)
        testSetupHelper.createProductBrandPromo(productToken = product.token, brandToken = brandToken, discountBps = 25_00L)

        val purchaseInformation = retailerUserTesterFactory.create()
            .getProductDetailPage(product.token)
            .product!!
            .purchaseInformation!!

        with(purchaseInformation.customizations.single()) {
            assertThat(additionalCharge).isEqualTo(USA_CHARGE)
            assertThat(additionalPromoCharge!!.discountedItemPrice).isEqualTo(moneyOf(1_50L, CurrencyUnit.USD))
        }
        assertThat(purchaseInformation.customizationsV2!!.additionalPromoCharge!!.discountedItemPrice)
            .isEqualTo(moneyOf(1_50L, CurrencyUnit.USD))
    }

    private fun canadianRetailer(): RetailerUserTester {
        return retailerUserTesterFactory.create(country = Country.CAN, state = null, currency = CurrencyUnit.CAD)
    }

    private fun createPricedProduct(
        brandToken: Token<BRAND> = testSetupHelper.createBrand(initialProductCount = 0).token,
        canPrices: Boolean = true,
    ): ProductEvent {
        val product = testSetupHelper.createProductForBrand(brandToken = brandToken, createProductOption = false)
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            prices = listOfNotNull(
                ProductOption.Price(
                    geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                    wholesalePrice = USA_WHOLESALE_PRICE,
                    retailPrice = USA_RETAIL_PRICE,
                ),
                ProductOption.Price(
                    geoConstraint = GeoConstraint(country = Country.CAN.iso3166alpha3),
                    wholesalePrice = CAN_WHOLESALE_PRICE,
                    retailPrice = CAN_RETAIL_PRICE,
                ).takeIf { canPrices },
            ),
        )
        return product
    }

    private fun createCustomization(product: ProductEvent, brandToken: Token<BRAND>) {
        testSetupHelper.serviceEventFixture.createProductCustomization(
            productToken = product.token,
            brandToken = brandToken,
            type = CustomizationType.TEXT,
            required = false,
            minOrderQuantity = InventoryQuantity.Quantity.Zero,
            instructions = "Add your engraving",
            retailerInputMaxChars = 50L,
            active = true,
            localizedData = listOf(),
            additionalChargeAmount = listOf(
                additionalCharge(Country.USA, USA_CHARGE),
                additionalCharge(Country.CAN, CAN_CHARGE),
            ),
        )
    }

    private fun additionalCharge(country: Country, charge: FaireMoney): ProductCustomizationEvent.AdditionalChargeAmount {
        return ProductCustomizationEvent.AdditionalChargeAmount(
            country = country,
            countryGroup = null,
            chargeAmount = charge,
            deleted = false,
        )
    }

    private fun ProductPageResponse.singleOption(): ProductOption = product!!.options.values.single()
}
