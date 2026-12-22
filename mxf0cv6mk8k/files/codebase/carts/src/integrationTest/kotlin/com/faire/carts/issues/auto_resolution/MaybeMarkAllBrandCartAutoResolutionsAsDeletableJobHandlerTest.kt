package com.faire.carts.issues.auto_resolution

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.persistence.DbCartItemIssueResolutionTable
import com.faire.carts.producers.CartsPersistenceTestHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.proto.data.CartItemIssue.Reason.TESTING_ONLY_ISSUE_ONE
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class MaybeMarkAllBrandCartAutoResolutionsAsDeletableJobHandlerTest {
    @MiskTestModule
    private val module = TestCartsAppModule(bindRealCartItemIssueResolvers = false)

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var autoResolutionEngine: AutoResolutionEngine

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var cartItemIssueResolver: TestCartItemIssueResolver

    @Inject
    private lateinit var cartsPersistenceTestHelper: CartsPersistenceTestHelper

    @Inject
    private lateinit var jobHandler: MaybeMarkAllBrandCartAutoResolutionsAsDeletableJobHandler

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var brandCartToken: Token<BRAND_CART>
    private lateinit var cartItemTokens: List<Token<CART_ITEM>>

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand)

        val cart = retailer.addToCart(product1, product2)
        brandCartToken = cart.brandCarts.single().token!!.toToken()
        cartItemTokens = cart.getAllCartItems().mapNotNull { it.token?.toToken() }
    }

    @Test
    fun `can mark all auto resolutions as deletable when entire brand cart is deleted`() {
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemTokens.first(), TESTING_ONLY_ISSUE_ONE)
        }

        autoResolutionEngine.autoResolveCartItemIssues(retailer.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())
        assertThat(isReadyForCleanUp(cartItemTokens.first())).isFalse()

        retailer.updateCart(cartItemTokens.map { CartItemForUpdate(token = it.id, quantity = 0L) })

        assertThat(jobHandler.handle(MaybeMarkAllBrandCartAutoResolutionsAsDeletableJob(brandCartToken)).state).isEqualTo(RunState.DONE)

        assertThat(isReadyForCleanUp(cartItemTokens.first())).isTrue()
    }

    @Test
    fun `will not mark all auto resolutions as deletable when entire brand cart is not deleted`() {
        transactor.callPrimary { session ->
            cartsPersistenceTestHelper.createDbCartItemIssue(session, cartItemTokens.first(), TESTING_ONLY_ISSUE_ONE)
        }

        cartItemIssueResolver.setQuantityForUpdate(12L)

        autoResolutionEngine.autoResolveCartItemIssues(retailer.cartToken, brand.token, skipReasonsForNonPrepackItems = setOf())
        assertThat(isReadyForCleanUp(cartItemTokens.first())).isFalse()

        retailer.updateCart(listOf(CartItemForUpdate(token = cartItemTokens.last().id, quantity = 0L)))

        assertThat(jobHandler.handle(MaybeMarkAllBrandCartAutoResolutionsAsDeletableJob(brandCartToken)).state).isEqualTo(RunState.SKIPPED)

        assertThat(isReadyForCleanUp(cartItemTokens.first())).isFalse()
    }

    @Test
    fun `will abort if given a non-existent brand cart token`() {
        val fakeToken = Token.generate<BRAND_CART>()
        val result = jobHandler.handle(MaybeMarkAllBrandCartAutoResolutionsAsDeletableJob(fakeToken))
        assertThat(result.state).isEqualTo(RunState.ABORTED)
    }

    private fun isReadyForCleanUp(cartItemToken: Token<CART_ITEM>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            val dbAutoResolution = session.createYawnCriteria(DbCartItemIssueResolutionTable) { resolution ->
                addEq(resolution.cartItemToken, cartItemToken)
            }.uniqueResult()
            dbAutoResolution!!.isReadyForCleanUp
        }
    }
}
