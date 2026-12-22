package com.faire.carts.issues.auto_resolution

import com.faire.brands.BrandEvent
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.CartItemIssueQueries
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.DbCartItemIssue
import com.faire.carts.persistence.ProductCollectionQueries
import com.faire.carts.persistence.ProductOptionPriceQueries
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.ProductCollection.State.DELETED
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ChangeQuantityCartItemIssueResolverErrorHandlingTest {
    @MiskTestModule
    val module: Module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var dbCartItemIssueFactory: DbCartItemIssue.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var changeQuantityCartItemIssueResolver: ChangeQuantityCartItemIssueResolver

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct
    private lateinit var prepackProduct: TestSetupProduct
    private lateinit var prepack: ProductCollectionEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = productBuilderProvider.get().build(brand)
        prepackProduct = productBuilderProvider.get()
            .addProductOptionVariant("size", "S")
            .addProductOptionVariant("size", "M")
            .build(brand)

        prepack = prePackTestUtils.makePrePackFrom2OptionProduct(
            product = prepackProduct.productEvent,
            productOption1 = prepackProduct.options[0],
            productOption2 = prepackProduct.options[1],
        )
    }

    @Test
    fun `log an error if the issue does not have a suggested quantity`() {
        retailerUser.addToCart(product, cases = 1L)
        retailerUser.addPrePackToCart(prepack.token, quantity = 2L)

        transactor.callPrimary { session -> createCartItemIssuesForItems(session, suggestedQuantity = null) }

        transactor.callPrimary { session ->
            val dbCartItems = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)
            val dbSingleCartItem = dbCartItems.single { it.productCollectionToken == null }
            val dbPrepackCartItems = dbCartItems.filter { it.productCollectionToken != null }

            val dbCartItemIssues = CartItemIssueQueries.getCartItemIssuesByCartItemTokens(
                session = session,
                cartItemTokens = dbCartItems.map { it.token },
            )
            val dbSingleCartItemIssue = dbCartItemIssues.getValue(dbSingleCartItem.token).single()
            val representativeDbCartItem = dbPrepackCartItems.minBy { it.token }
            val representativeDbCartItemIssue = dbCartItemIssues.getValue(representativeDbCartItem.token).single()

            assertThat(changeQuantityCartItemIssueResolver.tryResolve(session, dbSingleCartItemIssue)).isNull()
            assertThat(
                changeQuantityCartItemIssueResolver.tryResolvePrepack(
                    session = session,
                    dbCartItemIssue = representativeDbCartItemIssue,
                    prepackToken = prepack.token,
                    dbPrepackCartItems = dbPrepackCartItems,
                ),
            ).isNull()
        }

        assertThat(TestErrorAppender.takeLastMessagesContaining("No suggested quantity for cart item issue")).hasSize(2)
    }

    @Test
    fun `logs an error if unable to load prepack`() {
        retailerUser.addPrePackToCart(prepack.token, quantity = 2L)

        testSetupHelper.updateProductCollection(prepack.token) { it.copy(state = DELETED, prepackItems = listOf()) }

        transactor.callPrimary { session ->
            createCartItemIssuesForItems(session)

            val dbPrepack = ProductCollectionQueries.findByToken(session, prepack.token)
            session.delete(dbPrepack)
        }

        transactor.callPrimary { session ->
            val dbCartItems = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)

            val representativeDbCartItem = dbCartItems.minBy { it.token }
            val representativeDbCartItemIssue = CartItemIssueQueries.getCartItemIssues(
                session = session,
                cartToken = retailerUser.cartToken,
                cartItemTokens = listOf(representativeDbCartItem.token),
            ).single()

            assertThat(
                changeQuantityCartItemIssueResolver.tryResolvePrepack(
                    session = session,
                    dbCartItemIssue = representativeDbCartItemIssue,
                    prepackToken = prepack.token,
                    dbPrepackCartItems = dbCartItems,
                ),
            ).isNull()
        }

        assertThat(TestErrorAppender.takeLastMessagesContaining("Unable to load prepack")).isNotNull()
    }

    @Test
    fun `returns null and logs error for negative quantity`() {
        retailerUser.addToCart(product, cases = 1L)

        transactor.callPrimary { session ->
            createCartItemIssuesForItems(session, suggestedQuantity = -5L)
        }

        transactor.callPrimary { session ->
            val dbCartItem = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken).single()
            val dbCartItemIssue = CartItemIssueQueries.getCartItemIssues(
                session = session,
                cartToken = retailerUser.cartToken,
                cartItemTokens = listOf(dbCartItem.token),
            ).single()

            // Should return null (early return)
            assertThat(changeQuantityCartItemIssueResolver.tryResolve(session, dbCartItemIssue)).isNull()
        }

        // Verify error log with metadata
        with(TestErrorAppender.takeLastMessagesContainingMetadataField("faire.cart_item_token").single()) {
            assertThat(message).contains("Invalid negative quantity")
            assertThat(metadata).containsKeys("faire.cart_item_token", "faire.brand.token", "faire.product_token", "faire.quantity")
        }
    }

    @Test
    fun `logs error but continues processing for zero quantity`() {
        retailerUser.addToCart(product, cases = 5L)

        transactor.callPrimary { session ->
            createCartItemIssuesForItems(session, suggestedQuantity = 0L)
        }

        transactor.callPrimary { session ->
            val dbCartItems = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)
            val dbCartItem = dbCartItems.single()
            val dbCartItemIssue = CartItemIssueQueries.getCartItemIssues(
                session = session,
                cartToken = retailerUser.cartToken,
                cartItemTokens = listOf(dbCartItem.token),
            ).single()

            // Should succeed (not return null)
            val result = changeQuantityCartItemIssueResolver.tryResolve(session, dbCartItemIssue)
            assertThat(result).isNotNull()
            assertThat(result?.resolutionType).isEqualTo(ResolutionType.QUANTITY_UPDATED)

            // Verify quantity was changed to 0
            val updatedCartItem = CartItemQueries.findByToken(session, dbCartItem.token)
            assertThat(updatedCartItem.quantity).isEqualTo(0L)
        }

        // Verify error log with metadata
        with(TestErrorAppender.takeLastMessagesContainingMetadataField("faire.cart_item_token").single()) {
            assertThat(message).contains("Zero quantity")
            assertThat(metadata).containsKeys("faire.cart_item_token", "faire.brand.token", "faire.product_token", "faire.quantity")
        }
    }

    @Test
    fun `returns null and logs error for negative quantity in prepack`() {
        retailerUser.addPrePackToCart(prepack.token, quantity = 2L)

        transactor.callPrimary { session ->
            createCartItemIssuesForItems(session, suggestedQuantity = -3L)
        }

        transactor.callPrimary { session ->
            val dbCartItems = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)
            val representativeDbCartItem = dbCartItems.minBy { it.token }
            val representativeDbCartItemIssue = CartItemIssueQueries.getCartItemIssues(
                session = session,
                cartToken = retailerUser.cartToken,
                cartItemTokens = listOf(representativeDbCartItem.token),
            ).single()

            // Should return null (early return)
            assertThat(
                changeQuantityCartItemIssueResolver.tryResolvePrepack(
                    session = session,
                    dbCartItemIssue = representativeDbCartItemIssue,
                    prepackToken = prepack.token,
                    dbPrepackCartItems = dbCartItems,
                ),
            ).isNull()
        }

        // Verify error log
        val logEntries = TestErrorAppender.takeLastMessagesContainingMetadataField("faire.cart_item_token")
        assertThat(logEntries).isNotEmpty()
    }

    @Test
    fun `logs error but continues processing for zero quantity in prepack`() {
        retailerUser.addPrePackToCart(prepack.token, quantity = 2L)

        transactor.callPrimary { session ->
            createCartItemIssuesForItems(session, suggestedQuantity = 0L)
        }

        transactor.callPrimary { session ->
            val dbCartItems = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)
            val representativeDbCartItem = dbCartItems.minBy { it.token }
            val representativeDbCartItemIssue = CartItemIssueQueries.getCartItemIssues(
                session = session,
                cartToken = retailerUser.cartToken,
                cartItemTokens = listOf(representativeDbCartItem.token),
            ).single()

            // Should succeed (not return null)
            val result = changeQuantityCartItemIssueResolver.tryResolvePrepack(
                session = session,
                dbCartItemIssue = representativeDbCartItemIssue,
                prepackToken = prepack.token,
                dbPrepackCartItems = dbCartItems,
            )
            assertThat(result).isNotNull()
            assertThat(result?.resolutionType).isEqualTo(ResolutionType.QUANTITY_UPDATED)
        }

        // Verify error log with metadata
        with(TestErrorAppender.takeLastMessagesContainingMetadataField("faire.cart_item_token").single()) {
            assertThat(message).contains("Zero quantity")
            assertThat(metadata).containsKeys("faire.cart_item_token", "faire.brand.token", "faire.product_token", "faire.quantity")
        }
    }

    @Test
    fun `logs an error for prices with zero cents in prepack`() {
        retailerUser.addPrePackToCart(prepack.token, quantity = 2L)

        val newOption = testSetupHelper.createProductOption(
            productToken = prepackProduct.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(styleGroupName = "size", styleName = "L"),
            ),
        )

        testSetupHelper.updateProductCollection(prepack.token) { event ->
            event.copy(
                prepackItems = event.prepackItems + ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = newOption.token,
                    productToken = prepackProduct.token,
                    quantity = 1L,
                ),
            )
        }

        transactor.callPrimary { session ->
            val dbProductOptionPrice = ProductOptionPriceQueries.getProductOptionPricesForCartItemIssuesValidation(
                session = session,
                productOptionTokens = listOf(newOption.token),
            ).values.flatten().single()

            dbProductOptionPrice.wholesalePriceCents = 0L
            session.update(dbProductOptionPrice)
        }

        transactor.callPrimary { session -> createCartItemIssuesForItems(session) }

        transactor.callPrimary { session ->
            val dbCartItems = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)
            val representativeDbCartItem = dbCartItems.minBy { it.token }
            val representativeDbCartItemIssue = CartItemIssueQueries.getCartItemIssues(
                session = session,
                cartToken = retailerUser.cartToken,
                cartItemTokens = listOf(representativeDbCartItem.token),
            ).single()

            val result = changeQuantityCartItemIssueResolver.tryResolvePrepack(
                session = session,
                dbCartItemIssue = representativeDbCartItemIssue,
                prepackToken = prepack.token,
                dbPrepackCartItems = dbCartItems,
            )
            assertThat(result).isNull()
        }

        assertThat(
            TestErrorAppender.takeLastMessageContaining("Zero wholesale price for cart item or product option"),
        ).isNotNull()

        val entry = TestErrorAppender.takeLastEntryContaining {
            it.message.contains("Unable to fetch prices for all product options in prepack ${prepack.token}")
        }!!
        assertThat(entry.metadata).containsKeys(
            LogMetadataKeys.CART_ITEM_TOKEN,
            LogMetadataKeys.BRAND_TOKEN,
            LogMetadataKeys.PRODUCT_TOKEN,
            LogMetadataKeys.PREPACK_TOKEN,
        )
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `skips prepack resolution when the representative item's brand cart is in another cart`() {
        retailerUser.addPrePackToCart(prepack.token, quantity = 2L)
        val otherRetailerUser = retailerUserTesterFactory.create()
        otherRetailerUser.addToCart(product, cases = 1L)

        val newOption = testSetupHelper.createProductOption(
            productToken = prepackProduct.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields(styleGroupName = "size", styleName = "L"),
            ),
        )
        testSetupHelper.updateProductCollection(prepack.token) { event ->
            event.copy(
                prepackItems = event.prepackItems + ProductCollectionEvent.Item(
                    token = Token.generate(),
                    productOptionToken = newOption.token,
                    productToken = prepackProduct.token,
                    quantity = 1L,
                ),
            )
        }

        transactor.callPrimary { session ->
            createCartItemIssuesForItems(session)

            val otherDbBrandCart = CartItemQueries.getAllCartItemsForCart(session, otherRetailerUser.cartToken)
                .single()
                .brandCart
            val representativeDbCartItem = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)
                .minBy { it.token }
            representativeDbCartItem.brandCartToken = otherDbBrandCart.token
            representativeDbCartItem.brandCart = otherDbBrandCart
            session.update(representativeDbCartItem)
        }

        transactor.callPrimary { session ->
            val dbCartItems = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)
            val representativeDbCartItemIssue = CartItemIssueQueries.getCartItemIssues(
                session = session,
                cartToken = retailerUser.cartToken,
                cartItemTokens = listOf(dbCartItems.minBy { it.token }.token),
            ).single()

            assertThat(
                changeQuantityCartItemIssueResolver.tryResolvePrepack(
                    session = session,
                    dbCartItemIssue = representativeDbCartItemIssue,
                    prepackToken = prepack.token,
                    dbPrepackCartItems = dbCartItems,
                ),
            ).isNull()
        }

        transactor.callPrimaryReadOnly { session ->
            assertThat(CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)).hasSize(2)
        }
        val entry = TestWarningAppender.takeLastEntryContaining {
            it.message.contains("Skipping prepack resolution because the cart item's brand cart is in another cart")
        }!!
        assertThat(entry.metadata).containsKeys(
            LogMetadataKeys.CART_ITEM_TOKEN,
            LogMetadataKeys.PREPACK_TOKEN,
            LogMetadataKeys.CART_TOKEN,
            LogMetadataKeys.BRAND_CART_TOKEN,
        )
    }

    private fun createCartItemIssuesForItems(session: WriteSession, suggestedQuantity: Long? = 5L) {
        val dbCartItems = CartItemQueries.getAllCartItemsForCart(session, retailerUser.cartToken)
        for (dbCartItem in dbCartItems) {
            val dbIssue = dbCartItemIssueFactory.create(
                session = session,
                staleEntityVersion = 0L,
                staleEntityToken = dbCartItem.productCollectionToken ?: dbCartItem.productOptionToken,
                dbCartItem = dbCartItem,
                issue = CartItemIssue(
                    reason = CartItemIssue.Reason.STALE_PRICE,
                    message = "description",
                    suggestedQuantity = suggestedQuantity,
                ),
                now = clock.currentDateTime(),
            )
            session.save(dbIssue)
        }
    }
}
