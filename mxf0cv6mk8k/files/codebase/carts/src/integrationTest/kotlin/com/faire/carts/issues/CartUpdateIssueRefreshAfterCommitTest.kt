package com.faire.carts.issues

import com.faire.address.Country
import com.faire.address.Country.USA
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.metrics.CartUpdateWriteTransactionMetric
import com.faire.carts.metrics.CartUpdateWriteTransactionReadsMetric
import com.faire.carts.persistence.CartItemIssueQueries
import com.faire.carts.persistence.CartItemQueries
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.carts.v2.CartsUpdateCartRequestProcessor
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.RecordedMetrics
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.carts.UpdateCartRequestV2.CartItemForUpdate
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemIssue.Reason.INSUFFICIENT_STOCK
import com.faire.restricted_products.TaxonomyRestrictionFixtures
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartUpdateIssueRefreshAfterCommitTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var taxonomyRestrictionFixtures: TaxonomyRestrictionFixtures

    @Inject
    private lateinit var processor: CartsUpdateCartRequestProcessor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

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
    fun `an update that refreshes issues after commit leaves them to the published targeted refresh`() {
        val cartItemToken = addRestrictedProductAndRestrictIt()

        updateQuantity(cartItemToken, quantity = 2L, refreshIssuesAfterCommit = true)

        assertThat(getIssueCartItemTokens()).isEmpty()
        assertThat(jobPublisher.publishedJobs<ForceRefreshCartJob>().single().cartItemTokens).containsExactly(cartItemToken)
        assertThat(jobPublisher.processJobsOfType<ForceRefreshCartJob>()).isEqualTo(1)
        assertThat(getIssueCartItemTokens()).containsExactly(cartItemToken)
    }

    @Test
    fun `an update that refreshes issues in the transaction saves them before it commits`() {
        val cartItemToken = addRestrictedProductAndRestrictIt()

        updateQuantity(cartItemToken, quantity = 2L, refreshIssuesAfterCommit = false)

        assertThat(getIssueCartItemTokens()).containsExactly(cartItemToken)
    }

    @Test
    fun `records the write transaction time by path`() {
        val cartItemToken = addRestrictedProductAndRestrictIt()
        RecordedMetrics.clear()

        updateQuantity(cartItemToken, quantity = 2L, refreshIssuesAfterCommit = true)

        MetricAssert.assertThatMetric(CartUpdateWriteTransactionMetric)
            .withLabels(
                CartUpdateWriteTransactionMetric.Labels.PATH withValue CartUpdateWriteTransactionReadsMetric.Path.PRODUCER_GRAPH,
            )
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    @Test
    fun `an edit survives a cart fetch made before the targeted refresh runs`() {
        val cartItemToken = addItemWithInsufficientStockIssue()

        updateQuantity(cartItemToken, quantity = 3L, refreshIssuesAfterCommit = true)
        retailer.getCart(brandTokens = listOf(brand.token))

        assertThat(getQuantity(cartItemToken)).isEqualTo(3L)
        assertThat(jobPublisher.processJobsOfType<ForceRefreshCartJob>()).isEqualTo(1)
        assertThat(getIssueReasons()).isEmpty()
        assertThat(getQuantity(cartItemToken)).isEqualTo(3L)
    }

    @Test
    fun `an update that refreshes issues after commit clears the pending issues of removed items`() {
        val cartItemToken = addItemWithInsufficientStockIssue()

        updateQuantity(cartItemToken, quantity = 0L, refreshIssuesAfterCommit = true)

        assertThat(getIssueReasons()).isEmpty()
    }

    private fun addItemWithInsufficientStockIssue(): Token<CART_ITEM> {
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setAvailableUnits(6L)
            .build(brand)
        val cartItemToken = retailer.addToCart(product).getSingleCartItem().token!!.toToken<CART_ITEM>()
        updateQuantity(cartItemToken, quantity = 10L, refreshIssuesAfterCommit = false)
        assertThat(getIssueReasons()).containsExactly(INSUFFICIENT_STOCK)
        jobPublisher.clearAllJobs()
        return cartItemToken
    }

    private fun addRestrictedProductAndRestrictIt(): Token<CART_ITEM> {
        val cartItemToken = retailer.addToCart(buildRestrictedProduct()).getSingleCartItem().token!!.toToken<CART_ITEM>()
        taxonomyRestrictionFixtures.uploadTaxonomyRestrictions(
            taxonomyRestrictionFixtures.createHardTaxonomyRestrictionRule(USA, restrictedTaxonomyTypeToken),
        )
        assertThat(getIssueCartItemTokens()).isEmpty()
        jobPublisher.clearAllJobs()
        return cartItemToken
    }

    private fun buildRestrictedProduct(): TestSetupProduct = productBuilderProvider.get()
        .setTaxonomyTypeToken(restrictedTaxonomyTypeToken)
        .build(brand)

    private fun updateQuantity(cartItemToken: Token<CART_ITEM>, quantity: Long, refreshIssuesAfterCommit: Boolean) {
        retailer.inSession {
            processor.processUpdateCartRequest(
                cartToken = retailer.cartToken,
                cartItemsForUpdate = listOf(CartItemForUpdate(token = cartItemToken.id, quantity = quantity)),
                brandCartsForUpdate = listOf(),
                requestedShipDates = mapOf(),
                currencyUnit = CurrencyUnit.USD,
                isForBrandInvoice = false,
                transactionReadsPath = CartUpdateWriteTransactionReadsMetric.Path.PRODUCER_GRAPH,
                refreshIssuesAfterCommit = refreshIssuesAfterCommit,
            )
        }
    }

    private fun getIssueCartItemTokens(): Set<Token<CART_ITEM>> {
        return transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssuesByCartToken(session, retailer.cartToken).mapToSet { it.cid.cartItemToken }
        }
    }

    private fun getIssueReasons(): List<CartItemIssue.Reason> {
        return transactor.callPrimaryReadOnly { session ->
            CartItemIssueQueries.getCartItemIssuesByCartToken(session, retailer.cartToken).map { it.reason }
        }
    }

    private fun getQuantity(cartItemToken: Token<CART_ITEM>): Long {
        return transactor.callPrimaryReadOnly { session ->
            CartItemQueries.findByToken(session, cartItemToken)!!.quantity
        }
    }
}
