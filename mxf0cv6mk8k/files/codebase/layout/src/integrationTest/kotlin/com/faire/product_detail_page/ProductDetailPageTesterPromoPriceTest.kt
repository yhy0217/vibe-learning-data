package com.faire.product_detail_page

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.money.MoneyChanger
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductPageResponse
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val USA_TESTER_PRICE = moneyOf(10_00L, CurrencyUnit.USD)
private val GBR_TESTER_PRICE = moneyOf(8_00L, CurrencyUnit.GBP)

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class ProductDetailPageTesterPromoPriceTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var moneyChanger: MoneyChanger

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630, true)
        brandToken = testSetupHelper.createBrand(initialProductCount = 0).token
    }

    @Test
    fun `discounts the tester price by the product promo the retailer qualifies for`() {
        val (product, optionToken) = createProductWithTesterOption(
            testerPrice(Country.USA, USA_TESTER_PRICE),
            testerPrice(Country.GBR, GBR_TESTER_PRICE),
        )

        val response = retailerUserTesterFactory.create().getProductDetailPage(product.token)

        with(response.product!!.purchaseInformation!!) {
            assertThat(testerPrice).isEqualTo(USA_TESTER_PRICE)
            assertThat(testerPromoPrice?.discountBps).isEqualTo(25_00L)
            assertThat(testerPromoPrice?.discountedItemPrice).isEqualTo(moneyOf(7_50L, CurrencyUnit.USD))
        }
        with(response.option(optionToken)) {
            assertThat(testerPrice).isEqualTo(USA_TESTER_PRICE)
            assertThat(testerPromoPrice?.discountBps).isEqualTo(25_00L)
            assertThat(testerPromoPrice?.discountedItemPrice).isEqualTo(moneyOf(7_50L, CurrencyUnit.USD))
        }
    }

    @Test
    fun `serves a UK retailer the UK tester price in pounds and the option tester converted into pounds`() {
        val (product, optionToken) = createProductWithTesterOption(
            testerPrice(Country.USA, USA_TESTER_PRICE),
            testerPrice(Country.GBR, GBR_TESTER_PRICE),
        )
        val convertedOptionTesterPrice = moneyChanger.convert(USA_TESTER_PRICE, CurrencyUnit.GBP)

        val response = retailerUserTesterFactory.create(country = Country.GBR, currency = CurrencyUnit.GBP)
            .getProductDetailPage(product.token)

        with(response.product!!.purchaseInformation!!) {
            assertThat(testerPrice).isEqualTo(GBR_TESTER_PRICE)
            assertThat(testerPromoPrice?.discountBps).isEqualTo(25_00L)
            assertThat(testerPromoPrice?.discountedItemPrice).isEqualTo(moneyOf(6_00L, CurrencyUnit.GBP))
        }
        with(response.option(optionToken)) {
            assertThat(testerPrice).isEqualTo(convertedOptionTesterPrice)
            assertThat(testerPriceCents).isEqualTo(convertedOptionTesterPrice.amountCents)
            assertThat(testerPromoPrice?.discountBps).isEqualTo(25_00L)
            assertThat(testerPromoPrice?.originalItemPrice).isEqualTo(convertedOptionTesterPrice)
        }
    }

    @Test
    fun `hides the tester from a retailer whose geo has no tester price`() {
        val (product, optionToken) = createProductWithTesterOption(
            testerPrice(Country.CAN, moneyOf(12_00L, CurrencyUnit.CAD)),
        )

        val response = retailerUserTesterFactory.create(country = Country.GBR, currency = CurrencyUnit.GBP)
            .getProductDetailPage(product.token)

        with(response.product!!.purchaseInformation!!) {
            assertThat(testerPrice).isNull()
            assertThat(testerPromoPrice).isNull()
        }
        with(response.option(optionToken)) {
            assertThat(testerPrice).isNull()
            assertThat(testerPromoPrice).isNull()
        }
    }

    private fun createProductWithTesterOption(
        vararg testerPrices: ProductEvent.TesterPrice,
    ): Pair<ProductEvent, Token<PRODUCT_OPTION>> {
        val product = testSetupHelper.createProductForBrand(
            brandToken = brandToken,
            testerPrices = testerPrices.toList(),
            createProductOption = false,
        )
        val option = testSetupHelper.createProductOption(productToken = product.token, brandToken = brandToken)
        testSetupHelper.updateProductOption(option.token) { event ->
            event.copy(version = event.version + 1, hasTesters = true)
        }
        testSetupHelper.createProductBrandPromo(
            productToken = product.token,
            brandToken = brandToken,
            discountBps = 25_00L,
        )
        return product to option.token
    }

    private fun testerPrice(country: Country, price: FaireMoney): ProductEvent.TesterPrice {
        return ProductEvent.TesterPrice(version = 1L, country = country, countryGroup = null, testerPrice = price)
    }

    private fun ProductPageResponse.option(optionToken: Token<PRODUCT_OPTION>): ProductOption =
        product!!.options.getValue(optionToken.id)
}
