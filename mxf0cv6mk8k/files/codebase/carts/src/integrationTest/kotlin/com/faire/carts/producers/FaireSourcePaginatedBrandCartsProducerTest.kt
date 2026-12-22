package com.faire.carts.producers

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.proto.GetCartRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FulfilledByFaireStatusType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourcePaginatedBrandCartsProducerTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var producer: FaireSourceBrandCartsProducer

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var cartsPersistenceTestHelper: CartsPersistenceTestHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var getCartRequestValidator: ValidatedGetCartRequest.Validator

    private lateinit var activeCartBrand: BrandEvent
    private lateinit var otherActiveCartBrand: BrandEvent
    private lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailerUserTester = retailerUserTesterFactory.create()
        activeCartBrand = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        val activeCartProduct = productBuilderProvider.get().build(activeCartBrand)
        otherActiveCartBrand = testSetupHelper.createBrand(fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US)
        val otherActiveCartProduct = productBuilderProvider.get().build(otherActiveCartBrand)

        cartsPersistenceTestHelper.createBrandCartWithCartItem(
            savedForLater = false,
            cartToken = retailerUserTester.cartToken,
            brand = activeCartBrand,
            product = activeCartProduct,
        )
        cartsPersistenceTestHelper.createBrandCartWithCartItem(
            savedForLater = false,
            cartToken = retailerUserTester.cartToken,
            brand = otherActiveCartBrand,
            product = otherActiveCartProduct,
        )
    }

    @Test
    fun `returns carts for all brands with items in the cart`() {
        val getCartRequest = GetCartRequest(
            cartToken = retailerUserTester.cartToken.id,
            savedForLater = false,
        )

        val validatedGetCartRequest = retailerUserTester.inSession {
            getCartRequestValidator.validateGetCartRequest(getCartRequest)
        }

        with(producer.produces(validatedGetCartRequest, includeSavedForLater = false)) {
            assertThat(brandCarts).hasSize(2)
            assertThat(brandCarts.map { it.brandCart?.brandToken }).containsExactlyInAnyOrder(
                activeCartBrand.token.id,
                otherActiveCartBrand.token.id,
            )
            assertThat(nextCursor).isNull()
        }
    }

    @Test
    fun `does not return carts with no items in the cart`() {
        // Get the brand cart with items and find the cart item token
        val brandCartWithItems = retailerUserTester.getBrandCart(activeCartBrand.token)!!
        val cartItemToken = brandCartWithItems.items.first().cartItem!!.token!!.toToken<CART_ITEM>()

        // Remove the cart item by setting quantity to 0
        retailerUserTester.removeFromCart(cartItemToken)

        val getCartRequest = GetCartRequest(
            cartToken = retailerUserTester.cartToken.id,
            savedForLater = false,
        )

        val validatedGetCartRequest = retailerUserTester.inSession {
            getCartRequestValidator.validateGetCartRequest(getCartRequest)
        }

        with(producer.produces(validatedGetCartRequest, includeSavedForLater = false)) {
            // Should only return the other brand cart that still has items
            assertThat(brandCarts).hasSize(1)
            assertThat(brandCarts.map { it.brandCart?.brandToken }).containsExactly(
                otherActiveCartBrand.token.id,
            )
            assertThat(nextCursor).isNull()
        }
    }
}
