@file:Suppress("MustHaveTypedSessionWithDbEntity")

package com.faire.carts.issues.auto_resolution

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbCartItemIssueResolution
import com.faire.carts.persistence.DbCartItemIssueResolutionTable
import com.faire.carts.producers.CartsPersistenceTestHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.INSUFFICIENT_STOCK
import com.faire.proto.data.CartItemIssue.Reason.STALE_PRICE
import com.faire.proto.data.CartItemIssue.Reason.TESTER_WITH_STALE_PRICE
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class MarkStaleCartItemResolutionAsDeletableJobHandlerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var cartsPersistenceTestHelper: CartsPersistenceTestHelper

    @Inject
    private lateinit var handler: MarkStaleCartItemResolutionAsDeletableJobHandler

    private lateinit var retailer: RetailerUserTester
    private lateinit var cartItemToken: Token<CART_ITEM>
    private lateinit var brandCartToken: Token<BRAND_CART>

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)
        val cart = retailer.addToCart(product, productOption, 10L)
        val cartItem = cart.brandCarts.single().cartItems.values.single()

        cartItemToken = cartItem.token!!.toToken()
        brandCartToken = cart.brandCarts.single().token!!.toToken()
    }

    @Test
    fun `marks only the resolution record matching the given reason for cleanup`() {
        createResolutionRecord(INSUFFICIENT_STOCK)
        createResolutionRecord(STALE_PRICE)

        handler.handle(
            MarkStaleCartItemResolutionAsDeletableJob(
                cartItemToken = cartItemToken,
                reason = INSUFFICIENT_STOCK,
            ),
        )

        val byReason = findAllResolutionsForCartItem().associateBy { it.originalIssueReason }
        assertThat(byReason).hasSize(2)
        assertThat(byReason.getValue(INSUFFICIENT_STOCK).isReadyForCleanUp).isTrue()
        assertThat(byReason.getValue(STALE_PRICE).isReadyForCleanUp).isFalse()
    }

    @Test
    fun `no-op when no matching record exists`() {
        createResolutionRecord(STALE_PRICE)

        handler.handle(
            MarkStaleCartItemResolutionAsDeletableJob(
                cartItemToken = cartItemToken,
                reason = TESTER_WITH_STALE_PRICE,
            ),
        )

        val resolutions = findAllResolutionsForCartItem()
        assertThat(resolutions).hasSize(1)
        assertThat(resolutions.single().originalIssueReason).isEqualTo(STALE_PRICE)
        assertThat(resolutions.single().isReadyForCleanUp).isFalse()
    }

    /**
     * Returns all resolutions for the cart item **including ones flagged as ready for cleanup**.
     * `CartItemIssueResolutionQueries.findAllByCartItemToken` filters on `isReadyForCleanUp=false`,
     * which would hide the exact records this test is asserting on.
     */
    private fun findAllResolutionsForCartItem(): List<DbCartItemIssueResolution> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCartItemIssueResolutionTable) { resolution ->
                addEq(resolution.cartItemToken, cartItemToken)
            }.list()
        }
    }

    private fun createResolutionRecord(reason: CartItemIssue.Reason) {
        cartsPersistenceTestHelper.createDbCartItemIssueResolution(
            brandCartToken = brandCartToken,
            cartItemToken = cartItemToken,
            reason = reason,
            type = ResolutionType.QUANTITY_UPDATED,
        )
    }
}
