package com.faire.carts.persistence

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.issues.auto_resolution.CartItemIssueMetadata
import com.faire.carts.issues.auto_resolution.ResolutionType
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.CartItemIssue
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class DbCartItemIssueResolutionFactoryTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    @RunJobs
    fun `can create and persist cart item issue resolution`() {
        val retailerUser = retailerUserTesterFactory.create()

        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        val cartResponse = retailerUser.addToCart(product, productOption, 10L)
        val cartItem = cartResponse.brandCarts.first().cartItems.values.first()
        val cartItemToken = cartItem.token!!.toToken<TokenType.CART_ITEM>()

        val metadata = CartItemIssueMetadata(
            originalPrice = moneyOf(1000_00, "USD"),
        )

        transactor.callPrimary { session ->
            val dbCartItem = CartItemQueries.findByToken(session, cartItemToken)
            DbCartItemIssueResolution.Factory().create(
                session = session,
                brandCartToken = dbCartItem.brandCartToken,
                cartItemToken = dbCartItem.token,
                originalIssueReason = CartItemIssue.Reason.STALE_PRICE,
                type = ResolutionType.PRICE_UPDATED,
                stringKey = "cart.issue.price_updated_test",
                metadata = metadata,
            )

            session.flush()
        }

        transactor.callPrimaryReadOnly { session ->
            val resolution = session.createYawnCriteria(DbCartItemIssueResolutionTable) { cartItemIssueResolution ->
                addEq(cartItemIssueResolution.cartItemToken, cartItemToken)
            }.uniqueResult()

            assertThat(resolution!!.cartItemToken).isEqualTo(cartItemToken)
            assertThat(resolution.originalIssueReason).isEqualTo(CartItemIssue.Reason.STALE_PRICE)
            assertThat(resolution.type).isEqualTo(ResolutionType.PRICE_UPDATED)
            assertThat(resolution.stringKey).isEqualTo("cart.issue.price_updated_test")
            assertThat(resolution.metadata).isEqualTo(metadata)
            assertThat(resolution.isReadyForCleanUp).isFalse()
            assertThat(resolution.createdAt).isNotNull()
            assertThat(resolution.updatedAt).isNotNull()
            assertThat(resolution.version).isEqualTo(0L)
        }
    }
}
