package com.faire.carts.actions

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.issues.auto_resolution.RemoveCartItemIssueResolver
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbBrandCartCollaboratorTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.retailers.toCartItemForUpdate
import com.faire.carts.singleAddedItemToken
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.UpdateCartRequestV2
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.HOURS

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CheckoutCartActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var removeCartItemIssueResolver: RemoveCartItemIssueResolver

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var productOption: ProductOptionEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        productOption = testSetupHelper.createProductOption(productToken = product.token)
    }

    @Test
    fun `checkedOutAt is set on cart item after checkout`() {
        retailerUser.addToCart(product, productOption).token!!

        clock.advance(1, HOURS)

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(listOf(brand.token), orderCartToken)

        transactor.callPrimaryReadOnly { session ->
            with(CartQueries.findByToken(session, orderCartToken).getItems().single()) {
                assertThat(addedToCartAt).isEqualTo(clock.currentDateTime().minusHours(1))
                assertThat(checkedOutAt).isEqualTo(clock.currentDateTime())
            }
        }
    }

    @Test
    fun `checkout SFL cart`() {
        val item = retailerUser.addToCart(product, productOption).getSingleCartItem()

        retailerUser.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = listOf(item.toCartItemForUpdate()),
                        savedForLater = true,
                    ),
                ),
            ),
        )

        clock.advance(1, HOURS)

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(listOf(brand.token), orderCartToken)

        transactor.callPrimaryReadOnly { session ->
            val dbCart = CartQueries.findByToken(session, orderCartToken)
            with(dbCart.getItems().single()) {
                assertThat(addedToCartAt).isEqualTo(clock.currentDateTime().minusHours(1))
                assertThat(checkedOutAt).isEqualTo(clock.currentDateTime())
            }
            with(dbCart.getBrandCarts().single()) {
                assertThat(lastItemAddedAt).isEqualTo(clock.currentDateTime().minusHours(1))
                assertThat(checkedOutAt).isEqualTo(clock.currentDateTime())
                assertThat(state).isEqualTo(BrandCart.State.CHECKED_OUT)
            }
        }
    }

    @Test
    fun `checkout does not include item-level saved-for-later items`() {
        val activeItemToken = retailerUser.addToCart(product, productOption).singleAddedItemToken()
        val savedProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        val savedProductOption = testSetupHelper.createProductOption(productToken = savedProduct.token)
        val savedItemToken = retailerUser.addToCart(savedProduct, savedProductOption).singleAddedItemToken()

        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        token = savedItemToken.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(listOf(brand.token), orderCartToken)

        val refreshedCart = retailerUser.getCart()
        assertThat(refreshedCart.brandCarts).hasSize(1)
        with(refreshedCart.brandCarts.single()) {
            assertThat(savedForLater).isFalse()
            assertThat(cartItems).isEmpty()
            assertThat(savedCartItems.keys).containsExactly(savedItemToken.id)
        }

        transactor.callPrimaryReadOnly { session ->
            val checkedOutItemsByToken = CartQueries.findByToken(session, orderCartToken)
                .getItems()
                .associateBy { it.token.id }

            assertThat(checkedOutItemsByToken.keys).containsExactly(activeItemToken.id)
            assertThat(checkedOutItemsByToken.getValue(activeItemToken.id).checkedOutAt).isEqualTo(clock.currentDateTime())

            val retailerDbCart = CartQueries.findByToken(session, retailerUser.cartToken)
            val sflBrandCart = retailerDbCart.getBrandCarts().single()
            with(sflBrandCart) {
                assertThat(state).isEqualTo(BrandCart.State.ACTIVE)
                assertThat(brandToken).isEqualTo(brand.token)
                assertThat(cartToken).isEqualTo(retailerUser.cartToken)
                assertThat(itemCount).isEqualTo(1L)
                assertThat(hasPositiveQuantityItem).isTrue()
                assertThat(fulfilledByFaireBenefitsType).isNull()
                assertThat(eligibleForInsider).isFalse()
            }
            val sflItem = sflBrandCart.getItems().single()
            with(sflItem) {
                assertThat(token).isEqualTo(savedItemToken)
                assertThat(savedForLater).isTrue()
                assertThat(checkedOutAt).isNull()
                assertThat(quantity).isEqualTo(1L)
                assertThat(cartToken).isEqualTo(retailerUser.cartToken)
                assertThat(brandCartToken).isEqualTo(sflBrandCart.token)
                assertThat(sflBrandCart.lastItemAddedAt).isEqualTo(addedToCartAt)
            }
            val collaborators = session.withoutIndexChecking {
                createYawnCriteria(DbBrandCartCollaboratorTable) { collaborators ->
                    addEq(collaborators.brandCartToken, sflBrandCart.token)
                }.list()
            }
            assertThat(collaborators).hasSize(1)
            assertThat(collaborators.single().userToken).isEqualTo(retailerUser.userToken)
        }
    }

    @Test
    fun `auto-removed saved-for-later item is no longer saved and moves with its brand cart at checkout`() {
        retailerUser.addToCart(product, productOption)
        val removedProduct = testSetupHelper.publishProduct(brandToken = brand.token)
        val removedProductOption = testSetupHelper.createProductOption(productToken = removedProduct.token)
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
            removeCartItemIssueResolver.resolve(session, CartItemQueries.findByToken(session, removedItemToken))
        }
        transactor.callPrimaryReadOnly { session ->
            assertThat(CartItemQueries.findByToken(session, removedItemToken).savedForLater).isFalse()
        }

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(listOf(brand.token), orderCartToken)

        transactor.callPrimaryReadOnly { session ->
            with(CartItemQueries.findByToken(session, removedItemToken)) {
                assertThat(cartToken).isEqualTo(orderCartToken)
                assertThat(brandCart.cartToken).isEqualTo(orderCartToken)
                assertThat(quantity).isEqualTo(0L)
            }
        }

        val reAddedItemToken = retailerUser.addToCart(removedProduct, removedProductOption).singleAddedItemToken()

        transactor.callPrimaryReadOnly { session ->
            with(CartItemQueries.findByToken(session, reAddedItemToken)) {
                assertThat(token).isNotEqualTo(removedItemToken)
                assertThat(cartToken).isEqualTo(retailerUser.cartToken)
                assertThat(brandCart.cartToken).isEqualTo(retailerUser.cartToken)
            }
        }
    }

    @Test
    fun `checkout cart uses provided orderCartToken`() {
        retailerUser.addToCart(product, productOption)

        val providedOrderCartToken = Token.generate<CART>()
        val response = retailerUser.checkoutCart(listOf(brand.token), providedOrderCartToken)

        assertThat(response.checkoutCartToken).isEqualTo(providedOrderCartToken.id)

        transactor.callPrimaryReadOnly { session ->
            val dbCart = CartQueries.findByToken(session, providedOrderCartToken)
            assertThat(dbCart.getItems()).hasSize(1)
        }
    }

    @Test
    fun `checkout cart generates orderCartToken when not provided`() {
        val retailerCartToken = retailerUser.cartToken
        retailerUser.addToCart(product, productOption)

        val response = retailerUser.checkoutCart(listOf(brand.token), orderCartToken = null)

        assertThat(response.checkoutCartToken).isNotNull()
        assertThat(response.checkoutCartToken).isNotEqualTo(retailerCartToken.id)

        transactor.callPrimaryReadOnly { session ->
            val dbCart = CartQueries.findByToken(session, response.checkoutCartToken!!)
            assertThat(dbCart.getItems()).hasSize(1)
        }
    }

    @Test
    fun `checkout brand invoice cart ignores provided orderCartToken and uses retailerCartToken`() {
        val retailerCartToken = retailerUser.cartToken
        retailerUser.addToCart(product, productOption)

        val providedOrderCartToken = Token.generate<CART>()
        val response = retailerUser.checkoutCart(
            listOf(brand.token),
            providedOrderCartToken,
            isForBrandInvoice = true,
        )

        assertThat(response.checkoutCartToken).isEqualTo(retailerCartToken.id)

        transactor.callPrimaryReadOnly { session ->
            val dbCart = CartQueries.findByToken(session, retailerCartToken)
            assertThat(dbCart.getItems().single().checkedOutAt).isEqualTo(clock.currentDateTime())
        }
    }
}
