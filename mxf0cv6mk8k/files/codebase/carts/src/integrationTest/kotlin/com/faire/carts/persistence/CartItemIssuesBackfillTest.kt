package com.faire.carts.persistence

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.persistence.CartItemIssuesBackfill.Parameters
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.flatMapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.CartItemV2
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.languages.Language
import com.faire.test.DisableInjectorCache
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
@DisableInjectorCache
internal class CartItemIssuesBackfillTest {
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

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var moneyFormatter: MoneyFormatter

    @Test
    @RunJobs
    fun `issues are backfilled`() {
        val brand = testSetupHelper.createBrand()
        val product1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val product2 = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption1 = testSetupHelper.createProductOption(productToken = product1.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        val retailerUser = retailerUserTesterFactory.create()
        val cartItem = retailerUser.addToCart(
            product1,
            productOption1,
            10L,
        ).getSingleCartItem()

        retailerUser.addToCart(
            product2,
            productOption2,
            5L,
        )

        testSetupHelper.updateProduct(product1.token) { event ->
            event.copy(unitMultiplier = 0L, lifecycleState = Product.LifecycleState.DRAFT)
        }

        transactor.callPrimary { session ->
            val dbCartItemIssue = session.createYawnCriteria(DbCartItemIssueTable) { issue ->
                addEq(issue.cid.cartItemToken, cartItem.token!!.toToken<CART_ITEM>())
            }.uniqueResult()!!

            for (action in dbCartItemIssue.actions) {
                session.delete(action)
            }
            session.delete(dbCartItemIssue)
        }

        val dryRun = backfila.createDryRun<CartItemIssuesBackfill>(Parameters())
        dryRun.batchSize = 1
        dryRun.execute()

        transactor.callPrimary { session ->
            val dbCartItemIssue = session.createYawnCriteria(DbCartItemIssueTable) { issue ->
                addEq(issue.cid.cartItemToken, cartItem.token!!.toToken<CART_ITEM>())
            }.uniqueResult()
            assertThat(dbCartItemIssue).isNull()
        }

        val wetRun = backfila.createWetRun<CartItemIssuesBackfill>(Parameters())
        wetRun.batchSize = 1
        wetRun.execute()

        transactor.callPrimary { session ->
            val dbCartItemIssue = session.createYawnCriteria(DbCartItemIssueTable) { issue ->
                addEq(issue.cid.cartItemToken, cartItem.token!!.toToken<CART_ITEM>())
            }.uniqueResult()!!

            with(wireAdapter.toWire(dbCartItemIssue)) {
                assertThat(cartItemToken).isEqualTo(cartItem.token)
                assertThat(reason).isEqualTo(CartItemIssue.Reason.PRODUCT_DEACTIVATED)
                assertThat(actions).containsExactlyInAnyOrder(CartItemIssue.Action.REMOVE)
                assertThat(message).isEqualTo("No longer available")
            }
        }
    }

    @Test
    @RunJobs
    fun `can specify which carts and cart items to backfill`() {
        val brand = testSetupHelper.createBrand()
        val productsAndOptions = List(2) {
            val product = testSetupHelper.publishProduct(brandToken = brand.token)
            val productOption = testSetupHelper.createProductOption(productToken = product.token)
            Pair(product, productOption)
        }

        val retailersAndCartItems = List(2) {
            val retailerUser = retailerUserTesterFactory.create()
            val cartItems = productsAndOptions.flatMapToSet { (product, productOption) ->
                retailerUser.addToCart(product, productOption, 9L).getAllCartItems().map { it.token!!.toToken<CART_ITEM>() }
            }
            Pair(retailerUser, cartItems)
        }

        for ((product, _) in productsAndOptions) {
            testSetupHelper.updateProduct(product.token) { event ->
                event.copy(unitMultiplier = 0L, lifecycleState = Product.LifecycleState.DRAFT)
            }
        }

        for ((retailerUser, cartItemTokens) in retailersAndCartItems) {
            clearCartItemIssuesAndRunBackfill(cartTokens = listOf(retailerUser.cartToken))
            assertThat(getAllCartItemTokensWithIssues()).containsExactlyInAnyOrderElementsOf(cartItemTokens)
        }

        clearCartItemIssuesAndRunBackfill(cartTokens = retailersAndCartItems.map { it.first.cartToken })
        assertThat(getAllCartItemTokensWithIssues())
            .containsExactlyInAnyOrderElementsOf(retailersAndCartItems.flatMap { it.second })

        for ((_, cartItemTokens) in retailersAndCartItems) {
            clearCartItemIssuesAndRunBackfill(cartItemTokens = cartItemTokens.take(1))
            assertThat(getAllCartItemTokensWithIssues()).containsExactly(cartItemTokens.first())
        }

        clearCartItemIssuesAndRunBackfill(cartItemTokens = retailersAndCartItems.flatMap { it.second })
        assertThat(getAllCartItemTokensWithIssues())
            .containsExactlyInAnyOrderElementsOf(retailersAndCartItems.flatMap { it.second })

        // Filter is conjunctive, so we get nothing since the cart items are not in the specified cart
        clearCartItemIssuesAndRunBackfill(
            cartTokens = retailersAndCartItems.take(1).map { it.first.cartToken },
            cartItemTokens = retailersAndCartItems.takeLast(1).flatMap { it.second },
        )
        assertThat(getAllCartItemTokensWithIssues()).isEmpty()
    }

    @Test
    @RunJobs
    fun `mixed-shipping open-sizing cart items show MOQ issues on all items in order`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()

        val now = clock.currentDateTime() // January 2016
        val firstShipDate = now.plusMonths(1)
        val secondShipDate = now.plusMonths(2)

        val mixedShippingOpenSizingProduct = testSetupHelper.publishProduct(
            brandToken = brand.token,
            unitMultiplier = 1,
            perStyleMinOrderQuantity = 3,
        )
        val prices = listOf(
            ProductOption.Price(
                geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                wholesalePrice = moneyOf(10_00L, CurrencyUnit.USD),
                retailPrice = moneyOf(20_00L, CurrencyUnit.USD),
            ),
        )
        val p1po1 = testSetupHelper.createProductOption(
            productToken = mixedShippingOpenSizingProduct.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields("size", "S"),
            ),
            prices = prices,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
        )
        testSetupHelper.createProductOption(
            productToken = mixedShippingOpenSizingProduct.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields("size", "M"),
            ),
            prices = prices,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = firstShipDate,
            expectedShipWindowDays = 30,
        )
        testSetupHelper.createProductOption(
            productToken = mixedShippingOpenSizingProduct.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields("size", "L"),
            ),
            prices = prices,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
        )
        val p1po4 = testSetupHelper.createProductOption(
            productToken = mixedShippingOpenSizingProduct.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields("size", "XL"),
            ),
            prices = prices,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = secondShipDate,
            expectedShipWindowDays = 30,
        )

        val cartItems = listOf(
            CartItemV2(
                productOptionToken = p1po1.token.id,
                quantity = 2L,
            ),
            CartItemV2(
                productOptionToken = p1po4.token.id,
                quantity = 1L,
            ),
        )

        val updateCartResponse = retailerUser.updateCart(cartItems)

        testSetupHelper.updateProduct(mixedShippingOpenSizingProduct.token) { event ->
            event.copy(perStyleMinOrderQuantity = 5)
        }

        with(updateCartResponse) {
            val brandCart = brandCarts.single()
            val brandCartItems = brandCart.cartItems.values.toList()

            assertThat(brandCartItems).hasSize(2)
            val atsItem = brandCartItems
                .single { it.productOptionToken == p1po1.token.id }
            val marchItem = brandCartItems
                .single { it.productOptionToken == p1po4.token.id }

            transactor.callPrimary { session ->
                // ATS item assertions
                val atsDbCartItemIssues = CartItemIssueQueries.getCartItemIssues(session, token!!.toToken(), setOf(atsItem.token!!.toToken()))
                assertThat(atsDbCartItemIssues.map { it.reason }).containsExactly(CartItemIssue.Reason.INVALID_MOQ_OPEN_SIZING)

                // March preorder assertions
                val marchDbCartItemIssues = CartItemIssueQueries.getCartItemIssues(session, token!!.toToken(), setOf(marchItem.token!!.toToken()))
                assertThat(marchDbCartItemIssues.map { it.reason }).containsExactly(CartItemIssue.Reason.INVALID_MOQ_OPEN_SIZING)
            }
        }

        // Clear the issues
        transactor.callPrimary { session ->
            val cartItemTokens = updateCartResponse.getAllCartItems().map { it.token!!.toToken<CART_ITEM>() }
            val dbCartItemIssues = session.createYawnCriteria(DbCartItemIssueTable) { issue ->
                addIn(issue.cid.cartItemToken, cartItemTokens)
            }.list()

            for (dbCartItemIssue in dbCartItemIssues) {
                for (action in dbCartItemIssue.actions) {
                    session.delete(action)
                }
                session.delete(dbCartItemIssue)
            }
        }

        // Run backfill
        val wetRun = backfila.createWetRun<CartItemIssuesBackfill>(Parameters())
        wetRun.batchSize = 1
        wetRun.execute()

        // Revalidate
        with(updateCartResponse) {
            val brandCart = brandCarts.single()
            val brandCartItems = brandCart.cartItems.values.toList()

            assertThat(brandCartItems).hasSize(2)
            val atsItem = brandCartItems
                .single { it.productOptionToken == p1po1.token.id }
            val marchItem = brandCartItems
                .single { it.productOptionToken == p1po4.token.id }

            transactor.callPrimary { session ->
                // ATS item assertions
                val atsDbCartItemIssues = CartItemIssueQueries
                    .getCartItemIssues(session, token!!.toToken(), setOf(atsItem.token!!.toToken()))
                assertThat(atsDbCartItemIssues.map { it.reason }).containsExactly(CartItemIssue.Reason.INVALID_MOQ_OPEN_SIZING)

                // March preorder assertions
                val marchDbCartItemIssues = CartItemIssueQueries
                    .getCartItemIssues(session, token!!.toToken(), setOf(marchItem.token!!.toToken()))
                assertThat(marchDbCartItemIssues.map { it.reason }).containsExactly(CartItemIssue.Reason.INVALID_MOQ_OPEN_SIZING)
            }
        }
    }

    @Test
    @RunJobs
    fun `validated localized error message backfill`() {
        val frRetailer = retailerUserTesterFactory.create(
            country = Country.FRA,
            localeKey = LocaleKey(Country.FRA, Language.FRA),
        )
        val brand = testSetupHelper.createBrand()
        val p1 = testSetupHelper.publishProduct(brandToken = brand.token)
        val p1po1 = testSetupHelper.createProductOption(
            productToken = p1.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, CurrencyUnit.USD),
                    retailPrice = moneyOf(20_00L, CurrencyUnit.USD),
                ),
            ),
        )

        val addToCartResponse = frRetailer.addToCart(p1, p1po1, quantity = 2)

        testSetupHelper.updateProductOption(p1po1.token) { event ->
            event.copy(
                prices = listOf(
                    ProductOption.Price(
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(12_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(24_00L, CurrencyUnit.USD),
                    ),
                ),
            )
        }
        val cartItem = addToCartResponse.getSingleCartItem()

        val cartToken = addToCartResponse.token!!.toToken<CART>()
        val cartItemToken = cartItem.token!!.toToken<CART_ITEM>()
        transactor.callPrimaryReadOnly { session ->
            val dbCartItemIssue = CartItemIssueQueries.getCartItemIssues(
                session = session,
                cartToken = cartToken,
                cartItemTokens = setOf(cartItemToken),
            ).single()
            with(dbCartItemIssue) {
                assertThat(reason).isEqualTo(CartItemIssue.Reason.STALE_PRICE)
                assertThat(actions.map { it.cid.action }).containsExactlyInAnyOrder(
                    CartItemIssue.Action.REMOVE,
                    CartItemIssue.Action.ACK,
                )
                assertThat(message).isEqualTo(
                    stringTranslator.get(
                        LocaleKey.FRENCH,
                        "cart_redesign.item_issue.stale_price",
                        moneyFormatter.formatWithLocale(
                            currencyLocaleKey = CurrencyLocaleKey(Country.FRA, Language.FRA),
                            money = moneyOf(8_00L, CurrencyUnit.EUR),
                        ),
                        moneyFormatter.formatWithLocale(
                            currencyLocaleKey = CurrencyLocaleKey(Country.FRA, Language.FRA),
                            money = moneyOf(9_60L, CurrencyUnit.EUR),
                        ),
                    ),
                )
            }
        }

        // Clear the issues
        transactor.callPrimary { session ->
            val dbCartItemIssue = session.createYawnCriteria(DbCartItemIssueTable) { issue ->
                addEq(issue.cid.cartItemToken, cartItemToken)
            }.uniqueResult()!!

            for (action in dbCartItemIssue.actions) {
                session.delete(action)
            }
            session.delete(dbCartItemIssue)
        }

        // Run backfill
        val wetRun = backfila.createWetRun<CartItemIssuesBackfill>(Parameters())
        wetRun.batchSize = 1
        wetRun.execute()

        transactor.callPrimaryReadOnly { session ->
            val dbCartItemIssue = CartItemIssueQueries.getCartItemIssues(
                session = session,
                cartToken = cartToken,
                cartItemTokens = setOf(cartItemToken),
            ).single()
            with(dbCartItemIssue) {
                assertThat(reason).isEqualTo(CartItemIssue.Reason.STALE_PRICE)
                assertThat(actions.map { it.cid.action }).containsExactlyInAnyOrder(
                    CartItemIssue.Action.REMOVE,
                    CartItemIssue.Action.ACK,
                )
                assertThat(message).isEqualTo(
                    stringTranslator.get(
                        LocaleKey.FRENCH,
                        "cart_redesign.item_issue.stale_price",
                        moneyFormatter.formatWithLocale(
                            currencyLocaleKey = CurrencyLocaleKey(Country.FRA, Language.FRA),
                            money = moneyOf(8_00L, CurrencyUnit.EUR),
                        ),
                        moneyFormatter.formatWithLocale(
                            currencyLocaleKey = CurrencyLocaleKey(Country.FRA, Language.FRA),
                            money = moneyOf(9_60L, CurrencyUnit.EUR),
                        ),
                    ),
                )
            }
        }
    }

    private fun clearCartItemIssuesAndRunBackfill(
        cartTokens: Collection<Token<CART>> = listOf(),
        cartItemTokens: Collection<Token<CART_ITEM>> = listOf(),
    ) {
        transactor.callPrimary { session ->
            for (dbCartItemIssue in session.withoutIndexChecking { createYawnCriteria(DbCartItemIssueTable).list() }) {
                for (action in dbCartItemIssue.actions) {
                    session.delete(action)
                }
                session.delete(dbCartItemIssue)
            }
        }

        backfila.createWetRun<CartItemIssuesBackfill>(
            Parameters(
                cartTokensString = cartTokens.joinToString { it.id },
                cartItemTokensString = cartItemTokens.joinToString { it.id },
            ),
        ).execute()
    }

    private fun getAllCartItemTokensWithIssues(): List<Token<CART_ITEM>> {
        return transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking { createYawnCriteria(DbCartItemIssueTable).list() }.map { it.cartItem.token }
        }
    }
}
