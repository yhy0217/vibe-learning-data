package com.faire.shipments.cost_prediction

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.persistence.CartShippingCostEstimateQueries
import com.faire.carts.persistence.DbCartShippingCostEstimateTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.CART
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FaireMoney
import com.faire.shipments.CalculateCartShippingEstimateEvent
import com.faire.shipments.RecalculateStaleShippingCostEstimatesTask
import com.faire.shipments.SimplifiedShippingCostModels
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
@Suppress("DoNotUseNativeQueries")
internal class RecalculateStaleShippingCostEstimatesTaskTest {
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
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var product: TestSetupProduct
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        val taxonomyType = testSetupHelper.createTaxonomyType("Test Taxonomy Type")

        brand = testSetupHelper.createBrand()
        product = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setPricesByWholesale(100_00)
            .setTaxonomyTypeToken(taxonomyType.token)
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
    fun `carts don't get their estimates recalculated if they were calculated less than 14 days ago`() {
        retailerUser.addToCart(product)

        val initialEstimateTime = clock.currentDateTime()

        assertShippingEstimate(
            cartToken = retailerUser.cartToken,
            expectedEstimatedShippingCost = moneyOf(30_00L, "USD"),
            expectedLastModifiedAt = initialEstimateTime,
        )

        clock.advance(13, TimeUnit.DAYS)

        shippingCostTester.predictValueForSpecificModel(
            modelName = SimplifiedShippingCostModels.live.modelFilenamePrefix,
            predictedValue = 4500.0,
        )

        taskRunner.runTask<RecalculateStaleShippingCostEstimatesTask>()

        assertShippingEstimate(
            cartToken = retailerUser.cartToken,
            expectedEstimatedShippingCost = moneyOf(30_00L, "USD"),
            expectedLastModifiedAt = initialEstimateTime,
        )
    }

    @Test
    @RunJobs
    fun `carts get their estimates recalculated after 2 weeks since last calculation`() {
        retailerUser.addToCart(product)

        assertShippingEstimate(
            cartToken = retailerUser.cartToken,
            expectedEstimatedShippingCost = moneyOf(30_00L, "USD"),
            expectedLastModifiedAt = clock.currentDateTime(),
        )

        clock.advance(15, TimeUnit.DAYS)

        shippingCostTester.predictValueForSpecificModel(
            modelName = SimplifiedShippingCostModels.live.modelFilenamePrefix,
            predictedValue = 4500.0,
        )

        taskRunner.runTask<RecalculateStaleShippingCostEstimatesTask>()

        assertShippingEstimate(
            cartToken = retailerUser.cartToken,
            expectedEstimatedShippingCost = moneyOf(45_00L, "USD"),
            expectedLastModifiedAt = clock.currentDateTime(),
        )
    }

    @Test
    @RunJobs
    fun `task deletes stale estimates that were not updated`() {
        eventBus.clearEvents<CalculateCartShippingEstimateEvent>()

        // Create a very old stale estimate (retailerB) and a just-stale estimate (retailerA)
        val retailerA = retailerUserTesterFactory.create()
        val retailerB = retailerUserTesterFactory.create()

        retailerA.addToCart(product)
        val cartBItemToken = retailerB.addToCart(product).getSingleCartItem().token!!.toToken<TokenType.CART_ITEM>()

        // Both stale carts should be processed
        taskRunner.runTask<RecalculateStaleShippingCostEstimatesTask>()
        val events = eventBus.takeEvents<CalculateCartShippingEstimateEvent>()
        assertThat(events).hasSize(2)

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                val estimates = session.createYawnCriteria(DbCartShippingCostEstimateTable).list()
                assertThat(estimates).hasSize(2)
            }
        }

        retailerB.removeFromCart(cartBItemToken) // triggers a CalculateCartShippingEstimateEvent

        assertThat(eventBus.takeEvents<CalculateCartShippingEstimateEvent>()).hasSize(1)

        // Useless estimate removed (cart is now empty)
        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                val estimates = session.createYawnCriteria(DbCartShippingCostEstimateTable).list()
                assertThat(estimates).hasSize(1)
            }
        }
    }

    private fun assertShippingEstimate(
        cartToken: Token<CART>,
        expectedEstimatedShippingCost: FaireMoney,
        expectedLastModifiedAt: DateTime,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbCartShippingCostEstimate = CartShippingCostEstimateQueries.getEstimatesForBrandInCart(
                session = session,
                cartToken = cartToken,
                brandToken = brand.token,
            )
                .single()

            with(dbCartShippingCostEstimate) {
                assertThat(brandToken).isEqualTo(brand.token)
                assertThat(estimatedShippingCost).isEqualTo(expectedEstimatedShippingCost)
                assertThat(lastEstimatedAt).isEqualTo(expectedLastModifiedAt)
            }
        }
    }
}
