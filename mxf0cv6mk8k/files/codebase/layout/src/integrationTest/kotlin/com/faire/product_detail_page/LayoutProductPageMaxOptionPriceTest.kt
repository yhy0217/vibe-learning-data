package com.faire.product_detail_page

import com.faire.address.Country.FRA
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_PRODUCT_DETAIL_PAGE_LAYOUT_260630
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class LayoutProductPageMaxOptionPriceTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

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
    fun `serves the prices of the published option with the highest wholesale price`() {
        val productToken = createProductWithPricedOptions()

        val response = retailerUserTesterFactory.create().getProductDetailPage(productToken)

        with(response.product!!.purchaseInformation!!) {
            assertThat(maxOptionWholesalePrice).isEqualTo(moneyOf(35_00L, USD))
            assertThat(maxOptionRetailPrice).isEqualTo(moneyOf(50_00L, USD))
        }
    }

    @Test
    fun `picks the option by the retailer's geo price rather than the US price`() {
        val productToken = createProductWithPricedOptions()

        val response = retailerUserTesterFactory.create(country = FRA, state = null, currency = EUR)
            .getProductDetailPage(productToken)

        with(response.product!!.purchaseInformation!!) {
            assertThat(maxOptionWholesalePrice).isEqualTo(moneyOf(30_00L, EUR))
            assertThat(maxOptionRetailPrice).isEqualTo(moneyOf(60_00L, EUR))
        }
    }

    @Test
    fun `serves the higher MSRP regardless of its position among wholesale ties`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, createProductOption = false)
        val small = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            optionName = "Small",
            usdOptionWholesalePriceCents = 35_00L,
            usdOptionRetailPriceCents = 50_00L,
        )
        val large = testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            optionName = "Large",
            usdOptionWholesalePriceCents = 35_00L,
            usdOptionRetailPriceCents = 60_00L,
        )
        val retailer = retailerUserTesterFactory.create()
        val before = retailer.getProductDetailPage(product.token).product!!

        testSetupHelper.updateProductOption(small.token) { it.copy(prices = large.prices) }
        testSetupHelper.updateProductOption(large.token) { it.copy(prices = small.prices) }
        val after = retailer.getProductDetailPage(product.token).product!!

        assertThat(before.options.keys).containsExactlyElementsOf(after.options.keys)
        assertThat(before.options.values.map { it.retailPrice })
            .containsExactlyElementsOf(after.options.values.map { it.retailPrice }.reversed())
        assertThat(listOf(before, after)).allSatisfy { servedProduct ->
            with(servedProduct.purchaseInformation!!) {
                assertThat(maxOptionWholesalePrice).isEqualTo(moneyOf(35_00L, USD))
                assertThat(maxOptionRetailPrice).isEqualTo(moneyOf(60_00L, USD))
            }
        }
    }

    private fun createProductWithPricedOptions(): Token<PRODUCT> {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token, createProductOption = false)
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            optionName = "Small",
            usdOptionWholesalePriceCents = 20_00L,
            eurOptionWholesalePriceCents = 30_00L,
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            optionName = "Large",
            usdOptionWholesalePriceCents = 35_00L,
            usdOptionRetailPriceCents = 50_00L,
            eurOptionWholesalePriceCents = 25_00L,
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            optionName = "Unreleased",
            lifecycleState = DRAFT,
            usdOptionWholesalePriceCents = 99_00L,
            eurOptionWholesalePriceCents = 99_00L,
        )
        return product.token
    }
}
