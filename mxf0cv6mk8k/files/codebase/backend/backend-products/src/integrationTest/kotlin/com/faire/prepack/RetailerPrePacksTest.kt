package com.faire.prepack

import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.inventory.processReturnOrder
import com.faire.layout.LayoutSetting.MFB_SEARCH_MIGRATION_260707
import com.faire.layout.TestLayoutGenerator
import com.faire.orders.advanceToDelivered
import com.faire.orders.brand_orders.updateOrderItemAvailability
import com.faire.orders.flash_sales.FlashSaleBrandBuilder
import com.faire.orders.flash_sales.FlashSaleFlowTestUtils
import com.faire.orders.flash_sales.submitFlashSaleOrder
import com.faire.orders.return_orders.returnAllOrderedItems
import com.faire.orders.submitPrePackOrder
import com.faire.persistence.redis.FakeRedisClient
import com.faire.product.ProductBuilder
import com.faire.product.getProductPageMoreFromBrandWithLeanResponse
import com.faire.proto.data.Brand
import com.faire.proto.data.Order.State.PROCESSING
import com.faire.proto.data.ProcessReturnOrderRequest.ProcessReturnOrderRequestItem
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.recommendations.data_providers.SwingSameBrandRecommendationsProvider
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.FlashSaleSetting
import com.faire.settings.SettingsMutator
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.InjectorCacheGroup
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorGroup
import com.faire.test_scenario.PrepackTestScenario
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Test prepacks core CRUD logic & miscellaneous functionality for RETAILERS */
@TagProductArea(ProductArea.PREPACKS)
@ShareInjectorGroup(group = InjectorCacheGroup.DEFAULT_INJECTOR)
internal class RetailerPrePacksTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .build()

    @Inject
    private lateinit var flashSaleBrandBuilderProvider: Provider<FlashSaleBrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var flashSaleTestUtils: FlashSaleFlowTestUtils

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var prepackTestScenarioFactory: PrepackTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var layoutGenerator: TestLayoutGenerator

    @Inject
    private lateinit var redisClient: FakeRedisClient

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var product: Product
    private lateinit var product2: Product
    private lateinit var collection: ProductCollection
    private lateinit var collection2: ProductCollection

    @Before
    fun setUp() {
        val testScenario = testScenarioRunner.setup(prepackTestScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        retailerUser = testScenario.retailerUser
        product = testScenario.prepackProduct
        product2 = testScenario.product2
        collection = testScenario.prepackCollection
        collection2 = testScenario.collection2

        // Clear Redis-backed caches to prevent stale entries (e.g. LayoutPrePackDataCache)
        // from being served after scenario replay restores FakeRedisClient state.
        redisClient.reset()
    }

    @Test
    fun `partial backordering copies over prepack fields to new order item`() {
        val orderTester = retailerUser.submitPrePackOrder(2L, collection)

        brandUser.updateOrderItemAvailability(
            orderTester.getBrandOrderToken(),
            orderTester.getOrderItem(0).token!!,
            availableQuantity = 1,
            backorderedUntilDate = clock.currentDateTime().plusDays(7).millis,
            isDiscontinued = false,
        )

        assertThat(orderTester.getOrder().brandOrders).hasSize(2)
        assertThat(orderTester.getBrandOrder(0).orderItems).hasSize(4)
        assertThat(orderTester.getBrandOrder(0).orderItems.mapToSet { it.productCollectionToken })
            .containsExactly(collection.token)
    }

    @Test
    fun `prepack options can be returned and sold separately in flash sale`() {
        settingsMutator.writeSingleValue(FlashSaleSetting.FLASH_SALES_ENABLED, true)
        flashSaleBrandBuilderProvider.get().build()

        val orderTester = retailerUser.submitPrePackOrder(2L, collection)
        orderTester.advanceToDelivered()

        val returnOrder = retailerUser.returnAllOrderedItems(
            listOf(orderTester.getOrderItem(1), orderTester.getOrderItem(2)),
        )

        val adminUser = adminUserTesterFactory.getOrCreateDefault()

        val flashSale = adminUser.processReturnOrder(
            returnOrder,
            ProcessReturnOrderRequestItem(
                orderItemToken = returnOrder.orderItems[0].token,
                goodQuantity = returnOrder.orderItems[0].quantity,
                badQuantity = 0L,
                missingQuantity = 0L,
            ),
            ProcessReturnOrderRequestItem(
                orderItemToken = returnOrder.orderItems[1].token,
                goodQuantity = returnOrder.orderItems[1].quantity,
                badQuantity = 0L,
                missingQuantity = 0L,
            ),
        )!!
        flashSaleTestUtils.activateAllFlashSales()

        val otherRetailer = retailerUserTesterFactory.signUp()
        val flashSaleOrderTester = otherRetailer.submitFlashSaleOrder(flashSale.token!!)
        with(flashSaleOrderTester.getOrder()) {
            assertThat(failureReason).isNull()
            assertThat(state).isEqualTo(PROCESSING)
            assertThat(items).hasSize(2)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `prepacks details are included on More From Brand carousel`() {
        settingsMutator.writeSingleValue(MFB_SEARCH_MIGRATION_260707, false)
        layoutGenerator.generateGlobalLayouts()

        val product3 = productBuilderProvider.get().build(brand)

        // setup recommendations from DS to only include one of the brand's products, allowing the other to be pulled
        // from one of the other sources
        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            "${product3.token}\t${product.token}\t0.0",
        )

        val moreProductsFromBrand = retailerUser.getProductPageMoreFromBrandWithLeanResponse(product3.token!!).renderableProductTiles
        // the first recommendation is setup to come from the dataset, and the others are pulled from the "best" products
        // based on the original product's category or the brand's best sellers, to fill the carousel.
        val firstRecommendation = moreProductsFromBrand.first()
        val otherPrepackRecommendation = moreProductsFromBrand.single { it.metadata!!.productToken == product2.token }
        assertThat(firstRecommendation.productInfo!!.infoLines.mapNotNull { it.text })
            .contains("Pre-packs available")
        assertThat(otherPrepackRecommendation.productInfo!!.infoLines.mapNotNull { it.text })
            .contains("Pre-packs available")
    }
}
