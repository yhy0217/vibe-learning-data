package com.faire.carts.actions

import com.faire.brands.BrandEvent
import com.faire.carts.CartItemEvent
import com.faire.carts.CartsBrandCartEvent
import com.faire.carts.RecalculateBrandCartReviewAlertBannersEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.metrics.CheckoutLeftBehindCartItemMetric
import com.faire.carts.metrics.PartialCheckoutBrandCartMetric
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbBrandCart
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.BatchUpdateCartItemSelectedRequest
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
@ExtendWith(TestMetricsExtension::class)
internal class CartCheckoutProcessorTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var dbCartItemFactory: DbCartItem.Factory

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct
    private lateinit var product2: TestSetupProduct

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = productBuilderProvider.get().build(brand)
        product2 = productBuilderProvider.get().build(brand)
    }

    @Test
    @RunJobs
    fun `brandCart is moved during the checkout (to new cart)`() {
        val brand2 = testSetupHelper.createBrand()
        val brand2Product1 = productBuilderProvider.get().build(brand2)
        val brand2Product2 = productBuilderProvider.get().build(brand2)

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.single().token.id,
                    quantity = 30L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand2Product1.options.single().token.id,
                    quantity = 20L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand2Product2.options.single().token.id,
                    quantity = 20L,
                ),
            ),
        )

        eventBus.clearEvents<CartsBrandCartEvent>()
        eventBus.clearEvents<CartItemEvent>()
        retailerUser.checkoutCart(listOf(brand.token))

        lateinit var orderedBrandCartToken: Token<BRAND_CART>

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                val dbBrandCartOrdered = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                    addEq(brandCarts.brandToken, brand.token)
                }.uniqueResult()

                assertThat(dbBrandCartOrdered).isNotNull()
                assertThat(dbBrandCartOrdered!!.items.single().productOptionToken)
                    .isEqualTo(product.options.single().token)
                assertThat(dbBrandCartOrdered.state).isEqualTo(BrandCart.State.CHECKED_OUT)
                assertThat(dbBrandCartOrdered.checkedOutAt).isNotNull()
                assertThat(dbBrandCartOrdered.cartToken).isNotEqualTo(retailerUser.cartToken)
                assertThat(dbBrandCartOrdered.cart!!.active).isFalse()

                orderedBrandCartToken = dbBrandCartOrdered.token

                val dbBrandCartInCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                    addEq(brandCarts.brandToken, brand2.token)
                }.uniqueResult()

                assertThat(dbBrandCartInCart).isNotNull()
                assertThat(dbBrandCartInCart!!.state).isEqualTo(BrandCart.State.ACTIVE)
                assertThat(dbBrandCartInCart.checkedOutAt).isNull()
                assertThat(dbBrandCartInCart.items.map { it.productOptionToken.id }).containsExactlyInAnyOrder(
                    brand2Product1.options.single().token.id,
                    brand2Product2.options.single().token.id,
                )
                assertThat(dbBrandCartInCart.cartToken).isEqualTo(retailerUser.cartToken)
                assertThat(dbBrandCartInCart.cart!!.active).isTrue()
            }
        }

        assertThat(eventBus.listPublishedEvents<CartsBrandCartEvent>().single())
            .satisfies { event ->
                assertThat(event.token).isEqualTo(orderedBrandCartToken)
                assertThat(event.state).isEqualTo(BrandCart.State.CHECKED_OUT)
            }

        // Verify CartItemEvent is published for the checked out cart item
        val cartItemEvents = eventBus.listPublishedEvents<CartItemEvent>()
        // Filter for events that are checked out (have checkedOutAt set) and belong to the correct brand
        val checkedOutCartItemEvents = cartItemEvents.filter {
            it.checkedOutAt != null && it.brandToken == brand.token
        }
        assertThat(checkedOutCartItemEvents).hasSize(1)
        assertThat(checkedOutCartItemEvents.single())
            .satisfies { event ->
                assertThat(event.brandToken).isEqualTo(brand.token)
                assertThat(event.retailerToken).isEqualTo(retailerUser.retailerToken)
                assertThat(event.productToken).isEqualTo(product.token)
                assertThat(event.productOptionToken).isEqualTo(product.options.single().token)
                assertThat(event.quantity).isEqualTo(30L)
                assertThat(event.checkedOutAt).isNotNull()
            }
    }

    @Test
    fun `only move cart items corresponding to the checked out brand during order creation`() {
        val brand2 = testSetupHelper.createBrand()
        val brand2Product1 = productBuilderProvider.get().build(brand2)
        val brand2Product2 = productBuilderProvider.get().build(brand2)
        val brand2Product3 = productBuilderProvider.get().build(brand2)
        val brand1Product2 = productBuilderProvider.get().build(brand)

        val requestedShipDate1 = clock.currentDateTime().plusDays(21)
        val requestedShipDate2 = clock.currentDateTime().plusDays(28)

        retailerUser.updateCart(
            request = UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = product.options.single().token.id,
                        quantity = 30L,
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = brand1Product2.options.single().token.id,
                        quantity = 42L,
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = brand2Product1.options.single().token.id,
                        quantity = 18L,
                    ),
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = brand2Product2.options.single().token.id,
                        quantity = 12L,
                    ),
                ),
                requestedShipDates = mapOf(
                    brand.token.id to requestedShipDate1.millis,
                    brand2.token.id to requestedShipDate2.millis,
                ),
            ),
        )

        val cartResponse = retailerUser.getCart()
        assertThat(cartResponse.brandCarts).hasSize(2)
        with(cartResponse.brandCarts.single { it.brandToken == brand.token.id }) {
            val cartItem1 = cartItems.values.single { it.productToken == product.token.id }
            assertThat(cartItem1.quantity).isEqualTo(30)
        }

        with(cartResponse.brandCarts.single { it.brandToken == brand2.token.id }) {
            val cartItem2 = cartItems.values.single { it.productToken == brand2Product1.token.id }
            assertThat(cartItem2.quantity).isEqualTo(18)

            val cartItem3 = cartItems.values.single { it.productToken == brand2Product2.token.id }
            assertThat(cartItem3.quantity).isEqualTo(12)
        }

        // Remove brand1product2 and brand2product1 from cart (soft deletion)
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand1Product2.options.single().token.id,
                    quantity = 0L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand2Product1.options.single().token.id,
                    quantity = 0L,
                ),
            ),
        )

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(listOf(brand.token), orderCartToken)

        transactor.callPrimaryReadOnly { session ->
            val dbBrandCartOrdered = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, orderCartToken)
                addEq(brandCarts.brandToken, brand.token)
            }.uniqueResult()!!

            assertThat(dbBrandCartOrdered).isNotNull()
            assertThat(dbBrandCartOrdered.items.map { it.productOptionToken.id }).containsExactlyInAnyOrder(
                product.options.single().token.id,
                brand1Product2.options.single().token.id,
            )
            assertThat(dbBrandCartOrdered.state).isEqualTo(BrandCart.State.CHECKED_OUT)
            assertThat(dbBrandCartOrdered.checkedOutAt).isNotNull()
            assertThat(dbBrandCartOrdered.requestedShipDate).isNull()
            assertThat(dbBrandCartOrdered.cartToken).isEqualTo(orderCartToken)
            assertThat(dbBrandCartOrdered.cart!!.active).isFalse()

            val dbCart = CartQueries.findByToken(session, cartResponse.token!!)
            val requestedShipDates = dbCart.getRequestedShipDates()
            assertThat(requestedShipDates).hasSize(1)
            assertThat(requestedShipDates.getValue(brand2.token.id)).isEqualTo(requestedShipDate2.millis)
            val dbBrandCartInCart = CartQueries.getBrandCarts(
                session = session,
                cartToken = retailerUser.cartToken,
                brandTokens = listOf(brand2.token),
            ).single()

            assertThat(dbBrandCartInCart).isNotNull()
            assertThat(dbBrandCartInCart.state).isEqualTo(BrandCart.State.ACTIVE)
            assertThat(dbBrandCartInCart.checkedOutAt).isNull()
            assertThat(dbBrandCartInCart.requestedShipDate).isEqualTo(requestedShipDate2)
            assertThat(dbBrandCartInCart.items.map { it.productOptionToken.id }).containsExactlyInAnyOrder(
                brand2Product1.options.single().token.id,
                brand2Product2.options.single().token.id,
            )
            assertThat(dbBrandCartInCart.cartToken).isEqualTo(retailerUser.cartToken)
            assertThat(dbBrandCartInCart.cart!!.active).isTrue()
        }

        // Add brand2product3 which should use the same brand cart as brand2product1 and brand2product2
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand2Product3.options.single().token.id,
                    quantity = 10L,
                ),
            ),
        )
        assertThat(retailerUser.getCart().brandCarts).hasSize(1)
        transactor.callPrimaryReadOnly { session ->
            val dbBrandCartInCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, retailerUser.cartToken)
                addEq(brandCarts.brandToken, brand2.token)
            }.uniqueResult()!!

            assertThat(dbBrandCartInCart).isNotNull()
            assertThat(dbBrandCartInCart.state).isEqualTo(BrandCart.State.ACTIVE)
            assertThat(dbBrandCartInCart.items.map { it.productOptionToken.id }).containsExactlyInAnyOrder(
                brand2Product1.options.single().token.id,
                brand2Product2.options.single().token.id,
                brand2Product3.options.single().token.id,
            )
            assertThat(dbBrandCartInCart.cartToken).isEqualTo(retailerUser.cartToken)
            assertThat(dbBrandCartInCart.cart!!.active).isTrue()
        }
    }

    @Test
    fun `checkout publishes event to recalculate review request banner`() {
        val brand2 = testSetupHelper.createBrand()
        val brand2Product1 = productBuilderProvider.get().build(brand2)
        val brand2Product2 = productBuilderProvider.get().build(brand2)

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.single().token.id,
                    quantity = 30L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand2Product1.options.single().token.id,
                    quantity = 20L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = brand2Product2.options.single().token.id,
                    quantity = 20L,
                ),
            ),
        )

        val cartToken = Token.generate<CART>()
        retailerUser.checkoutCart(listOf(brand.token), cartToken)

        assertThat(eventBus.listPublishedEvents<RecalculateBrandCartReviewAlertBannersEvent>().single())
            .isEqualTo(
                RecalculateBrandCartReviewAlertBannersEvent(
                    retailerToken = retailerUser.retailerToken,
                    affectedCartToken = cartToken,
                    affectedBrandTokens = setOf(brand.token),
                    affectedBrandCartTokens = listOf(),
                    affectedUserTokens = setOf(),
                    requestedByUserTokensByUserToken = mapOf(),
                    brandTokensByUserToken = mapOf(),
                ),
            )

        // Verify CartItemEvent is published for the cart item
        val cartItemEvents = eventBus.listPublishedEvents<CartItemEvent>()
        // Filter for events that belong to the correct brand
        val brandCartItemEvents = cartItemEvents.filter { it.brandToken == brand.token }
        assertThat(brandCartItemEvents).hasSize(1)
        assertThat(brandCartItemEvents.single())
            .satisfies { event ->
                assertThat(event.brandToken).isEqualTo(brand.token)
                assertThat(event.retailerToken).isEqualTo(retailerUser.retailerToken)
                assertThat(event.productToken).isEqualTo(product.token)
                assertThat(event.productOptionToken).isEqualTo(product.options.single().token)
                assertThat(event.quantity).isEqualTo(30L)
            }
    }

    @Test
    fun `saved for later items are not orphaned after checkout when item level SFL is enabled`() {
        // product: regular item being checked out
        // product2: item marked saved-for-later, must NOT end up pointing to the checked-out brand cart
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.single().token.id,
                    quantity = 10L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product2.options.single().token.id,
                    quantity = 5L,
                    savedForLater = true,
                ),
            ),
        )

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(listOf(brand.token), orderCartToken)

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                // The order cart should contain only the non-SFL item, checked out.
                val orderedBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                    addEq(brandCarts.cartToken, orderCartToken)
                    addEq(brandCarts.brandToken, brand.token)
                }.uniqueResult()!!
                assertThat(orderedBrandCart.state).isEqualTo(BrandCart.State.CHECKED_OUT)
                assertThat(orderedBrandCart.checkedOutAt).isNotNull()
                assertThat(orderedBrandCart.items.single().productOptionToken)
                    .isEqualTo(product.options.single().token)

                // There must be an active brand cart on the RETAILER cart for the SFL item.
                val sflBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                    addEq(brandCarts.cartToken, retailerUser.cartToken)
                    addEq(brandCarts.brandToken, brand.token)
                }.uniqueResult()
                assertThat(sflBrandCart).isNotNull()
                assertThat(sflBrandCart!!.checkedOutAt).isNull()
                assertThat(sflBrandCart.state).isNotEqualTo(BrandCart.State.CHECKED_OUT)

                // The SFL cart item must point to the new active brand cart, not the checked-out one.
                val sflCartItem = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                    addEq(cartItems.cartToken, retailerUser.cartToken)
                    addEq(cartItems.productOptionToken, product2.options.single().token)
                }.uniqueResult()
                assertThat(sflCartItem).isNotNull()
                assertThat(sflCartItem!!.checkedOutAt).isNull()
                assertThat(sflCartItem.brandCartToken).isEqualTo(sflBrandCart.token)
            }
        }
    }

    @Test
    @RunJobs
    fun `duplicated zero quantity items are not moved`() {
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.single().token.id,
                    quantity = 30L,
                ),
            ),
        )

        // create 2 duplicated zero quantity items
        transactor.callPrimary { session ->
            session.withoutIndexChecking {
                val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                    addEq(brandCarts.brandToken, brand.token)
                }.uniqueResult()
                val dbCartItem = dbBrandCart!!.items.single()
                dbCartItemFactory.create(
                    session = session,
                    token = Token.generate(),
                    dbCart = dbBrandCart.cart!!,
                    dbBrandCart = dbBrandCart,
                    isCustomProduct = false,
                    brandToken = brand.token,
                    productToken = product.token,
                    productOptionToken = product.options.single().token,
                    price = dbCartItem.singleItemPrice,
                    retailPrice = dbCartItem.singleItemRetailPrice,
                    quantity = 0L,
                    includesTester = dbCartItem.includesTester,
                    testerPriceCents = dbCartItem.testerPriceCents,
                    addedToCartAt = clock.currentDateTime(),
                    productCollectionToken = dbCartItem.productCollectionToken,
                    savedForLater = false,
                    selected = true,
                )
                dbCartItemFactory.create(
                    session = session,
                    token = Token.generate(),
                    dbCart = dbBrandCart.cart!!,
                    dbBrandCart = dbBrandCart,
                    isCustomProduct = false,
                    brandToken = brand.token,
                    productToken = product.token,
                    productOptionToken = product.options.single().token,
                    price = dbCartItem.singleItemPrice,
                    retailPrice = dbCartItem.singleItemRetailPrice,
                    quantity = 0L,
                    includesTester = dbCartItem.includesTester,
                    testerPriceCents = dbCartItem.testerPriceCents,
                    addedToCartAt = clock.currentDateTime(),
                    productCollectionToken = dbCartItem.productCollectionToken,
                    savedForLater = false,
                    selected = true,
                )
            }
        }

        eventBus.clearEvents<CartsBrandCartEvent>()
        retailerUser.checkoutCart(listOf(brand.token))
        assertThat(TestErrorAppender.takeMessages()).hasSize(2)

        lateinit var orderedBrandCartToken: Token<BRAND_CART>
        lateinit var newBrandCartToken: Token<BRAND_CART>

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                val dbBrandCarts = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                    addEq(brandCarts.brandToken, brand.token)
                }.list()

                val dbBrandCartOrdered = dbBrandCarts.single { it.checkedOutAt != null }
                // only one new brand cart is created for the zero quantity items
                val dbBrandCartNotOrdered = dbBrandCarts.single { it.checkedOutAt == null }

                assertThat(dbBrandCartOrdered).isNotNull()
                assertThat(dbBrandCartOrdered.items.single().productOptionToken)
                    .isEqualTo(product.options.single().token)
                assertThat(dbBrandCartOrdered.state).isEqualTo(BrandCart.State.CHECKED_OUT)
                assertThat(dbBrandCartOrdered.checkedOutAt).isNotNull()
                assertThat(dbBrandCartOrdered.cartToken).isNotEqualTo(retailerUser.cartToken)
                assertThat(dbBrandCartOrdered.cart!!.active).isFalse()

                orderedBrandCartToken = dbBrandCartOrdered.token

                // the duplicated item is moved to the new brand cart
                assertThat(dbBrandCartNotOrdered).isNotNull()
                assertThat(dbBrandCartNotOrdered.state).isEqualTo(BrandCart.State.ACTIVE)
                assertThat(dbBrandCartNotOrdered.checkedOutAt).isNull()
                assertThat(dbBrandCartNotOrdered.items.map { it.productOptionToken.id }).containsExactlyInAnyOrder(
                    product.options.single().token.id,
                    product.options.single().token.id,
                )
                assertThat(dbBrandCartNotOrdered.cartToken).isEqualTo(retailerUser.cartToken)
                assertThat(dbBrandCartNotOrdered.cart!!.active).isTrue()

                newBrandCartToken = dbBrandCartNotOrdered.token
            }
        }

        assertThat(eventBus.listPublishedEvents<CartsBrandCartEvent>()).hasSize(2)
        assertThat(eventBus.listPublishedEvents<CartsBrandCartEvent>().single { it.token == orderedBrandCartToken }.state)
            .isEqualTo(BrandCart.State.CHECKED_OUT)
        assertThat(eventBus.listPublishedEvents<CartsBrandCartEvent>().single { it.token == newBrandCartToken }.state)
            .isEqualTo(BrandCart.State.ACTIVE)

        // Verify CartItemEvent is published for the cart item
        val cartItemEvents = eventBus.listPublishedEvents<CartItemEvent>()
        // Filter for events that belong to the correct brand and are checked out
        val checkedOutBrandCartItemEvents = cartItemEvents.filter {
            it.brandToken == brand.token && it.checkedOutAt != null
        }
        assertThat(checkedOutBrandCartItemEvents).hasSize(1) // Only the non-zero quantity item is checked out
        assertThat(checkedOutBrandCartItemEvents.single())
            .satisfies { event ->
                assertThat(event.brandToken).isEqualTo(brand.token)
                assertThat(event.retailerToken).isEqualTo(retailerUser.retailerToken)
                assertThat(event.productToken).isEqualTo(product.token)
                assertThat(event.productOptionToken).isEqualTo(product.options.single().token)
                assertThat(event.quantity).isEqualTo(30L)
                assertThat(event.checkedOutAt).isNotNull()
            }
    }

    @Test
    fun `zero quantity items brand cart is moved to order cart during checkout`() {
        // Add product then delete it — brand ends up with only zero-quantity items at checkout
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.single().token.id,
                    quantity = 10L,
                ),
            ),
        )
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.single().token.id,
                    quantity = 0L,
                ),
            ),
        )

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(listOf(brand.token), orderCartToken)

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
                    addEq(brandCarts.brandToken, brand.token)
                }.uniqueResult()!!

                // The brand cart must be moved to the order cart, not left stranded on the retailer cart
                assertThat(dbBrandCart.cartToken).isEqualTo(orderCartToken)
            }
        }
    }

    @Test
    fun `unselected items stay in the retailer cart when includeOnlySelectedItems is set`() {
        // product: selected item being checked out
        // product2: unselected item, must stay in the retailer's cart on its own active brand cart
        addToCart(product, product2)
        unselect(product2)

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(listOf(brand.token), orderCartToken, includeOnlySelectedItems = true)

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                with(findBrandCarts(session, orderCartToken).single()) {
                    assertThat(state).isEqualTo(BrandCart.State.CHECKED_OUT)
                    assertThat(items.single().productOptionToken).isEqualTo(product.options.single().token)
                }

                val leftBehindBrandCart = findBrandCarts(session, retailerUser.cartToken).single()
                with(leftBehindBrandCart) {
                    assertThat(checkedOutAt).isNull()
                    assertThat(state).isEqualTo(BrandCart.State.ACTIVE)
                }

                with(findCartItem(session, product2)) {
                    assertThat(cartToken).isEqualTo(retailerUser.cartToken)
                    assertThat(checkedOutAt).isNull()
                    assertThat(brandCartToken).isEqualTo(leftBehindBrandCart.token)
                }
            }
        }
        MetricAssert.assertThatMetric(PartialCheckoutBrandCartMetric).recordedNoMetrics()
        MetricAssert.assertThatMetric(CheckoutLeftBehindCartItemMetric).recordedNoMetrics()
    }

    @Test
    fun `unselected items are checked out when includeOnlySelectedItems is not set`() {
        addToCart(product, product2)
        unselect(product2)

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(listOf(brand.token), orderCartToken)

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                with(findCartItem(session, product2)) {
                    assertThat(cartToken).isEqualTo(orderCartToken)
                    assertThat(checkedOutAt).isNotNull()
                }

                assertThat(findBrandCarts(session, retailerUser.cartToken)).isEmpty()
            }
        }
    }

    @Test
    fun `a brand with nothing selected is left untouched when includeOnlySelectedItems is set`() {
        val unselectedBrand = testSetupHelper.createBrand()
        val unselectedProduct = productBuilderProvider.get().build(unselectedBrand)
        addToCart(product, unselectedProduct)
        unselect(unselectedProduct)
        val originalBrandCartToken = retailerUser.getCart().brandCarts
            .single { it.brandToken == unselectedBrand.token.id }
            .token!!.toToken<BRAND_CART>()

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(
            listOf(brand.token, unselectedBrand.token),
            orderCartToken,
            includeOnlySelectedItems = true,
        )

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                with(findBrandCarts(session, orderCartToken).single()) {
                    assertThat(state).isEqualTo(BrandCart.State.CHECKED_OUT)
                    assertThat(items.single().productOptionToken).isEqualTo(product.options.single().token)
                }

                val unselectedBrandCart =
                    findBrandCarts(session, retailerUser.cartToken, unselectedBrand.token).single()

                with(unselectedBrandCart) {
                    assertThat(token).isEqualTo(originalBrandCartToken)
                    assertThat(checkedOutAt).isNull()
                    assertThat(state).isEqualTo(BrandCart.State.ACTIVE)
                }

                with(findCartItem(session, unselectedProduct)) {
                    assertThat(cartToken).isEqualTo(retailerUser.cartToken)
                    assertThat(checkedOutAt).isNull()
                    assertThat(brandCartToken).isEqualTo(originalBrandCartToken)
                }
            }
        }
    }

    @Test
    fun `only ordered items check out and leftovers move to a new brand cart with no requested ship date`() {
        val product3 = productBuilderProvider.get().build(brand)
        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(product, product2, product3).map { product ->
                    UpdateCartRequestV2.CartItemForUpdate(
                        productOptionToken = product.options.single().token.id,
                        quantity = 10L,
                    )
                },
                requestedShipDates = mapOf(brand.token.id to clock.currentDateTime().plusDays(21).millis),
            ),
        )
        val originalBrandCartToken = retailerUser.getCart().brandCarts.single().token!!.toToken<BRAND_CART>()

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(
            brandTokens = listOf(brand.token),
            orderCartToken = orderCartToken,
            cartItemTokens = listOf(cartItemToken(product)),
        )

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                with(findBrandCarts(session, orderCartToken).single()) {
                    assertThat(token).isEqualTo(originalBrandCartToken)
                    assertThat(state).isEqualTo(BrandCart.State.CHECKED_OUT)
                    assertThat(items.single().productOptionToken).isEqualTo(product.options.single().token)
                }

                val leftBehindBrandCart = findBrandCarts(session, retailerUser.cartToken).single()
                with(leftBehindBrandCart) {
                    assertThat(token).isNotEqualTo(originalBrandCartToken)
                    assertThat(checkedOutAt).isNull()
                    assertThat(state).isEqualTo(BrandCart.State.ACTIVE)
                    assertThat(requestedShipDate).isNull()
                }

                for (leftBehindProduct in listOf(product2, product3)) {
                    with(findCartItem(session, leftBehindProduct)) {
                        assertThat(cartToken).isEqualTo(retailerUser.cartToken)
                        assertThat(checkedOutAt).isNull()
                        assertThat(brandCartToken).isEqualTo(leftBehindBrandCart.token)
                    }
                }
            }
        }
        MetricAssert.assertThatMetric(PartialCheckoutBrandCartMetric).hasCountOf(1)
        MetricAssert.assertThatMetric(CheckoutLeftBehindCartItemMetric).hasCountOf(2)
    }

    @Test
    fun `cart item tokens decide what is checked out even when includeOnlySelectedItems is set`() {
        addToCart(product, product2)
        unselect(product)

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(
            brandTokens = listOf(brand.token),
            orderCartToken = orderCartToken,
            includeOnlySelectedItems = true,
            cartItemTokens = listOf(cartItemToken(product)),
        )

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                assertThat(findCartItem(session, product).cartToken).isEqualTo(orderCartToken)
                assertThat(findCartItem(session, product2).cartToken).isEqualTo(retailerUser.cartToken)
            }
        }
    }

    @Test
    fun `deleted items move with the ordered brand cart when cart item tokens are set`() {
        val deletedProduct = productBuilderProvider.get().build(brand)
        addToCart(product, product2, deletedProduct)
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = deletedProduct.options.single().token.id,
                    quantity = 0L,
                ),
            ),
        )

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(
            brandTokens = listOf(brand.token),
            orderCartToken = orderCartToken,
            cartItemTokens = listOf(cartItemToken(product)),
        )

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                val orderedBrandCart = findBrandCarts(session, orderCartToken).single()
                with(findCartItem(session, deletedProduct)) {
                    assertThat(cartToken).isEqualTo(orderCartToken)
                    assertThat(brandCartToken).isEqualTo(orderedBrandCart.token)
                }
                assertThat(findCartItem(session, product2).cartToken).isEqualTo(retailerUser.cartToken)
            }
        }
    }

    @Test
    fun `saved for later items stay in the retailer cart even when their tokens are sent`() {
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.single().token.id,
                    quantity = 10L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product2.options.single().token.id,
                    quantity = 5L,
                    savedForLater = true,
                ),
            ),
        )

        val savedForLaterItemToken = transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking { findCartItem(session, product2).token }
        }

        val orderCartToken = Token.generate<CART>()
        retailerUser.checkoutCart(
            brandTokens = listOf(brand.token),
            orderCartToken = orderCartToken,
            cartItemTokens = listOf(cartItemToken(product), savedForLaterItemToken),
        )

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                with(findBrandCarts(session, orderCartToken).single()) {
                    assertThat(state).isEqualTo(BrandCart.State.CHECKED_OUT)
                    assertThat(items.single().productOptionToken).isEqualTo(product.options.single().token)
                }

                val leftBehindBrandCart = findBrandCarts(session, retailerUser.cartToken).single()
                assertThat(leftBehindBrandCart.checkedOutAt).isNull()

                with(findCartItem(session, product2)) {
                    assertThat(cartToken).isEqualTo(retailerUser.cartToken)
                    assertThat(checkedOutAt).isNull()
                    assertThat(brandCartToken).isEqualTo(leftBehindBrandCart.token)
                }
            }
        }
        MetricAssert.assertThatMetric(PartialCheckoutBrandCartMetric).recordedNoMetrics()
        MetricAssert.assertThatMetric(CheckoutLeftBehindCartItemMetric).recordedNoMetrics()
    }

    private fun addToCart(vararg products: TestSetupProduct) {
        retailerUser.updateCart(
            products.map { product ->
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.single().token.id,
                    quantity = 10L,
                )
            },
        )
    }

    private fun cartItemToken(product: TestSetupProduct): Token<CART_ITEM> {
        return retailerUser.getCart().brandCarts
            .flatMap { it.cartItems.values }
            .single { it.productOptionToken == product.options.single().token.id }
            .token!!
            .toToken()
    }

    private fun unselect(product: TestSetupProduct) {
        retailerUser.batchUpdateCartItemsSelected(
            BatchUpdateCartItemSelectedRequest(selectedByCartItemToken = mapOf(cartItemToken(product).id to false)),
        )
    }

    private fun findBrandCarts(
        session: ReadSession,
        cartToken: Token<CART>,
        brandToken: Token<BRAND> = brand.token,
    ): List<DbBrandCart> {
        return session.createYawnCriteria(DbBrandCartTable) { brandCarts ->
            addEq(brandCarts.cartToken, cartToken)
            addEq(brandCarts.brandToken, brandToken)
        }.list()
    }

    private fun findCartItem(session: ReadSession, product: TestSetupProduct): DbCartItem {
        return session.createYawnCriteria(DbCartItemTable) { cartItems ->
            addEq(cartItems.productOptionToken, product.options.single().token)
        }.uniqueResult()!!
    }
}
