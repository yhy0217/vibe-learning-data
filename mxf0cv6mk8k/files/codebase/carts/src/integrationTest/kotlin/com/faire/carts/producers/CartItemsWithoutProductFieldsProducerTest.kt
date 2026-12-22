package com.faire.carts.producers

import com.faire.carts.PaginatedBrandCartsDataFixture
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.proto.GetCartRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.protos.brandToken
import com.faire.core.protos.productOptionToken
import com.faire.core.protos.productToken
import com.faire.core.time.TestClock
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartItemsWithoutProductFieldsProducerTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var producer: CartItemsWithoutProductFieldsProducer

    @Inject
    private lateinit var getCartRequestValidator: ValidatedGetCartRequest.Validator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var cartsPersistenceTestHelper: CartsPersistenceTestHelper

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var savedForLaterProduct: TestSetupProduct
    private lateinit var activeCartProduct: TestSetupProduct
    private lateinit var otherActiveCartProduct: TestSetupProduct

    @BeforeEach
    fun setup() {
        retailerUserTester = retailerUserTesterFactory.create()
        val savedForLaterCartBrand = testSetupHelper.createBrand()
        savedForLaterProduct = productBuilderProvider.get().build(savedForLaterCartBrand)
        val activeCartBrand = testSetupHelper.createBrand()
        activeCartProduct = productBuilderProvider.get().build(activeCartBrand)
        val otherActiveCartBrand = testSetupHelper.createBrand()
        otherActiveCartProduct = productBuilderProvider.get().build(otherActiveCartBrand)

        cartsPersistenceTestHelper.createBrandCartWithCartItem(
            cartToken = retailerUserTester.cartToken,
            savedForLater = true,
            brand = savedForLaterCartBrand,
            product = savedForLaterProduct,
        )
        clock.advance(1, TimeUnit.SECONDS) // Advance time to ensure different timestamps for active and saved for later carts
        cartsPersistenceTestHelper.createBrandCartWithCartItem(
            cartToken = retailerUserTester.cartToken,
            savedForLater = false,
            brand = activeCartBrand,
            product = activeCartProduct,
        )
        clock.advance(1, TimeUnit.SECONDS)
        cartsPersistenceTestHelper.createBrandCartWithCartItem(
            cartToken = retailerUserTester.cartToken,
            savedForLater = false,
            brand = otherActiveCartBrand,
            product = otherActiveCartProduct,
        )
    }

    @Test
    fun `returns cart items for active brand carts only sorted by addedToCartAt descending`() {
        val getCartRequest = GetCartRequest(
            cartToken = retailerUserTester.cartToken.id,
            maxResults = 10,
            savedForLater = false,
        )

        val validatedGetCartRequest = retailerUserTester.inSession {
            getCartRequestValidator.validateGetCartRequest(getCartRequest)
        }

        val brandTokens = listOf(activeCartProduct.productEvent.brandToken, otherActiveCartProduct.productEvent.brandToken)
        val paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(brandTokens = brandTokens, savedForLater = false)
        val result = producer.produces(paginatedBrandCartsData, validatedGetCartRequest)

        assertThat(result).hasSize(2)
        assertThat(result.map { it.productToken }).containsExactly(
            otherActiveCartProduct.token,
            activeCartProduct.token,
        )
        with(result[0]) {
            assertThat(cartItem).isNotNull()
            assertThat(productToken).isEqualTo(otherActiveCartProduct.token)
            assertThat(productOptionToken).isEqualTo(otherActiveCartProduct.options.single().token)
            assertThat(cartItem!!.quantity).isEqualTo(1)
            assertThat(cartItem!!.price).isEqualToUSD(10_00)
            assertThat(cartItem!!.retailPrice).isEqualToUSD(10_00)
            assertThat(brandToken).isEqualTo(otherActiveCartProduct.productEvent.brandToken)
        }
        with(result[1]) {
            assertThat(cartItem).isNotNull()
            assertThat(productToken).isEqualTo(activeCartProduct.token)
            assertThat(productOptionToken).isEqualTo(activeCartProduct.options.single().token)
            assertThat(cartItem!!.quantity).isEqualTo(1)
            assertThat(cartItem!!.price).isEqualToUSD(10_00)
            assertThat(cartItem!!.retailPrice).isEqualToUSD(10_00)
            assertThat(brandToken).isEqualTo(activeCartProduct.productEvent.brandToken)
        }
    }

    @Test
    fun `returns cart items for saved for later brand carts only`() {
        val getCartRequest = GetCartRequest(
            cartToken = retailerUserTester.cartToken.id,
            maxResults = 10,
            savedForLater = true,
        )

        val validatedGetCartRequest = retailerUserTester.inSession {
            getCartRequestValidator.validateGetCartRequest(getCartRequest)
        }

        val brandTokens = listOf(savedForLaterProduct.productEvent.brandToken)
        val paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(brandTokens = brandTokens, savedForLater = true)
        val result = producer.produces(paginatedBrandCartsData, validatedGetCartRequest)

        assertThat(result).hasSize(1) // Only saved for later cart items
        assertThat(result.single().productToken).isEqualTo(savedForLaterProduct.token)
    }

    @Test
    fun `returns empty list when no brand carts exist`() {
        val emptyRetailerUserTester = retailerUserTesterFactory.create()

        val getCartRequest = GetCartRequest(
            cartToken = emptyRetailerUserTester.cartToken.id,
            maxResults = 10,
            savedForLater = false,
        )

        val validatedGetCartRequest = emptyRetailerUserTester.inSession {
            getCartRequestValidator.validateGetCartRequest(getCartRequest)
        }

        val paginatedBrandCartsData = PaginatedBrandCartsDataFixture.create(brandTokens = listOf(), savedForLater = false)
        val result = producer.produces(paginatedBrandCartsData, validatedGetCartRequest)

        assertThat(result).isEmpty()
    }
}
