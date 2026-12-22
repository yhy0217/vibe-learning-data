package com.faire.carts.issues

import com.faire.address.Country
import com.faire.address.Country.USA
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.actions.CreateBrandInvoiceCartAction
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.issues.auto_resolution.BrandCartResolutionTicketManager
import com.faire.carts.issues.auto_resolution.CreateAutoResolutionTicketsJob
import com.faire.carts.metrics.CartItemIssueRefreshLagMetric
import com.faire.carts.persistence.CartItemIssueQueries
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.proto.CreateBrandInvoiceCartRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.restricted_products.TaxonomyRestrictionFixtures
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ForceRefreshCartJobHandlerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var taxonomyRestrictionFixtures: TaxonomyRestrictionFixtures

    @Inject
    private lateinit var createBrandInvoiceCartAction: CreateBrandInvoiceCartAction

    @Inject
    private lateinit var brandCartResolutionTicketManager: BrandCartResolutionTicketManager

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var restrictedTaxonomyTypeToken: Token<TAXONOMY_TYPE>

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand(shipsFromCountry = Country.CAN)
        restrictedTaxonomyTypeToken = testSetupHelper.createTaxonomyType(name = "Coffee").token
    }

    @Test
    fun `targeted refresh only recalculates issues for the given cart items`() {
        val cartItemTokens = retailer.addToCart(buildRestrictedProduct(), buildRestrictedProduct())
            .getAllCartItems()
            .map { it.token!!.toToken<CART_ITEM>() }
        assertThat(cartItemTokens).hasSize(2)
        val refreshedCartItemToken = cartItemTokens.first()
        val otherCartItemToken = cartItemTokens.last()
        restrictTaxonomyType()
        assertThat(getIssueCartItemTokens(retailer.cartToken)).isEmpty()

        refreshAndProcess(
            ForceRefreshCartJob(
                cartToken = retailer.cartToken,
                brandCartToken = getBrandCartToken(retailer.cartToken),
                cartItemTokens = listOf(refreshedCartItemToken),
            ),
        )

        assertThat(getIssueCartItemTokens(retailer.cartToken))
            .contains(refreshedCartItemToken)
            .doesNotContain(otherCartItemToken)
    }

    @Test
    fun `targeted refresh deletes the pending issues of an item whose quantity is now zero`() {
        val cartItemToken = retailer.addToCart(buildRestrictedProduct()).getSingleCartItem().token!!.toToken<CART_ITEM>()
        restrictTaxonomyType()
        val refresh = ForceRefreshCartJob(
            cartToken = retailer.cartToken,
            brandCartToken = getBrandCartToken(retailer.cartToken),
            cartItemTokens = listOf(cartItemToken),
        )
        refreshAndProcess(refresh)
        assertThat(getIssueCartItemTokens(retailer.cartToken)).containsExactly(cartItemToken)

        transactor.callPrimary { session ->
            session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.token, cartItemToken)
            }.uniqueResult()!!.updateQuantity(0)
        }
        refreshAndProcess(refresh)

        assertThat(getIssueCartItemTokens(retailer.cartToken)).isEmpty()
    }

    @Test
    fun `records how long the issues stayed stale after the refresh was published`() {
        retailer.addToCart(buildRestrictedProduct())
        val enqueuedAt = clock.currentDateTime()
        clock.advance(Duration.ofSeconds(5))

        refreshAndProcess(
            targetedRefreshOfAllItems(retailer.cartToken, getBrandCartToken(retailer.cartToken)).copy(enqueuedAt = enqueuedAt),
        )

        MetricAssert.assertThatMetric(CartItemIssueRefreshLagMetric)
            .withLabels(CartItemIssueRefreshLagMetric.Labels.SCOPE withValue CartItemIssueRefreshLagMetric.Scope.CART_ITEMS)
            .hasMaxValueOf(Duration.ofSeconds(5).toMillis())
            .recordedNoOtherMetrics()
    }

    @Test
    fun `records zero staleness when the publishing host's clock is ahead`() {
        retailer.addToCart(buildRestrictedProduct())
        val enqueuedAt = clock.currentDateTime().plusSeconds(5)

        refreshAndProcess(
            targetedRefreshOfAllItems(retailer.cartToken, getBrandCartToken(retailer.cartToken)).copy(enqueuedAt = enqueuedAt),
        )

        MetricAssert.assertThatMetric(CartItemIssueRefreshLagMetric)
            .withLabels(CartItemIssueRefreshLagMetric.Labels.SCOPE withValue CartItemIssueRefreshLagMetric.Scope.CART_ITEMS)
            .hasCountOf(1L)
            .hasMaxValueOf(0L)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `targeted refresh creates an auto-resolution ticket for a regular cart`() {
        retailer.addToCart(buildRestrictedProduct())
        restrictTaxonomyType()
        val brandCartToken = getBrandCartToken(retailer.cartToken)

        refreshAndCreateTickets(targetedRefreshOfAllItems(retailer.cartToken, brandCartToken))

        assertThat(brandCartResolutionTicketManager.getTicketVersion(brandCartToken)).isNotNull()
    }

    @Test
    fun `targeted refresh creates no auto-resolution ticket for a brand invoice cart`() {
        val cartToken = createBrandInvoiceCartWith(buildRestrictedProduct())
        restrictTaxonomyType()
        val brandCartToken = getBrandCartToken(cartToken)

        refreshAndCreateTickets(targetedRefreshOfAllItems(cartToken, brandCartToken))

        assertThat(brandCartResolutionTicketManager.getTicketVersion(brandCartToken)).isNull()
    }

    @Test
    fun `targeted refresh creates no auto-resolution ticket for a purchase order cart`() {
        retailer.addToCart(buildRestrictedProduct())
        transactor.callPrimary { session -> CartQueries.findByToken(session, retailer.cartToken).isForPurchaseOrder = true }
        restrictTaxonomyType()
        val brandCartToken = getBrandCartToken(retailer.cartToken)

        refreshAndCreateTickets(targetedRefreshOfAllItems(retailer.cartToken, brandCartToken))

        assertThat(brandCartResolutionTicketManager.getTicketVersion(brandCartToken)).isNull()
    }

    private fun buildRestrictedProduct(): TestSetupProduct = productBuilderProvider.get()
        .setTaxonomyTypeToken(restrictedTaxonomyTypeToken)
        .build(brand)

    private fun restrictTaxonomyType() {
        taxonomyRestrictionFixtures.uploadTaxonomyRestrictions(
            taxonomyRestrictionFixtures.createHardTaxonomyRestrictionRule(USA, restrictedTaxonomyTypeToken),
        )
    }

    private fun createBrandInvoiceCartWith(product: TestSetupProduct): Token<CART> {
        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(
            CreateBrandInvoiceCartRequest(
                retailerToken = retailer.retailerToken.id,
                brandToken = brand.token.id,
                cartToken = Token.generate<CART>().id,
            ),
        ).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailer.retailerToken, cartToken)
        brandUserTesterFactory.create(brandToken = brand.token)
            .addToBrandInvoiceCart(cartToken, product.productEvent, product.options.single())
        return cartToken
    }

    private fun targetedRefreshOfAllItems(cartToken: Token<CART>, brandCartToken: Token<BRAND_CART>): ForceRefreshCartJob = ForceRefreshCartJob(
        cartToken = cartToken,
        brandCartToken = brandCartToken,
        cartItemTokens = getCartItemTokens(cartToken),
    )

    private fun refreshAndProcess(job: ForceRefreshCartJob) {
        jobPublisher.clearAllJobs()
        jobPublisher.publish(job)
        assertThat(jobPublisher.processJobsOfType<ForceRefreshCartJob>()).isEqualTo(1)
    }

    private fun refreshAndCreateTickets(job: ForceRefreshCartJob) {
        refreshAndProcess(job)
        assertThat(getIssueCartItemTokens(job.cartToken)).containsExactlyInAnyOrderElementsOf(job.cartItemTokens)
        assertThat(jobPublisher.processJobsOfType<CreateAutoResolutionTicketsJob>()).isPositive()
    }

    private fun getBrandCartToken(cartToken: Token<CART>): Token<BRAND_CART> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandCartTable) { brandCarts ->
                addEq(brandCarts.cartToken, cartToken)
                project(brandCarts.token)
            }.uniqueResult()!!
        }
    }

    private fun getCartItemTokens(cartToken: Token<CART>): List<Token<CART_ITEM>> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.cartToken, cartToken)
                project(cartItems.token)
            }.list()
        }
    }

    private fun getIssueCartItemTokens(cartToken: Token<CART>): Set<Token<CART_ITEM>> {
        return transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssuesByCartToken(session, cartToken).mapToSet { it.cid.cartItemToken }
        }
    }
}
