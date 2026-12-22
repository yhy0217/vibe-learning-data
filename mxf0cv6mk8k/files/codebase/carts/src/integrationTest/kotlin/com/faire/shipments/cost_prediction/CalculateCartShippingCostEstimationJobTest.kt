package com.faire.shipments.cost_prediction

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.carts.BrandCartItemsHashService
import com.faire.carts.CartSetting.ENABLE_CART_DATA_FETCHER_PRODUCER_GRAPH_260102
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.actions.SetCartActiveAction
import com.faire.carts.getAllCartItems
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.persistence.DbCartShippingCostEstimateTable
import com.faire.carts.proto.SetCartActiveRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.ShippingWindow
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.data.EstimatedShippingCostSource
import com.faire.proto.data.FaireMoney
import com.faire.settings.SettingsMutator
import com.faire.shipments.CalculateCartShippingCostEstimationJob
import com.faire.shipments.SimplifiedShippingCostModels
import com.faire.shipments.cost.BrandAndShippingWindow
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class CalculateCartShippingCostEstimationJobWithProducersTest : CalculateCartShippingCostEstimationJobTest(useProducers = true)

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class CalculateCartShippingCostEstimationJobWithoutProducersTest : CalculateCartShippingCostEstimationJobTest(useProducers = false)

@TagProductArea(ProductArea.SHIPPING)
internal abstract class CalculateCartShippingCostEstimationJobTest(val useProducers: Boolean) {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shippingCostTester: CartsShippingCostTester

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var cartItemHashService: BrandCartItemsHashService

    @Inject
    private lateinit var setCartActiveAction: SetCartActiveAction

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    private lateinit var product: TestSetupProduct
    private lateinit var preorderProduct: TestSetupProduct
    private lateinit var brand: BrandEvent

    private lateinit var preorderShippingWindow: ShippingWindow

    private lateinit var cartToken: Token<CART>
    private lateinit var updateCartResponse: UpdateCartResponseV2
    private var expectedCartItemsHash: String? = null
    private var expectedCartItemsHashPreorder: String? = null

    @BeforeEach
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_CART_DATA_FETCHER_PRODUCER_GRAPH_260102, useProducers)

        val taxonomyType = testSetupHelper.createTaxonomyType("Test Taxonomy Type")

        brand = testSetupHelper.createBrand()
        product = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setPricesByWholesale(100_00)
            .setTaxonomyTypeToken(taxonomyType.token)
            .build(brand)
        preorderShippingWindow = ShippingWindow(
            start = clock.currentDateTime().plusDays(1),
            durationDays = 7,
        )
        preorderProduct = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setPricesByWholesale(100_00)
            .setTaxonomyTypeToken(taxonomyType.token)
            .makePreorderable(
                expectedShipDate = preorderShippingWindow.start,
                expectedShipWindowDays = preorderShippingWindow.durationDays,
            )
            .build(brand)

        retailerUser = retailerUserTesterFactory.create()

        shippingCostTester.setupShippingCosts(listOf(brand.token.id), listOf(Country.USA))
        shippingCostTester.predictValueForSpecificModel(
            modelName = SimplifiedShippingCostModels.live.modelFilenamePrefix,
            predictedValue = 3000.0,
        )
    }

    @Test
    @RunJobs
    fun `shipping estimate is correctly calculated for items in cart`() {
        setupCartAndCalculateEstimates(listOf(product))

        assertShippingEstimate(
            cartToken = cartToken,
            expectedCartItemsHash = expectedCartItemsHash!!,
            expectedShippingWindow = null,
            expectedEstimatedShippingCost = moneyOf(30_00L, USD),
        )
    }

    @Test
    @RunJobs
    fun `update the existing shipping estimate if cart item hash changes`() {
        setupCartAndCalculateEstimates(listOf(product))

        assertShippingEstimate(
            cartToken = cartToken,
            expectedCartItemsHash = expectedCartItemsHash!!,
            expectedShippingWindow = null,
            expectedEstimatedShippingCost = moneyOf(30_00L, USD),
        )

        // update the cart to change the cart item hash
        updateCartResponse = retailerUser.addToCart(product, cases = 2)
        val brandAndShippingWindow = BrandAndShippingWindow(brand.token, null)
        val expectedNewCartItemsHash = getCartItemsHash(
            updateCartResponse.getAllCartItems().mapToSet { it.token!!.toToken() },
        )[brandAndShippingWindow]

        assertThat(expectedNewCartItemsHash).isNotEqualTo(expectedCartItemsHash)
        assertShippingEstimate(
            cartToken = cartToken,
            expectedCartItemsHash = expectedNewCartItemsHash!!,
            expectedShippingWindow = null,
            expectedEstimatedShippingCost = moneyOf(30_00L, USD),
        )
    }

    @Test
    @RunJobs
    fun `calculate cart shipping cost estimation job for multiple shipping windows`() {
        setupCartAndCalculateEstimates(listOf(product, preorderProduct), hasPreorder = true)

        assertShippingEstimate(
            cartToken = cartToken,
            expectedCartItemsHash = expectedCartItemsHash!!,
            expectedShippingWindow = null,
            expectedEstimatedShippingCost = moneyOf(30_00L, USD),
        )

        assertShippingEstimate(
            cartToken = cartToken,
            expectedCartItemsHash = expectedCartItemsHashPreorder!!,
            expectedShippingWindow = preorderShippingWindow,
            expectedEstimatedShippingCost = moneyOf(30_00L, USD),
        )
    }

    @Test
    @RunJobs
    fun `job recalculates stale shipping estimate`() {
        setupCartAndCalculateEstimates(listOf(product))

        assertShippingEstimate(
            cartToken = cartToken,
            expectedCartItemsHash = expectedCartItemsHash!!,
            expectedShippingWindow = null,
            expectedEstimatedShippingCost = moneyOf(30_00L, USD),
        )

        clock.advance(15, TimeUnit.DAYS)

        shippingCostTester.predictValueForSpecificModel(
            modelName = SimplifiedShippingCostModels.live.modelFilenamePrefix,
            predictedValue = 4500.0,
        )

        runCalculationJob(cartToken, updateCartResponse)

        assertShippingEstimate(
            cartToken = cartToken,
            expectedCartItemsHash = expectedCartItemsHash!!,
            expectedShippingWindow = null,
            expectedEstimatedShippingCost = moneyOf(45_00L, USD),
        )
    }

    @Test
    @RunJobs
    fun `job deletes shipping estimate if cart is no longer active`() {
        setupCartAndCalculateEstimates(listOf(product))

        assertShippingEstimate(
            cartToken = cartToken,
            expectedCartItemsHash = expectedCartItemsHash!!,
            expectedShippingWindow = null,
            expectedEstimatedShippingCost = moneyOf(30_00L, USD),
        )

        setCartActiveAction.SetCartActive(SetCartActiveRequest(token = cartToken.id, active = false))

        // todo(felipe.oliveira): remove this once we add the task to recalculate stale carts
        //  and run the task instead
        runCalculationJob(cartToken, updateCartResponse)

        assertShippingEstimateDoesNotExist(cartToken)
    }

    @Test
    @RunJobs
    fun `job deletes shipping estimate if there are no cart items in shipping window`() {
        setupCartAndCalculateEstimates(listOf(product, preorderProduct), hasPreorder = true)

        assertShippingEstimate(
            cartToken = cartToken,
            expectedCartItemsHash = expectedCartItemsHash!!,
            expectedShippingWindow = null,
            expectedEstimatedShippingCost = moneyOf(30_00L, USD),
        )

        assertShippingEstimate(
            cartToken = cartToken,
            expectedCartItemsHash = expectedCartItemsHashPreorder!!,
            expectedShippingWindow = preorderShippingWindow,
            expectedEstimatedShippingCost = moneyOf(30_00L, USD),
        )

        retailerUser.updateCart(
            cartItemToken = updateCartResponse.getAllCartItems()
                .filter { it.expectedShipDate == null }
                .map { it.token!!.toToken<CART_ITEM>() }
                .single(),
            quantity = 0,
        )

        assertShippingEstimateDoesNotExist(cartToken)

        assertShippingEstimate(
            cartToken = cartToken,
            expectedCartItemsHash = expectedCartItemsHashPreorder!!,
            expectedShippingWindow = preorderShippingWindow,
            expectedEstimatedShippingCost = moneyOf(30_00L, USD),
        )
    }

    @Test
    @RunJobs
    fun `don't estimate shipping cost for saved for later items`() {
        setupCartAndCalculateEstimates(listOf(product))

        assertShippingEstimate(
            cartToken = cartToken,
            expectedCartItemsHash = expectedCartItemsHash!!,
            expectedShippingWindow = null,
            expectedEstimatedShippingCost = moneyOf(30_00L, USD),
        )

        // Move the non-preorder product to saved for later
        retailerUser.updateCart(
            UpdateCartRequestV2(
                brandCarts = listOf(
                    UpdateCartRequestV2.BrandCartForUpdate(
                        brandToken = brand.token.id,
                        items = listOf(
                            UpdateCartRequestV2.CartItemForUpdate(
                                productOptionToken = product.options.single().token.id,
                                quantity = 1,
                            ),
                        ),
                        savedForLater = true,
                    ),
                ),
            ),
        )

        // The shipping estimate for the saved for later brand cart should not exist
        assertShippingEstimateDoesNotExist(cartToken)
    }

    private fun assertShippingEstimate(
        cartToken: Token<CART>,
        expectedCartItemsHash: String,
        expectedShippingWindow: ShippingWindow?,
        expectedEstimatedShippingCost: FaireMoney,
        expectedLastModifiedAtTest: DateTime = clock.currentDateTime(),
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbCartShippingCostEstimate = session.createYawnCriteria(DbCartShippingCostEstimateTable) { estimate ->
                addEq(estimate.cartToken, cartToken)
                addEq(estimate.brandToken, brand.token)
                if (expectedShippingWindow != null) {
                    addEq(estimate.shippingWindowStart, expectedShippingWindow.start)
                    addEq(estimate.shippingWindowDuration, expectedShippingWindow.durationDays)
                } else {
                    addIsNull(estimate.shippingWindowStart)
                }
            }.uniqueResult()!!

            with(dbCartShippingCostEstimate) {
                assertThat(brandToken).isEqualTo(brand.token)
                assertThat(cartItemsHash).isEqualTo(expectedCartItemsHash)
                assertThat(shippingWindow).isEqualTo(expectedShippingWindow) // immediate shipping window
                assertThat(estimatedShippingCost).isEqualTo(expectedEstimatedShippingCost)
                assertThat(lastEstimatedAt).isEqualTo(expectedLastModifiedAtTest)
                assertThat(estimatePolicy).isEqualTo(EstimatedShippingCostSource.MODEL_GENERATED)
            }
        }
    }

    private fun assertShippingEstimateDoesNotExist(
        cartToken: Token<CART>,
        expectedShippingWindow: ShippingWindow? = null,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val entityExists = session.createYawnCriteria(DbCartShippingCostEstimateTable) { estimate ->
                addEq(estimate.cartToken, cartToken)
                addEq(estimate.brandToken, brand.token)
                if (expectedShippingWindow != null) {
                    addEq(estimate.shippingWindowStart, expectedShippingWindow.start)
                    addEq(estimate.shippingWindowDuration, expectedShippingWindow.durationDays)
                } else {
                    addIsNull(estimate.shippingWindowStart)
                }
            }.exists()

            assertThat(entityExists).isFalse() // The shipping estimate should be deleted
        }
    }

    private fun getCartItemsHash(cartItemTokens: Set<Token<CART_ITEM>>): Map<BrandAndShippingWindow?, String> {
        return transactor.callPrimaryReadOnly { session ->
            val dbCartItems = session.createYawnCriteria(DbCartItemTable) { cartItem ->
                addIn(cartItem.token, cartItemTokens)
            }.list()
            cartItemHashService.getBrandCartItemsHashPerShippingWindow(
                dbCartItems.map { it.toCartItemForShippingCostEstimation() },
            )
        }
    }

    private fun setupCartAndCalculateEstimates(products: List<TestSetupProduct>, hasPreorder: Boolean = false) {
        updateCartResponse = retailerUser.addToCart(*products.toTypedArray())
        cartToken = retailerUser.cartToken

        val brandAndShippingWindow = BrandAndShippingWindow(brand.token, null)

        // get immediate shipping window hash
        expectedCartItemsHash = getCartItemsHash(
            updateCartResponse.getAllCartItems()
                .filter { it.expectedShipDate == null }
                .mapToSet { it.token!!.toToken() },
        )[brandAndShippingWindow]

        if (hasPreorder) {
            // get preorder shipping window hash
            val brandAndShippingWindowPreorder = BrandAndShippingWindow(brand.token, preorderShippingWindow)
            expectedCartItemsHashPreorder = getCartItemsHash(
                updateCartResponse.getAllCartItems()
                    .filter { it.expectedShipDate != null }
                    .mapToSet { it.token!!.toToken() },
            )[brandAndShippingWindowPreorder]
        }
    }

    // todo(felipe.oliveira): remove this once we publish jobs in the update cart action
    private fun runCalculationJob(
        cartToken: Token<CART>,
        updateCartResponse: UpdateCartResponseV2,
    ) {
        jobPublisher.publish(
            CalculateCartShippingCostEstimationJob(
                cartToken = cartToken,
                brandToken = brand.token,
                brandCartItemTokens = updateCartResponse.getAllCartItems().mapToSet { it.token!!.toToken() },
            ),
        )
    }
}
