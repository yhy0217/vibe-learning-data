package com.faire.carts.issues.auto_resolution

import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.ProductOptionPriceQueries
import com.faire.carts.producers.CartsPersistenceTestHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class PriceUpdateCartItemIssueResolverTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var priceUpdateCartItemIssueResolver: PriceUpdateCartItemIssueResolver

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var cartsPersistenceTestHelper: CartsPersistenceTestHelper

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `tryResolvePrepack proceeds when all items have same currency`() {
        val brand = testSetupHelper.createBrand()

        val (productEvent, options) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("size", "S", type = ProductVariationType.SIZE),
                ProductVariation("size", "M", type = ProductVariationType.SIZE),
            ),
            wholesalePriceCents = 1000L,
        )
        val prepackEvent = prePackTestUtils.makePrePackFrom2OptionProduct(
            productEvent,
            options[0],
            options[1],
        )

        retailerUser.addPrePackToCart(prepackEvent.token, quantity = 2)

        transactor.callPrimary { session ->
            val cartItems = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)
            val prepackCartItems = cartItems.filter { it.productCollectionToken != null }
            assertThat(prepackCartItems).isNotEmpty()

            val representativeItem = prepackCartItems.first()
            val dbCartItemIssue = cartsPersistenceTestHelper.createDbCartItemIssue(
                session = session,
                dbCartItem = representativeItem,
                staleEntityToken = representativeItem.productToken,
                staleEntityVersion = 1L,
                issue = CartItemIssue(
                    reason = CartItemIssue.Reason.STALE_PRICE,
                    message = "Price has changed",
                    actions = listOf(CartItemIssue.Action.ACK),
                    cartItemToken = representativeItem.token.id,
                ),
            )

            val result = priceUpdateCartItemIssueResolver.tryResolvePrepack(
                session = session,
                dbCartItemIssue = dbCartItemIssue,
                prepackToken = prepackCartItems.first().productCollectionToken!!,
                dbPrepackCartItems = prepackCartItems,
            )

            assertThat(result).isNotNull()
            assertThat(result?.resolutionType).isEqualTo(ResolutionType.PRICE_UPDATED)
        }
    }

    @Test
    fun `tryResolvePrepack returns null when items have mixed currencies`() {
        val brand = testSetupHelper.createBrand()

        val (usdProduct, usdOptions) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("size", "S", type = ProductVariationType.SIZE),
            ),
            wholesalePriceCents = 1000L,
        )

        val (eurProduct, eurOptions) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("size", "M", type = ProductVariationType.SIZE),
            ),
            wholesalePriceCents = 1000L,
        )

        val prepackToken = Token.generate<TokenType.PREPACK>()

        retailerUser.addToCart(usdProduct, usdOptions[0], quantity = 1)
        retailerUser.addToCart(eurProduct, eurOptions[0], quantity = 1)

        transactor.callPrimary { session ->
            val cartItems = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)
            val usdCartItem = cartItems.first { it.productToken == usdProduct.token }
            val eurCartItem = cartItems.first { it.productToken == eurProduct.token }

            usdCartItem.productCollectionToken = prepackToken
            eurCartItem.productCollectionToken = prepackToken

            eurCartItem.updateCurrency("EUR")

            session.flush()

            val prepackItems = listOf(usdCartItem, eurCartItem)

            val currencies = prepackItems.mapToSet { it.currency }
            assertThat(currencies).hasSize(2)
            assertThat(currencies).containsExactlyInAnyOrder(CurrencyUnit.USD, CurrencyUnit.EUR)

            val issue = cartsPersistenceTestHelper.createDbCartItemIssue(
                session = session,
                dbCartItem = usdCartItem,
                staleEntityToken = usdCartItem.productToken,
                staleEntityVersion = 1L,
                issue = CartItemIssue(
                    reason = CartItemIssue.Reason.STALE_PRICE,
                    message = "Price has changed",
                    actions = listOf(CartItemIssue.Action.ACK),
                    cartItemToken = usdCartItem.token.id,
                ),
            )

            val result = priceUpdateCartItemIssueResolver.tryResolvePrepack(
                session = session,
                dbCartItemIssue = issue,
                prepackToken = prepackToken,
                dbPrepackCartItems = prepackItems,
            )

            assertThat(result).isNull()

            val errorLog = TestErrorAppender.takeLastMessageContaining("Prepack items have mixed currencies")
            assertThat(errorLog).isNotNull()
            assertThat(errorLog).contains("skipping price update")
        }
    }

    @Test
    fun `tryResolve returns null when fetched wholesale price is zero`() {
        val brand = testSetupHelper.createBrand()
        val product = productBuilderProvider.get().build(brand)

        retailerUser.addToCart(product)

        transactor.callPrimary { session ->
            val cartItems = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)
            val cartItem = cartItems.single()

            val dbProductOptionPrice = ProductOptionPriceQueries.getProductOptionPricesForCartItemIssuesValidation(
                session = session,
                productOptionTokens = listOf(cartItem.productOptionToken),
            ).values.flatten().single()

            dbProductOptionPrice.wholesalePriceCents = 0L
            session.update(dbProductOptionPrice)

            val dbCartItemIssue = cartsPersistenceTestHelper.createDbCartItemIssue(
                session = session,
                dbCartItem = cartItem,
                staleEntityToken = cartItem.productOptionToken,
                staleEntityVersion = 1L,
                issue = CartItemIssue(
                    reason = CartItemIssue.Reason.STALE_PRICE,
                    message = "Price has changed",
                    actions = listOf(CartItemIssue.Action.ACK),
                    cartItemToken = cartItem.token.id,
                ),
            )

            val result = priceUpdateCartItemIssueResolver.tryResolve(session, dbCartItemIssue)
            assertThat(result).isNull()
        }

        assertThat(
            TestErrorAppender.takeLastMessageContaining("Zero wholesale price for cart item or product option"),
        ).isNotNull()
    }

    @Test
    fun `tryResolvePrepack returns null when a fetched wholesale price is zero`() {
        val brand = testSetupHelper.createBrand()

        val (productEvent, options) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("size", "S", type = ProductVariationType.SIZE),
                ProductVariation("size", "M", type = ProductVariationType.SIZE),
            ),
            wholesalePriceCents = 1000L,
        )
        val prepackEvent = prePackTestUtils.makePrePackFrom2OptionProduct(
            productEvent,
            options[0],
            options[1],
        )

        retailerUser.addPrePackToCart(prepackEvent.token, quantity = 2)

        transactor.callPrimary { session ->
            val cartItems = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)
            val prepackCartItems = cartItems.filter { it.productCollectionToken != null }
            val firstCartItem = prepackCartItems.first()

            val dbProductOptionPrice = ProductOptionPriceQueries.getProductOptionPricesForCartItemIssuesValidation(
                session = session,
                productOptionTokens = listOf(firstCartItem.productOptionToken),
            ).values.flatten().single()

            dbProductOptionPrice.wholesalePriceCents = 0L
            session.update(dbProductOptionPrice)

            val dbCartItemIssue = cartsPersistenceTestHelper.createDbCartItemIssue(
                session = session,
                dbCartItem = firstCartItem,
                staleEntityToken = firstCartItem.productToken,
                staleEntityVersion = 1L,
                issue = CartItemIssue(
                    reason = CartItemIssue.Reason.STALE_PRICE,
                    message = "Price has changed",
                    actions = listOf(CartItemIssue.Action.ACK),
                    cartItemToken = firstCartItem.token.id,
                ),
            )

            val result = priceUpdateCartItemIssueResolver.tryResolvePrepack(
                session = session,
                dbCartItemIssue = dbCartItemIssue,
                prepackToken = prepackCartItems.first().productCollectionToken!!,
                dbPrepackCartItems = prepackCartItems,
            )

            assertThat(result).isNull()
        }

        assertThat(
            TestErrorAppender.takeLastMessageContaining("Zero wholesale price for cart item or product option"),
        ).isNotNull()
    }
}
