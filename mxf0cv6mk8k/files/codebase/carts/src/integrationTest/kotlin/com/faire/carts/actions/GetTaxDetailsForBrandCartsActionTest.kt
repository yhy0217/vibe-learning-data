package com.faire.carts.actions

import com.faire.carts.DutiesAndTaxesType
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.proto.GetTaxDetailsForBrandCartsRequest
import com.faire.carts.proto.TaxDetail
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.TAX_DETAIL
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.currency.CurrencyUnit
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.DUTIES)
internal class GetTaxDetailsForBrandCartsActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var getTaxDetailsForBrandCartsAction: GetTaxDetailsForBrandCartsAction

    @Test
    fun `returns tax details aggregated by brand across multiple brands and cart items`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand1 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 50_00L)
        val brand2 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 50_00L)

        val brand1Product1 = productBuilderProvider.get().build(brand1)
        val brand1Product2 = productBuilderProvider.get().build(brand1)
        val brand2Product = productBuilderProvider.get().build(brand2)

        val brand1CartItemToken1 = retailerUser.addToCart(brand1Product1).singleAddedItemToken()
        val brand1CartItemToken2 = retailerUser.addToCart(brand1Product2).singleAddedItemToken()
        val brand2CartItemToken = retailerUser.addToCart(brand2Product).singleAddedItemToken()

        val dutyTaxDetail = TaxDetail(
            token = Token.generate<TAX_DETAIL>().id,
            sourceVersion = 0L,
            taxType = DutiesAndTaxesType.DUTY,
            name = "MFN Duty",
            taxableValue = moneyOf(100_00L, CurrencyUnit.USD),
            amount = moneyOf(10_00L, CurrencyUnit.USD),
        )
        val vatTaxDetail = TaxDetail(
            token = Token.generate<TAX_DETAIL>().id,
            sourceVersion = 0L,
            taxType = DutiesAndTaxesType.OUTPUT,
            name = "VAT",
            taxableValue = moneyOf(200_00L, CurrencyUnit.USD),
            amount = moneyOf(20_00L, CurrencyUnit.USD),
        )
        val brand2DutyTaxDetail = TaxDetail(
            token = Token.generate<TAX_DETAIL>().id,
            sourceVersion = 0L,
            taxType = DutiesAndTaxesType.DUTY,
            name = "MFN Duty",
            taxableValue = moneyOf(50_00L, CurrencyUnit.USD),
            amount = moneyOf(5_00L, CurrencyUnit.USD),
        )

        retailerUser.setTaxDetails(
            mapOf(
                brand1CartItemToken1 to listOf(dutyTaxDetail),
                brand1CartItemToken2 to listOf(vatTaxDetail),
                brand2CartItemToken to listOf(brand2DutyTaxDetail),
            ),
        )

        val result = getTaxDetailsForBrandCartsAction.GetTaxDetailsForBrandCarts(
            GetTaxDetailsForBrandCartsRequest(
                cartToken = retailerUser.cartToken.id,
                brandTokens = listOf(brand1.token.id, brand2.token.id),
            ),
        )

        assertThat(result.brandCartTaxDetails).hasSize(2)

        val brand1TaxDetails = result.brandCartTaxDetails.single { it.brandToken == brand1.token.id }.taxDetails
        assertThat(brand1TaxDetails).hasSize(2)
        assertThat(brand1TaxDetails.map { it.token })
            .containsExactlyInAnyOrder(dutyTaxDetail.token, vatTaxDetail.token)

        val brand2TaxDetails = result.brandCartTaxDetails.single { it.brandToken == brand2.token.id }.taxDetails
        assertThat(brand2TaxDetails).hasSize(1)
        assertThat(brand2TaxDetails.single().token).isEqualTo(brand2DutyTaxDetail.token)
    }

    @Test
    fun `returns empty list when no tax details exist for brand cart`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 50_00L)
        val product = productBuilderProvider.get().build(brand)

        retailerUser.addToCart(product)

        val result = getTaxDetailsForBrandCartsAction.GetTaxDetailsForBrandCarts(
            GetTaxDetailsForBrandCartsRequest(
                cartToken = retailerUser.cartToken.id,
                brandTokens = listOf(brand.token.id),
            ),
        )

        val taxDetails = result.brandCartTaxDetails.firstOrNull { it.brandToken == brand.token.id }?.taxDetails.orEmpty()
        assertThat(taxDetails).isEmpty()
    }
}
