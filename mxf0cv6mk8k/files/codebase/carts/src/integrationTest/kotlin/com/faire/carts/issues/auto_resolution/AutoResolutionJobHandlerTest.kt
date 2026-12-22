package com.faire.carts.issues.auto_resolution

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.actions.CreateBrandInvoiceCartAction
import com.faire.carts.actions.CreateCartAction
import com.faire.carts.persistence.CartItemIssueQueries
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.proto.CreateBrandInvoiceCartRequest
import com.faire.carts.proto.CreateCartRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.CartItemIssue.Reason.PRODUCT_DEACTIVATED
import com.faire.proto.data.Product
import com.faire.syncjobs.context.TokenScopingContext
import com.faire.test.LogLevel
import com.faire.test.ReusableModules
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class AutoResolutionJobHandlerTest {
    @MiskTestModule
    val module: Module = ReusableModules.override(TestCartsAppModule()).with(AutoResolutionJobHandlerTestOverrideModule)

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandCartScoping: FakeBrandCartScoping

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    @Inject
    private lateinit var brandCartResolutionTicketManager: BrandCartResolutionTicketManager

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var createBrandInvoiceCartAction: CreateBrandInvoiceCartAction

    @Inject
    private lateinit var createCartAction: CreateCartAction

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct
    private lateinit var brandCartToken: Token<BRAND_CART>

    @BeforeEach
    fun setup() {
        brandCartScoping.reset()
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = productBuilderProvider.get().build(brand)

        brandCartToken = retailerUser.addToCart(product).brandCarts.single().token!!.toToken()

        autoResolutionTaskConfigWriter.createSyncConfig()

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(state = Product.State.NOT_FOR_SALE, lifecycleState = Product.LifecycleState.UNPUBLISHED)
        }
    }

    @Test
    @RunJobs
    fun `job resolves issues for cart`() {
        assertCartItemsIssues(isEmpty = false)

        jobPublisher.publish(AutoResolutionJob(identifierToken = brandCartToken))

        assertCartItemsIssues(isEmpty = true)
        assertThat(brandCartResolutionTicketManager.getTicketVersion(brandCartToken)).isNull()
    }

    @Test
    @RunJobs
    @WithLogLevel(LogLevel.INFO)
    fun `job skips if the brand cart cannot be found`() {
        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(state = Product.State.NOT_FOR_SALE, lifecycleState = Product.LifecycleState.UNPUBLISHED)
        }
        brandCartScoping.simulateExitingScope()

        jobPublisher.publish(AutoResolutionJob(identifierToken = brandCartToken))

        assertThat(TestInfoAppender.takeLastMessageContaining("Not in scope for brand cart $brandCartToken")).isNotNull()
        transactor.callPrimaryReadOnly { session ->
            val dbCartItemIssues = CartItemIssueQueries.getCartItemIssuesByCartToken(session, retailerUser.cartToken)
            assertThat(dbCartItemIssues.single().reason).isEqualTo(PRODUCT_DEACTIVATED)
        }
    }

    @Test
    @RunJobs
    @WithLogLevel(LogLevel.INFO)
    fun `job skips if there is no active ticket to process`() {
        val ticketVersion = brandCartResolutionTicketManager.getTicketVersion(brandCartToken)!!
        brandCartResolutionTicketManager.deleteTicket(brandCartToken, ticketVersion)
        jobPublisher.publish(AutoResolutionJob(identifierToken = brandCartToken))

        assertThat(TestInfoAppender.takeLastMessageContaining("No active ticket for brand cart $brandCartToken")).isNotNull()
        transactor.callPrimaryReadOnly { session ->
            val dbCartItemIssues = CartItemIssueQueries.getCartItemIssuesByCartToken(session, retailerUser.cartToken)
            assertThat(dbCartItemIssues.single().reason).isEqualTo(PRODUCT_DEACTIVATED)
        }
    }

    @Test
    @RunJobs
    @WithLogLevel(LogLevel.INFO)
    fun `job skips if brand cart is associated to a brand invoice`() {
        val brand2 = testSetupHelper.createBrand()
        val brandUser2 = brandUserTesterFactory.create(brandToken = brand2.token)
        val product2 = productBuilderProvider.get().build(brand2)
        val request = CreateBrandInvoiceCartRequest(
            retailerToken = retailerUser.retailerToken.id,
            brandToken = brand2.token.id,
            cartToken = Token.generate<CART>().id,
        )
        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(request).cartToken!!.toToken<CART>()

        val brandCartToken = transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                project(brandCarts.token)
            }.uniqueResult()!!
        }

        // manually create a ticket for the brand cart
        brandCartResolutionTicketManager.createTicketsForBrandCarts(setOf(brandCartToken))

        // associate the cart to an invoice
        testSetupHelper.createBrandInvoice(brand2.token, retailerUser.retailerToken, cartToken)
        val productOption = product2.options.single()
        brandUser2.addToBrandInvoiceCart(
            cartToken = cartToken,
            product = product2.productEvent,
            productOption = productOption,
            isForBrandInvoice = true,
        )

        jobPublisher.publish(AutoResolutionJob(identifierToken = brandCartToken))

        assertThat(TestInfoAppender.takeLastMessageContaining("Brand cart $brandCartToken is associated to a draft order")).isNotNull()

        assertCartItemsIssues(isEmpty = false, cartToken = cartToken)

        // The ticket is still deleted
        assertThat(brandCartResolutionTicketManager.getTicketVersion(brandCartToken)).isNull()
    }

    @Test
    @RunJobs
    @WithLogLevel(LogLevel.INFO)
    fun `job skips if brand cart is associated to a purchase order`() {
        val brand2 = testSetupHelper.createBrand()
        val product2 = productBuilderProvider.get().build(brand2)
        val cartToken = createCartAction.CreateCart(
            CreateCartRequest(
                retailerToken = retailerUser.retailerToken.id,
            ),
        ).token!!.toToken<CART>()

        val productOption = product2.options.single()
        val updateCartResponse = retailerUser.updateCart(
            request = UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        productToken = product2.token.id,
                        productOptionToken = productOption.token.id,
                        brandToken = brand2.token.id,
                        quantity = 1,
                    ),
                ),
            ),
            cartToken = cartToken,
        )

        val purchaseOrderBrandCartToken = updateCartResponse.brandCarts.single().token!!.toToken<BRAND_CART>()

        // create the ticket before marking as purchase order, since createTicketsForBrandCarts
        // now skips PO carts
        brandCartResolutionTicketManager.createTicketsForBrandCarts(setOf(purchaseOrderBrandCartToken))

        // mark the cart as a purchase order after ticket creation
        transactor.callPrimary { session ->
            val dbCart = CartQueries.findByToken(session, cartToken)
            dbCart.isForPurchaseOrder = true
        }

        jobPublisher.publish(AutoResolutionJob(identifierToken = purchaseOrderBrandCartToken))

        assertThat(TestInfoAppender.takeLastMessageContaining("Brand cart $purchaseOrderBrandCartToken is associated to a purchase order")).isNotNull()

        // The ticket is still deleted
        assertThat(brandCartResolutionTicketManager.getTicketVersion(purchaseOrderBrandCartToken)).isNull()
    }

    private fun assertCartItemsIssues(isEmpty: Boolean, cartToken: Token<CART> = retailerUser.cartToken) {
        transactor.callPrimaryReadOnly { session ->
            val dbCartItemIssues = CartItemIssueQueries.getCartItemIssuesByCartToken(session, cartToken)
            if (isEmpty) {
                assertThat(dbCartItemIssues).isEmpty()
            } else {
                assertThat(dbCartItemIssues).isNotEmpty()
            }
        }
    }
}

@Singleton
private class FakeBrandCartScoping @Inject constructor(
    private val brandCartScoping: BrandCartScoping,
) : TokenScopingContext<BRAND_CART> {
    private var simulateExitingScope = false

    override fun <T> inTokenScopedContext(
        contextToken: Token<BRAND_CART>,
        useReplica: Boolean,
        code: () -> T,
    ): T {
        return brandCartScoping.inTokenScopedContext(
            contextToken = contextToken,
            useReplica = useReplica,
            code = code,
        )
    }

    override fun isInScope(): Boolean = !simulateExitingScope && brandCartScoping.isInScope()

    override fun populateDiagnosticContext(): Map<String, String> {
        return brandCartScoping.populateDiagnosticContext()
    }

    fun simulateExitingScope() {
        simulateExitingScope = true
    }

    fun reset() {
        simulateExitingScope = false
    }
}

private object AutoResolutionJobHandlerTestOverrideModule : KAbstractModule() {
    override fun configure() {
        bind(typeLiteral<TokenScopingContext<BRAND_CART>>()).to<FakeBrandCartScoping>()
    }
}
