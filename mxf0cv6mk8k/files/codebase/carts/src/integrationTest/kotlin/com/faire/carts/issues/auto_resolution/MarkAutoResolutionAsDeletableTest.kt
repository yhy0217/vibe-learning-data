package com.faire.carts.issues.auto_resolution

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbCartItemIssueResolutionTable
import com.faire.carts.producers.CartsPersistenceTestHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class MarkAutoResolutionAsDeletableTest {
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
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var cartItemIssueResolver: TestCartItemIssueResolver

    @Inject
    private lateinit var cartsPersistenceTestHelper: CartsPersistenceTestHelper

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct
    private lateinit var cartItemToken: Token<CART_ITEM>

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = productBuilderProvider.get().build(brand)

        // Add item to cart
        cartItemToken = retailerUser
            .addToCart(product = product.productEvent, productOption = product.options.single(), quantity = 6L)
            .brandCarts.single().cartItems.values.single().token!!.toToken()
        cartItemIssueResolver.setQuantityForUpdate(12)
    }

    @Test
    @RunJobs
    fun `auto resolution record marked as ready for cleanup when cart item is removed from cart`() {
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        assertIsReadyForCleanUp(cartItemToken, expected = false)

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    token = cartItemToken.id,
                    quantity = 0L,
                ),
            ),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<MarkAutoResolutionAsDeletableJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().cartItemToken).isEqualTo(cartItemToken)

        assertIsReadyForCleanUp(cartItemToken, expected = true)
    }

    @Test
    @RunJobs
    fun `no job published when quantity changed but not to zero`() {
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    token = cartItemToken.id,
                    quantity = 24L,
                ),
            ),
        )

        assertThat(jobPublisher.publishedJobs<MarkAutoResolutionAsDeletableJob>()).isEmpty()
    }

    @Test
    @RunJobs
    fun `auto resolution records are marked as ready for cleanup when cart items are checked out`() {
        val otherBrand = testSetupHelper.createBrand()
        val otherProduct = productBuilderProvider.get().build(otherBrand)

        // Add item to cart
        val otherCartItemToken = retailerUser
            .addToCart(product = otherProduct.productEvent, productOption = otherProduct.options.single(), quantity = 6L)
            .brandCarts.single().cartItems.values.single().token!!.toToken<CART_ITEM>()

        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
            cartsPersistenceTestHelper.createDbCartItemIssue(session, otherCartItemToken, TESTING_ONLY_ISSUE_ONE)
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())
        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, otherBrand.token, skipReasonsForNonPrepackItems = setOf())

        assertIsReadyForCleanUp(cartItemToken, expected = false)
        assertIsReadyForCleanUp(otherCartItemToken, expected = false)

        retailerUser.checkoutCart(listOf(brand.token, otherBrand.token))

        val publishedJobs = jobPublisher.takePublishedJobs<MarkAutoResolutionAsDeletableJob>()
        assertThat(publishedJobs).hasSize(2)
        assertThat(publishedJobs.map { it.cartItemToken }).containsExactlyInAnyOrder(cartItemToken, otherCartItemToken)

        assertIsReadyForCleanUp(cartItemToken, expected = true)
        assertIsReadyForCleanUp(otherCartItemToken, expected = true)
    }

    @Test
    @RunJobs
    fun `auto resolution records are marked as ready for cleanup when item is re-added to cart`() {
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
        }

        cartItemIssueResolver.setQuantityForUpdate(0L) // trigger removal
        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        assertIsReadyForCleanUp(cartItemToken, expected = false)

        retailerUser.addToCart(product)

        assertIsReadyForCleanUp(cartItemToken, expected = true)
    }

    @Test
    @RunJobs
    fun `auto resolution records are marked as ready for cleanup when item changes quantity such as to match original data`() {
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        assertIsReadyForCleanUp(cartItemToken, expected = false)

        cartItemIssueResolver.setQuantityForUpdate(6)

        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        assertIsReadyForCleanUp(cartItemToken, expected = true)
    }

    @Test
    @RunJobs
    fun `auto resolution records are marked as ready for cleanup when brand carts are deleted via bulk deletion api`() {
        // Add another item to cart
        val newProduct = productBuilderProvider.get().build(brand)
        retailerUser.addToCart(newProduct)

        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        assertIsReadyForCleanUp(cartItemToken, expected = false)

        retailerUser.removeBrandsFromCart(listOf(brand.token))

        assertIsReadyForCleanUp(cartItemToken, expected = true)
    }

    @Test
    @RunJobs
    fun `auto resolution records are marked as ready for cleanup when brand carts are deleted by removing the final item`() {
        // Add another item to cart
        val newProduct = productBuilderProvider.get().build(brand)
        val newCartItemToken = retailerUser
            .addToCart(newProduct)
            .brandCarts.single().cartItems.values.single { it.productToken == newProduct.token.id }.token!!.toToken<CART_ITEM>()

        cartItemIssueResolver.setQuantityForUpdate(0L)

        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        assertIsReadyForCleanUp(cartItemToken, expected = false)

        with(retailerUser.getCart().brandCarts.single()) {
            assertThat(cartItems).doesNotContainKey(cartItemToken.id) // the test issue is not eligible to appear in removedCartItems
            assertThat(cartItems).containsKey(newCartItemToken.id)
        }

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    token = newCartItemToken.id,
                    quantity = 0L,
                ),
            ),
        )

        assertIsReadyForCleanUp(cartItemToken, expected = true)
    }

    @Test
    @RunJobs
    fun `multiple resolutions can be marked as ready for cleanup for same cart item and issue reason`() {
        // Create an issue and auto-resolve it (creates first resolution)
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
        }
        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        // Verify first resolution exists and is not ready for cleanup
        assertIsReadyForCleanUp(cartItemToken, expected = false)

        // Remove cart item (quantity = 0), which marks the first resolution as ready for cleanup
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    token = cartItemToken.id,
                    quantity = 0L,
                ),
            ),
        )

        // Verify first resolution is now marked as ready for cleanup
        transactor.callPrimaryReadOnly { session ->
            val firstResolution = session.createYawnCriteria(DbCartItemIssueResolutionTable) { resolution ->
                addEq(resolution.cartItemToken, cartItemToken)
                addEq(resolution.originalIssueReason, TESTING_ONLY_ISSUE_ONE)
                addEq(resolution.isReadyForCleanUp, true)
            }.uniqueResult()
            assertThat(firstResolution).isNotNull()
        }

        // Re-add the cart item with same issue
        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    token = cartItemToken.id,
                    quantity = 6L,
                ),
            ),
        )
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
        }

        // Auto-resolve creates a second resolution for the same cart item + issue reason
        // (first one has isReadyForCleanUp = true, so query doesn't find it)
        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        // Verify we now have 2 resolutions: one ready for cleanup, one active
        transactor.callPrimaryReadOnly { session ->
            val allResolutionsForCartItem = session.createYawnCriteria(DbCartItemIssueResolutionTable) { resolution ->
                addEq(resolution.cartItemToken, cartItemToken)
                addEq(resolution.originalIssueReason, TESTING_ONLY_ISSUE_ONE)
            }.list()
            assertThat(allResolutionsForCartItem).hasSize(2)
            assertThat(allResolutionsForCartItem.count { it.isReadyForCleanUp }).isEqualTo(1)
        }

        // Now resolve the issue again by matching original data, which should mark
        // the second resolution as ready for cleanup
        cartItemIssueResolver.setQuantityForUpdate(6L)
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemToken, TESTING_ONLY_ISSUE_ONE)
        }
        autoResolutionEngine.autoResolveCartItemIssues(retailerUser.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())

        // Verify both resolutions are now marked as ready for cleanup
        transactor.callPrimaryReadOnly { session ->
            val allReadyForCleanup = session.createYawnCriteria(DbCartItemIssueResolutionTable) { resolution ->
                addEq(resolution.cartItemToken, cartItemToken)
                addEq(resolution.originalIssueReason, TESTING_ONLY_ISSUE_ONE)
                addEq(resolution.isReadyForCleanUp, true)
            }.list()
            assertThat(allReadyForCleanup).hasSize(2)
        }
    }

    private fun assertIsReadyForCleanUp(cartItemToken: Token<CART_ITEM>, expected: Boolean) {
        transactor.callPrimaryReadOnly { session ->
            val dbAutoResolution = session.createYawnCriteria(DbCartItemIssueResolutionTable) { resolution ->
                addEq(resolution.cartItemToken, cartItemToken)
            }.uniqueResult()
            assertThat(dbAutoResolution!!.isReadyForCleanUp).isEqualTo(expected)
        }
    }
}
