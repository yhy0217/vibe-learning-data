package com.faire.carts.issues.auto_resolution

import com.faire.api.isIllegalStateException
import com.faire.brands.BrandEvent
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.issues.CartItemIssueTranslationKeys
import com.faire.carts.metrics.AutoResolutionAppliedMetric
import com.faire.carts.metrics.AutoResolutionAppliedMetric.Path
import com.faire.carts.persistence.CartItemIssueId
import com.faire.carts.persistence.CartItemIssueQueries
import com.faire.carts.persistence.CartItemIssueResolutionQueries
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.persistence.DbCartItemIssueActionTable
import com.faire.carts.persistence.DbCartItemIssueResolution
import com.faire.carts.persistence.DbCartItemIssueResolutionTable
import com.faire.carts.producers.CartsPersistenceTestHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.STALE_PRICE
import com.faire.proto.data.CartItemIssue.Reason.TESTER_WITH_STALE_PRICE
import com.faire.proto.data.CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE
import com.faire.proto.data.CartItemIssue.Reason.TESTING_ONLY_ISSUE_TWO
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class AutoResolutionEngineTest {
    @MiskTestModule
    val module = TestCartsAppModule(bindRealCartItemIssueResolvers = false)

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var autoResolutionEngine: AutoResolutionEngine

    @Inject
    private lateinit var cartItemIssueResolver: TestCartItemIssueResolver

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cartsPersistenceTestHelper: CartsPersistenceTestHelper

    @Inject
    private lateinit var dbCartItemIssueResolutionFactory: DbCartItemIssueResolution.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product1: TestSetupProduct
    private lateinit var product2: TestSetupProduct

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product1 = productBuilderProvider.get().build(brand)
        product2 = productBuilderProvider.get().build(brand)
    }

    @Test
    @RunJobs
    fun `resolves issues for multiple cart items with different issue types`() {
        val productOption1 = product1.options.single()
        val productOption2 = product2.options.single()

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption1.token.id,
                    quantity = 6L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption2.token.id,
                    quantity = 12L,
                ),
            ),
        )

        val cart = retailerUser.getCart(brandTokens = listOf(brand.token))
        val cartItems = cart.brandCarts.single().cartItems.values.toList()
        val cartItemToken1 = cartItems.first { it.productToken == product1.token.id }.token!!.toToken<CART_ITEM>()
        val cartItemToken2 = cartItems.first { it.productToken == product2.token.id }.token!!.toToken<CART_ITEM>()

        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken1, TESTING_ONLY_ISSUE_ONE)
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken2, TESTING_ONLY_ISSUE_TWO)
        }

        val cartItemTokens = listOf(cartItemToken1, cartItemToken2)
        autoResolutionEngine.autoResolveCartItemIssues(cart.token!!.toToken(), brand.token, skipReasonsForNonPrepackItems = setOf())

        assertThatAutoResolutionApplied(Path.ASYNC, TESTING_ONLY_ISSUE_ONE).hasCountOf(1)
        assertThatAutoResolutionApplied(Path.ASYNC, TESTING_ONLY_ISSUE_TWO).hasCountOf(1)

        transactor.callPrimaryReadOnly { session ->
            val dbCartItem1 = CartItemQueries.findByToken(session, cartItemToken1)
            val dbCartItem2 = CartItemQueries.findByToken(session, cartItemToken2)

            assertThat(dbCartItem1.quantity).isEqualTo(0L)
            assertThat(dbCartItem2.quantity).isEqualTo(0L)

            val dbCartItemIssues = CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, cartItemTokens)
            assertThat(dbCartItemIssues).isEmpty()

            val cartItemIssueKeys = listOf(
                CartItemIssueId(cartItemToken1, TESTING_ONLY_ISSUE_ONE),
                CartItemIssueId(cartItemToken2, TESTING_ONLY_ISSUE_TWO),
            )
            val dbCartItemIssueActions = session.createYawnCriteria(DbCartItemIssueActionTable) { cartItemIssueActions ->
                addIn(cartItemIssueActions.cid.cartItemIssuePk, cartItemIssueKeys)
            }.list()
            assertThat(dbCartItemIssueActions).isEmpty()

            val dbAutoResolutionRecord1 = CartItemIssueResolutionQueries
                .findByCartItemTokenAndOriginalIssueReason(session, cartItemToken1, TESTING_ONLY_ISSUE_ONE)
            with(dbAutoResolutionRecord1!!) {
                assertThat(type).isEqualTo(ResolutionType.TEST_ONLY)
                assertThat(stringKey).isEqualTo(CartItemIssueTranslationKeys.getTranslationKey(TESTING_ONLY_ISSUE_ONE))
                assertThat(isReadyForCleanUp).isFalse()
                assertThat(metadata).isEqualTo(CartItemIssueMetadata(originalQuantity = 6))
                assertThat(createdAt).isEqualTo(clock.currentDateTime())
                assertThat(updatedAt).isEqualTo(clock.currentDateTime())
            }

            val dbAutoResolutionRecord2 = CartItemIssueResolutionQueries
                .findByCartItemTokenAndOriginalIssueReason(session, cartItemToken2, TESTING_ONLY_ISSUE_TWO)
            with(dbAutoResolutionRecord2!!) {
                assertThat(type).isEqualTo(ResolutionType.TEST_ONLY)
                assertThat(stringKey).isEqualTo(CartItemIssueTranslationKeys.getTranslationKey(TESTING_ONLY_ISSUE_TWO))
                assertThat(isReadyForCleanUp).isFalse()
                assertThat(metadata).isEqualTo(CartItemIssueMetadata(originalQuantity = 12))
                assertThat(createdAt).isEqualTo(clock.currentDateTime())
                assertThat(updatedAt).isEqualTo(clock.currentDateTime())
            }
        }
    }

    @Test
    @RunJobs
    fun `resolves issues for multiple prepack cart items`() {
        val prepackTokens = (1..2).map {
            val prepackProduct = productBuilderProvider.get()
                .addProductOptionVariant("size", "S")
                .addProductOptionVariant("size", "M")
                .build(brand)
            prePackTestUtils.makePrePackFrom2OptionProduct(
                product = prepackProduct.productEvent,
                productOption1 = prepackProduct.options[0],
                productOption2 = prepackProduct.options[1],
            ).token
        }
        for (prepackToken in prepackTokens) {
            retailerUser.addPrePackToCart(prepackToken, quantity = 6L)
        }

        val cart = retailerUser.getCart(brandTokens = listOf(brand.token))
        val cartItemTokens = cart.getAllCartItems().mapToSet { it.token!!.toToken<CART_ITEM>() }
        transactor.callPrimary { session ->
            val allDbCartItems = CartItemQueries.getItemsByProductCollectionTokens(
                session = session,
                cartToken = cart.token!!.toToken(),
                productCollectionTokens = prepackTokens.toSet(),
            ).values.flatten()

            for (cartItem in allDbCartItems) {
                cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItem.token, TESTING_ONLY_ISSUE_ONE)
            }
        }

        autoResolutionEngine.autoResolveCartItemIssues(cart.token!!.toToken(), brand.token, skipReasonsForNonPrepackItems = setOf())

        assertThatAutoResolutionApplied(Path.ASYNC, TESTING_ONLY_ISSUE_ONE).hasCountOf(prepackTokens.size)

        val resolvedCart = retailerUser.getCart(brandTokens = listOf(brand.token))
        assertThat(resolvedCart.getAllCartItems()).isEmpty()

        // Directly checking the database to verify that the "hidden" cart items were removed and their issues deleted
        transactor.callPrimaryReadOnly { session ->
            val dbCartItemsByPrepackToken = CartItemQueries.getItemsByProductCollectionTokens(
                session = session,
                cartToken = resolvedCart.token!!.toToken(),
                productCollectionTokens = prepackTokens.toSet(),
            )
            assertThat(dbCartItemsByPrepackToken).containsKeys(*prepackTokens.toTypedArray())

            val allDbCartItems = dbCartItemsByPrepackToken.values.flatten()
            assertThat(allDbCartItems.mapToSet { it.quantity }).containsExactly(0L)

            assertThat(
                CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, allDbCartItems.mapToSet { it.token }),
            ).isEmpty()

            val cartItemIssueKeys = allDbCartItems.map { CartItemIssueId(it.token, TESTING_ONLY_ISSUE_ONE) }
            val dbCartItemIssueActions = session.createYawnCriteria(DbCartItemIssueActionTable) { cartItemIssueActions ->
                addIn(cartItemIssueActions.cid.cartItemIssuePk, cartItemIssueKeys)
            }.list()
            assertThat(dbCartItemIssueActions).isEmpty()

            for (cartItemToken in cartItemTokens) {
                val dbAutoResolutionRecord = CartItemIssueResolutionQueries
                    .findByCartItemTokenAndOriginalIssueReason(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
                with(dbAutoResolutionRecord!!) {
                    assertThat(type).isEqualTo(ResolutionType.TEST_ONLY)
                    assertThat(stringKey)
                        .isEqualTo(CartItemIssueTranslationKeys.getTranslationKey(TESTING_ONLY_ISSUE_ONE))
                    assertThat(isReadyForCleanUp).isFalse()
                    assertThat(metadata).isEqualTo(CartItemIssueMetadata(originalQuantity = 24)) // 6 * 2 of each option
                    assertThat(createdAt).isEqualTo(clock.currentDateTime())
                    assertThat(updatedAt).isEqualTo(clock.currentDateTime())
                }
            }
        }
    }

    @Test
    fun `resolutions from a rolled back transaction are not counted`() {
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product1.options.single().token.id,
                    quantity = 6L,
                ),
            ),
        )
        val cart = retailerUser.getCart(brandTokens = listOf(brand.token))
        val cartItemToken = cart.getSingleCartItem().token!!.toToken<CART_ITEM>()
        val cartItemsData = listOf(
            AutoResolutionEngine.CartItemDataForAutoResolution(
                token = cartItemToken,
                productCollectionToken = null,
                brandCartToken = cart.brandCarts.single().token!!.toToken(),
            ),
        )
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
        }

        assertThatThrownBy {
            transactor.callPrimary<Unit> { session ->
                autoResolutionEngine.autoResolveCartItemIssuesWithCartItemsData(
                    session = session,
                    cartToken = cart.token!!.toToken(),
                    cartItemsData = cartItemsData,
                    path = Path.SYNC,
                    skipReasonsForNonPrepackItems = setOf(),
                )
                assertThat(CartItemQueries.findByToken(session, cartItemToken).quantity).isEqualTo(0L)
                throw IllegalStateException()
            }
        }.isIllegalStateException()

        assertThatAutoResolutionApplied(Path.SYNC, TESTING_ONLY_ISSUE_ONE).recordedNoMetrics()
    }

    @Test
    @RunJobs
    fun `handles cart items with no issues gracefully`() {
        val productOption = product1.options.single()

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 6L,
                ),
            ),
        )

        val cart = retailerUser.getCart(brandTokens = listOf(brand.token))
        val cartItem = cart.getSingleCartItem()
        val cartItemToken = cartItem.token!!.toToken<CART_ITEM>()

        transactor.callPrimaryReadOnly { session ->
            val issues = CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, listOf(cartItemToken))
            assertThat(issues).isEmpty()
        }

        autoResolutionEngine.autoResolveCartItemIssues(cart.token!!.toToken(), brand.token, skipReasonsForNonPrepackItems = setOf())

        transactor.callPrimaryReadOnly { session ->
            val dbCartItem = CartItemQueries.findByToken(session, cartItemToken)
            assertThat(dbCartItem.quantity).isEqualTo(6) // Should remain unchanged
        }
    }

    @Test
    @RunJobs
    fun `can partially resolve a batch of issues`() {
        val productOption1 = product1.options.single()
        val productOption2 = product2.options.single()

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption1.token.id,
                    quantity = 6L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption2.token.id,
                    quantity = 12L,
                ),
            ),
        )

        val cart = retailerUser.getCart(brandTokens = listOf(brand.token))
        val cartItems = cart.brandCarts.single().cartItems.values.toList()
        val cartItemToken1 = cartItems.first { it.productToken == product1.token.id }.token!!.toToken<CART_ITEM>()
        val cartItemToken2 = cartItems.first { it.productToken == product2.token.id }.token!!.toToken<CART_ITEM>()
        val cartItemTokens = listOf(cartItemToken1, cartItemToken2)

        transactor.callPrimary { session ->
            for (cartItemToken in cartItemTokens) {
                cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
            }
        }

        cartItemIssueResolver.failOnToken(cartItemToken1)
        autoResolutionEngine.autoResolveCartItemIssues(cart.token!!.toToken(), brand.token, skipReasonsForNonPrepackItems = setOf())

        assertThatAutoResolutionApplied(Path.ASYNC, TESTING_ONLY_ISSUE_ONE).hasCountOf(1)

        transactor.callPrimaryReadOnly { session ->
            val dbCartItem1 = CartItemQueries.findByToken(session, cartItemToken1)
            val dbCartItem2 = CartItemQueries.findByToken(session, cartItemToken2)

            assertThat(dbCartItem1.quantity).isEqualTo(6) // Not resolved
            assertThat(dbCartItem2.quantity).isEqualTo(0L)

            val dbCartItemIssues = CartItemIssueQueries.getCartItemIssuesByCartItemTokens(session, cartItemTokens)
            assertThat(dbCartItemIssues.values.flatten().single().cartItem.token).isEqualTo(cartItemToken1)

            val dbAutoResolutionRecord1 = CartItemIssueResolutionQueries
                .findByCartItemTokenAndOriginalIssueReason(session, cartItemToken2, TESTING_ONLY_ISSUE_ONE)
            assertThat(dbAutoResolutionRecord1).isNotNull()
            val dbAutoResolutionRecord2 = CartItemIssueResolutionQueries
                .findByCartItemTokenAndOriginalIssueReason(session, cartItemToken1, TESTING_ONLY_ISSUE_ONE)
            assertThat(dbAutoResolutionRecord2).isNull()
        }

        assertThat(
            TestErrorAppender.takeLastMessageContaining("Failed to resolve some issues for cart item $cartItemToken1"),
        ).isNotNull()
    }

    @Test
    @RunJobs
    fun `can partially resolve a cart item`() {
        val productOption = product1.options.single()

        retailerUser.addToCart(product = product1.productEvent, productOption = productOption, quantity = 6L)

        val cart = retailerUser.getCart(brandTokens = listOf(brand.token))
        val cartItem = cart.getSingleCartItem()

        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItem.token!!.toToken(), TESTING_ONLY_ISSUE_ONE)
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItem.token!!.toToken(), TESTING_ONLY_ISSUE_TWO)
        }

        cartItemIssueResolver.setReasonToFailOn(TESTING_ONLY_ISSUE_ONE)
        cartItemIssueResolver.setQuantityForUpdate(6L)

        // issues are auto resolved on cart fetch
        autoResolutionEngine.autoResolveCartItemIssues(cart.token!!.toToken(), brand.token, skipReasonsForNonPrepackItems = setOf())

        assertThat(
            TestErrorAppender.takeLastMessageContaining("Failed to resolve some issues for cart item ${cartItem.token}"),
        ).isNotNull()
    }

    @Test
    @RunJobs
    fun `will skip resolving a cart item issue for the prepack if any of the items cannot be updated`() {
        settingsMutator.writeSingleValue(SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211, false)
        val prepackProduct = productBuilderProvider.get()
            .addProductOptionVariant("size", "S")
            .addProductOptionVariant("size", "M")
            .build(brand)
        val prepackToken = prePackTestUtils.makePrePackFrom2OptionProduct(
            product = prepackProduct.productEvent,
            productOption1 = prepackProduct.options[0],
            productOption2 = prepackProduct.options[1],
        ).token

        retailerUser.addPrePackToCart(prepackToken, quantity = 6L)
        val cartToken = retailerUser.getCart(brandTokens = listOf(brand.token)).token!!.toToken<CART>()

        val reasons = listOf(TESTING_ONLY_ISSUE_ONE, TESTING_ONLY_ISSUE_TWO)
        transactor.callPrimary { session ->
            val dbCartItemsByPrepackToken = CartItemQueries.getItemsByProductCollectionTokens(
                session = session,
                cartToken = cartToken,
                productCollectionTokens = setOf(prepackToken),
            )
            val allDbCartItems = dbCartItemsByPrepackToken.values.flatten()
            assertThat(allDbCartItems).hasSize(2)
            assertThat(allDbCartItems.mapToSet { it.quantity }).containsExactly(12L)

            allDbCartItems.flatMap { dbCartItem ->
                reasons.map { reason -> cartsPersistenceTestHelper.createDbCartItemIssue(session, dbCartItem.token, reason) }
            }
        }

        cartItemIssueResolver.setReasonToFailOn(TESTING_ONLY_ISSUE_ONE)
        cartItemIssueResolver.setQuantityForUpdate(24L)

        // issues are auto resolved on cart fetch
        val cart = retailerUser.getCart(brandTokens = listOf(brand.token))
        assertThat(cart.getSingleCartItem().quantity).isEqualTo(12L)

        assertThat(
            TestErrorAppender.takeLastMessageContaining(
                "Failed to resolve some issues for cart items in prepack $prepackToken",
            ),
        ).isNotNull()
    }

    @Test
    @RunJobs
    fun `tester removed resolution supersedes pre-existing tester price changed resolution record`() {
        val productOption = product1.options.single()

        retailerUser.addToCart(product = product1.productEvent, productOption = productOption, quantity = 6L)

        val cart = retailerUser.getCart(brandTokens = listOf(brand.token))
        val cartItem = cart.getSingleCartItem()
        val cartItemToken = cartItem.token!!.toToken<CART_ITEM>()
        val brandCartToken = cart.brandCarts.single().token!!.toToken<BRAND_CART>()

        // Simulate a pre-existing TESTER_WITH_STALE_PRICE resolution record from a previous auto-resolution run
        transactor.callPrimary { session ->
            dbCartItemIssueResolutionFactory.create(
                session = session,
                brandCartToken = brandCartToken,
                cartItemToken = cartItemToken,
                originalIssueReason = TESTER_WITH_STALE_PRICE,
                type = ResolutionType.PRICE_UPDATED,
                stringKey = "",
                metadata = CartItemIssueMetadata(originalTesterPrice = null),
            )
        }

        // Now create a new issue and resolve it with TESTER_REMOVED
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
        }
        cartItemIssueResolver.setResolutionType(ResolutionType.TESTER_REMOVED)

        autoResolutionEngine.autoResolveCartItemIssues(cart.token!!.toToken(), brand.token, skipReasonsForNonPrepackItems = setOf())

        transactor.callPrimaryReadOnly { session ->
            // The pre-existing TESTER_WITH_STALE_PRICE record should be marked for cleanup
            val allResolutions = session.createYawnCriteria(DbCartItemIssueResolutionTable) { resolutions ->
                addEq(resolutions.cartItemToken, cartItemToken)
                addEq(resolutions.originalIssueReason, TESTER_WITH_STALE_PRICE)
            }.list()
            assertThat(allResolutions).hasSize(1)
            assertThat(allResolutions.single().isReadyForCleanUp).isTrue()

            // The new TESTER_REMOVED record should exist and NOT be ready for cleanup
            with(
                CartItemIssueResolutionQueries
                    .findByCartItemTokenAndOriginalIssueReason(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)!!,
            ) {
                assertThat(type).isEqualTo(ResolutionType.TESTER_REMOVED)
                assertThat(isReadyForCleanUp).isFalse()
            }
        }
    }

    @Test
    @RunJobs
    fun `item removed resolution supersedes all pre-existing resolution records`() {
        val productOption = product1.options.single()

        retailerUser.addToCart(product = product1.productEvent, productOption = productOption, quantity = 6L)

        val cart = retailerUser.getCart(brandTokens = listOf(brand.token))
        val cartItem = cart.getSingleCartItem()
        val cartItemToken = cartItem.token!!.toToken<CART_ITEM>()
        val brandCartToken = cart.brandCarts.single().token!!.toToken<BRAND_CART>()

        // Simulate pre-existing resolution records from previous auto-resolution runs
        transactor.callPrimary { session ->
            dbCartItemIssueResolutionFactory.create(
                session = session,
                brandCartToken = brandCartToken,
                cartItemToken = cartItemToken,
                originalIssueReason = TESTER_WITH_STALE_PRICE,
                type = ResolutionType.PRICE_UPDATED,
                stringKey = "",
            )
            dbCartItemIssueResolutionFactory.create(
                session = session,
                brandCartToken = brandCartToken,
                cartItemToken = cartItemToken,
                originalIssueReason = STALE_PRICE,
                type = ResolutionType.PRICE_UPDATED,
                stringKey = "",
            )
        }

        // Now create a new issue and resolve it with ITEM_REMOVED
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
        }
        cartItemIssueResolver.setResolutionType(ResolutionType.ITEM_REMOVED)

        autoResolutionEngine.autoResolveCartItemIssues(cart.token!!.toToken(), brand.token, skipReasonsForNonPrepackItems = setOf())

        transactor.callPrimaryReadOnly { session ->
            // All pre-existing records should be marked for cleanup
            val allResolutions = session.createYawnCriteria(DbCartItemIssueResolutionTable) { resolutions ->
                addEq(resolutions.cartItemToken, cartItemToken)
            }.list()

            val supersededRecords = allResolutions.filter { it.originalIssueReason != TESTING_ONLY_ISSUE_ONE }
            assertThat(supersededRecords).hasSize(2)
            assertThat(supersededRecords).allMatch { it.isReadyForCleanUp }

            // The new ITEM_REMOVED record should exist and NOT be ready for cleanup
            with(allResolutions.single { it.originalIssueReason == TESTING_ONLY_ISSUE_ONE }) {
                assertThat(type).isEqualTo(ResolutionType.ITEM_REMOVED)
                assertThat(isReadyForCleanUp).isFalse()
            }
        }
    }

    private fun assertThatAutoResolutionApplied(
        path: Path,
        reason: CartItemIssue.Reason,
    ): MetricAssert.CounterAssert<AutoResolutionAppliedMetric, Long> =
        MetricAssert.assertThatMetric(AutoResolutionAppliedMetric)
            .withLabels(
                AutoResolutionAppliedMetric.Labels.PATH withValue path,
                AutoResolutionAppliedMetric.Labels.REASON withValue reason,
            )
}
