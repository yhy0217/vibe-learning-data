package com.faire.carts.validators

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.CartItemIssueQueries
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.CartItemIssue
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Drives the real inventory-change -> job -> event -> issue-persistence pipeline (no direct data
 * loader/handler calls), so it exercises the availability-aware data loader and the job handler's
 * open-sizing-aware scoping fix together.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class OpenSizingMOQSiblingOutOfStockTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        jobPublisher.runJobs(true)
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
    }

    @Test
    fun `sibling going out of stock flags the remaining item as below the open-sizing MOQ`() {
        val product = productBuilderProvider.get()
            .setPerStyleMinOrderQuantity(2L)
            .setUnitMultiplier(1L)
            .addProductOptionVariant("size", "7")
            .addProductOptionVariant("size", "8")
            .build(brand)

        retailerUser.updateCart(
            product.options.map { option ->
                UpdateCartRequestV2.CartItemForUpdate(productOptionToken = option.token.id, quantity = 1L)
            },
        )
        val survivingCartItemToken = cartItemTokenForProductOption(product.options[1].token)

        // Drives, end to end: AvailableInventoryChangeEvent -> AvailableInventoryChangeEventConsumer ->
        // CartsCartItemIssueEventListener -> IdentifyStaleCartItemsJob -> CartsIdentifyStaleCartItemsJobHandler
        // (open-sizing-aware scoping) -> RecalculateCartItemIssuesEvent per sibling ->
        // RecalculateCartItemIssuesEventBatchConsumer -> CartsCartItemIssuesService -> persisted CartItemIssue.
        testSetupHelper.setProductOptionAvailableQuantity(product.options[0], InventoryQuantity.fromNullableLong(0L))

        val survivingIssues = transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssues(
                session = session,
                cartToken = retailerUser.cartToken,
                cartItemTokens = listOf(survivingCartItemToken),
            )
        }

        assertThat(survivingIssues.map { it.reason }).contains(CartItemIssue.Reason.INVALID_MOQ_OPEN_SIZING)
    }

    private fun cartItemTokenForProductOption(productOptionToken: Token<PRODUCT_OPTION>): Token<CART_ITEM> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.productOptionToken, productOptionToken)
                addEq(cartItems.cartToken, retailerUser.cartToken)
                project(cartItems.token)
            }.uniqueResult()!!
        }
    }
}
