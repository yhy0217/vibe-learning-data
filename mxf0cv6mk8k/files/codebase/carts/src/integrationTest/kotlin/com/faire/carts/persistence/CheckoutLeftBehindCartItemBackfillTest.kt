package com.faire.carts.persistence

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.CheckoutLeftBehindCartItemBackfill.Parameters
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.carts.UpdateCartRequestV2
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CheckoutLeftBehindCartItemBackfillTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var backfila: Backfila

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var keptProduct: ProductEvent
    private lateinit var keptProductOption: ProductOptionEvent
    private lateinit var removedProduct: ProductEvent
    private lateinit var removedProductOption: ProductOptionEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        keptProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        keptProductOption = testSetupHelper.createProductOption(productToken = keptProduct.token)
        removedProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        removedProductOption = testSetupHelper.createProductOption(productToken = removedProduct.token)
    }

    @Test
    fun `clears saved for later on a removed item and moves it to a new active brand cart`() {
        val removedItemToken = leaveRemovedSavedItemBehindAtCheckout()

        runBackfill()

        transactor.callPrimaryReadOnly { session ->
            with(CartItemQueries.findByToken(session, removedItemToken)) {
                assertThat(quantity).isEqualTo(0L)
                assertThat(savedForLater).isFalse()
                assertThat(brandCart.cartToken).isEqualTo(retailerUser.cartToken)
                assertThat(brandCart.checkedOutAt).isNull()
                assertThat(brandCart.itemCount).isEqualTo(0L)
            }
        }
    }

    @Test
    fun `moves a re-added item out of a checked-out brand cart into the cart's active brand cart`() {
        val removedItemToken = leaveRemovedSavedItemBehindAtCheckout()
        retailerUser.addToCart(keptProduct, keptProductOption)
        val activeBrandCartToken = retailerUser.getBrandCartToken(brand.token)
        assertThat(retailerUser.addToCart(removedProduct, removedProductOption).singleAddedItemToken())
            .isEqualTo(removedItemToken)
        val checkedOutBrandCartToken = getBrandCartToken(removedItemToken)
        assertThat(checkedOutBrandCartToken).isNotEqualTo(activeBrandCartToken)

        runBackfill(dryRun = true)

        assertThat(getBrandCartToken(removedItemToken)).isEqualTo(checkedOutBrandCartToken)

        runBackfill()

        transactor.callPrimaryReadOnly { session ->
            with(CartItemQueries.findByToken(session, removedItemToken)) {
                assertThat(quantity).isEqualTo(1L)
                assertThat(brandCartToken).isEqualTo(activeBrandCartToken)
            }
            with(BrandCartQueries.findByToken(session, activeBrandCartToken)) {
                assertThat(itemCount).isEqualTo(2L)
                assertThat(hasPositiveQuantityItem).isTrue()
            }
        }
    }

    private fun leaveRemovedSavedItemBehindAtCheckout(): Token<CART_ITEM> {
        retailerUser.addToCart(keptProduct, keptProductOption)
        val removedItemToken = retailerUser.addToCart(removedProduct, removedProductOption).singleAddedItemToken()
        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        token = removedItemToken.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )
        transactor.callPrimary { session ->
            val dbCartItem = CartItemQueries.findByToken(session, removedItemToken)
            dbCartItem.updateQuantity(0L)
            dbCartItem.savedForLater = true
            session.update(dbCartItem)
        }

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(listOf(brand.token), orderCartToken)

        transactor.callPrimaryReadOnly { session ->
            with(CartItemQueries.findByToken(session, removedItemToken)) {
                assertThat(cartToken).isEqualTo(retailerUser.cartToken)
                assertThat(brandCart.cartToken).isEqualTo(orderCartToken)
            }
        }
        return removedItemToken
    }

    private fun getBrandCartToken(cartItemToken: Token<CART_ITEM>): Token<BRAND_CART> {
        return transactor.callPrimaryReadOnly { session ->
            CartItemQueries.findByToken(session, cartItemToken).brandCartToken
        }
    }

    private fun runBackfill(dryRun: Boolean = false) {
        val parameters = Parameters(cartTokensString = retailerUser.cartToken.id)
        if (dryRun) {
            backfila.createDryRun<CheckoutLeftBehindCartItemBackfill>(parameters).execute()
        } else {
            backfila.createWetRun<CheckoutLeftBehindCartItemBackfill>(parameters).execute()
        }
    }
}
