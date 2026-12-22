package com.faire.carts.actions

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.proto.GetLeanCartItemRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.currency.CurrencyUnit
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetLeanCartItemActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var getLeanCartItemAction: GetLeanCartItemAction

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var clock: TestClock

    @Test
    @RunJobs
    fun `get lean real cart item`() {
        val testStart = clock.currentTimeMillis()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 50_00L)
        val product = productBuilderProvider.get()
            .setPricesByWholesale(5_00L)
            .setTesterPrice(moneyOf(2_00L, USD))
            .build(brand)

        val productOption = product.options.single()
        val retailerUser = retailerUserTesterFactory.create()
        val response = retailerUser.updateCart(
            request = UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                productToken = product.token.id,
                                productOptionToken = productOption.token.id,
                                brandToken = productOption.brandToken.id,
                                quantity = 6L,
                                customizations = listOf(),
                                includesTester = true,
                                testerPrice = moneyOf(2_00L, USD),
                            ),
                        ),
                        savedForLater = true,
                    ),
                ),
            ),
        )
        val cartItemToken = response.singleAddedItemToken()

        val cartItemResponse = getLeanCartItemAction.GetLeanCartItem(
            GetLeanCartItemRequest(token = cartItemToken.id),
        )
        with(cartItemResponse.item!!) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productOptionToken).isEqualTo(productOption.token.id)
            assertThat(productCollectionToken).isNull()
            assertThat(quantity).isEqualTo(6L)
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(includesTester).isTrue()
            assertThat(price!!.amountCents).isEqualTo(500L)
            assertThat(price!!.currency).isEqualTo(CurrencyUnit.USD.toString())
            assertThat(retailPrice!!.amountCents).isEqualTo(1000L)
            assertThat(retailPrice!!.currency).isEqualTo(CurrencyUnit.USD.toString())
            assertThat(testerPrice!!.amountCents).isEqualTo(200L)
            assertThat(testerPrice!!.currency).isEqualTo(CurrencyUnit.USD.toString())
            assertThat(addedToCartAt).isGreaterThanOrEqualTo(testStart)
            assertThat(updatedAt).isGreaterThanOrEqualTo(testStart)
        }
        assertThat(
            TestErrorAppender.removeMessagesContaining(
                "Publishable entities version in db is less than version in job com.faire.carts.persistence.DbCartItem",
            ),
        ).isFalse()
    }

    @Test
    fun `get lean prepack cart item`() {
        val testStart = clock.currentTimeMillis()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 50_00L)
        val (product, productOptions, prepack) = prePackTestUtils.makeProductWithVariationsAndCreatePrePack(brand.token)

        val retailerUser = retailerUserTesterFactory.create()
        val updatedResponse = retailerUser.addPrePackToCart(prepack.token)

        val cartItemResponse = getLeanCartItemAction.GetLeanCartItem(
            GetLeanCartItemRequest(token = updatedResponse.brandCarts.single().cartItems.values.take(1)[0].token),
        )
        with(cartItemResponse.item!!) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productOptions.map { it.token.id }).contains(productOptionToken)
            assertThat(productCollectionToken).isEqualTo(prepack.token.id)
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(addedToCartAt).isGreaterThanOrEqualTo(testStart)
            assertThat(updatedAt).isGreaterThanOrEqualTo(testStart)
        }
    }

    @Test
    fun `get non-existent lean cart item`() {
        val token = Token.generate<CART_ITEM>().id

        assertThatThrownBy { getLeanCartItemAction.GetLeanCartItem(GetLeanCartItemRequest(token)) }
            .isNotFound("No CartItem found with token of $token")
    }

    @Test
    fun `request missing cart item token should return bad request`() {
        assertThatThrownBy { getLeanCartItemAction.GetLeanCartItem(GetLeanCartItemRequest()) }
            .isBadRequest("Missing token")
    }
}
