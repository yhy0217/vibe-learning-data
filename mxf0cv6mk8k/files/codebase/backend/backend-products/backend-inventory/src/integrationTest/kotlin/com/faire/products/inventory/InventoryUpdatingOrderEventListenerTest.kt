package com.faire.products.inventory

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brand_orders.BrandOrderCanceller
import com.faire.brand_orders.BrandOrderQueries
import com.faire.carts.addToCartWithCustomizationV2
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.instruments.linkCard
import com.faire.jobqueue.TestJobPublisher
import com.faire.orders.OrderInventoryTestUtils
import com.faire.orders.OrdersResponseTester
import com.faire.orders.advanceToBrandContacted
import com.faire.orders.advanceToProcessing
import com.faire.orders.brand_orders.OrderItemQueries
import com.faire.orders.brand_orders.admin.advanceAllBrandOrdersTo
import com.faire.orders.brand_orders.cancelBrandOrder
import com.faire.orders.brand_orders.cancelItems
import com.faire.orders.brand_orders.cancelWholeBrandOrder
import com.faire.orders.brand_orders.confirmBackorderedOrder
import com.faire.orders.brand_orders.createOrUpdateShipments
import com.faire.orders.brand_orders.updateOrderItemAvailability
import com.faire.orders.events.OrderEventPublisher
import com.faire.orders.samples.SampleTestUtils
import com.faire.orders.submitOrder
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.getDefaultOption
import com.faire.product.inventory.InventoryLocationQueries
import com.faire.product.inventory.ProductOptionInventoryUnitQueries
import com.faire.product.setTesterPrice
import com.faire.products.inventory.OrderingProductInventorySetting.USE_BRAND_ORDER_EVENT_COMMITTED_INVENTORY_FIELD_261022
import com.faire.products.inventory.committed_inventory.AdjustProductInventoryJob
import com.faire.products.inventory.test_rule.InventoryFeatureTestModule
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrderFulfillmentState.FULFILLED
import com.faire.proto.data.BrandOrderFulfillmentState.UNFULFILLED
import com.faire.proto.data.CancelBrandOrderItemsRequest
import com.faire.proto.data.CancelBrandOrderRequest
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.OrderItem
import com.faire.proto.data.OrderItemCancelReason
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.Shipment
import com.faire.settings.SettingsMutator
import com.faire.shipments.CoreShipmentSetting.ENABLE_SWF_CANCELLATION
import com.faire.taxes.ExternalTaxRateInfo
import com.faire.test.BrandBuilder
import com.faire.test.RunJobs
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
@MiskTest(startService = true)
internal class InventoryUpdatingOrderEventListenerTest {

    @MiskTestModule
    val module = InventoryFeatureTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var orderInventoryTestUtils: OrderInventoryTestUtils

    @Inject
    private lateinit var brandOrderCanceller: BrandOrderCanceller

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var sampleTestUtils: SampleTestUtils

    @Inject
    private lateinit var orderEventPublisherFactory: OrderEventPublisher.Factory

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var adminUser: AdminUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand.token!!)
        retailerUser = retailerUserTesterFactory.signUp()
        adminUser = adminUserTesterFactory.getOrCreateDefault()
    }

    @Test
    @RunJobs
    fun `inventory is updated when there are multiple order items with the same product option token`() {
        val customization = ProductCustomization(
            instructions = "Name here",
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
            additionalCharges = listOf(
                ProductCustomizationAdditionalCharge(
                    geoConstraint = USA_GEOCONSTRAINT,
                    additionalCharge = moneyOf(0, USD),
                ),
            ),
        )

        val customizedProduct = productBuilderProvider.get()
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("val", "1")),
                    availableUnits = 10,
                ),
            )
            .addProductCustomization(customization)
            .setUnitMultiplier(1)
            .build(brand)

        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = customizedProduct.token!!.toToken(),
            productOptionToken = customizedProduct.options.single().token!!.toToken(),
            onHandQuantity = InventoryQuantity.Quantity(10L),
        )

        retailerUser.addToCartWithCustomizationV2(
            customizationValue = "Kittens are cute!",
            cases = 1,
            product = customizedProduct,
        )
        retailerUser.addToCartWithCustomizationV2(
            customizationValue = "Loggerheads!",
            cases = 1,
            product = customizedProduct,
        )
        retailerUser.submitOrder()

        // both order items have the same product option associated with them
        // so their inventory is tracked by the same product option
        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = customizedProduct.options.single().token!!.toToken(),
            expectedOnHandUnits = 10L,
            expectedCommittedUnits = 2L,
            expectedAvailableUnits = 8L,
        )
    }

    @Test
    @RunJobs
    fun `check that product quantity is updated when order submitted and canceled`() {
        val product = productBuilderProvider.get()
            .setUnitMultiplier(10)
            .build(brand)

        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = product.token!!.toToken(),
            productOptionToken = product.options.single().token!!.toToken(),
            onHandQuantity = InventoryQuantity.Quantity(100L),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = product.options.single().token!!.toToken(),
            expectedOnHandUnits = 100L,
            expectedAvailableUnits = 100L,
        )

        val submitOrderResponse = retailerUser.submitOrder(product).ordersResponse
        assertThat(submitOrderResponse.products).hasSize(1)

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = product.options.single().token!!.toToken(),
            expectedOnHandUnits = 100L,
            expectedCommittedUnits = 10L,
            expectedAvailableUnits = 90L,
        )

        retailerUser.cancelBrandOrder(
            submitOrderResponse.orders.single().brandOrders.single().token!!,
            CancelBrandOrderRequest(reason = BrandOrder.CancelReason.CHEAPER_ELSEWHERE),
        )
        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = product.options.single().token!!.toToken(),
            expectedOnHandUnits = 100L,
            expectedCommittedUnits = 0L,
            expectedAvailableUnits = 100L,
        )
    }

    @Test
    @RunJobs
    fun `publishes adjust committed inventory job when order is submitted`() {
        val product = productBuilderProvider.get()
            .setUnitMultiplier(10)
            .build(brand)

        retailerUser.submitOrder(2, product)

        val publishedJob = jobPublisher.lastPublishedJob<AdjustProductInventoryJob>()
        with(publishedJob) {
            assertThat(productToken.id).isEqualTo(product.token!!)
            assertThat(adjustments).singleElement()
                .isEqualTo(committedAdjustment(product.options.single().token, 20L)) // 2 cases of 10
            assertThat(changeSource?.createdWith).isEqualTo(Product.CreatedWith.ORDER_MANAGEMENT)
            assertThat(changeSource?.createdBy).isNull()
            assertThat(changeSource?.createdByUserToken).isNull()
            assertThat(changeSource?.createdWithApiPartnerToken).isNull()
        }
    }

    @Test
    @RunJobs
    fun `publish adjust committed inventory job for unfulfilled brand order if order item is canceled`() {
        val product = productBuilderProvider.get().build(brand)

        val ordersResponse = retailerUser.submitOrder(2, product)
        ordersResponse.advanceToProcessing()

        jobPublisher.takePublishedJobs<AdjustProductInventoryJob>()

        assertThat(ordersResponse.getBrandOrder().fulfillmentState).isEqualTo(UNFULFILLED)

        cancelOneUnitOfOrderItem(ordersResponse)

        val publishedJob = jobPublisher.lastPublishedJob<AdjustProductInventoryJob>()
        with(publishedJob) {
            assertThat(productToken.id).isEqualTo(product.token!!)
            assertThat(adjustments).singleElement().isEqualTo(committedAdjustment(product.options.single().token, -1))
            assertThat(changeSource?.createdWith).isEqualTo(Product.CreatedWith.ORDER_MANAGEMENT)
            assertThat(changeSource?.createdBy).isNull()
            assertThat(changeSource?.createdByUserToken).isNull()
            assertThat(changeSource?.createdWithApiPartnerToken).isNull()
        }
    }

    @Test
    @RunJobs
    fun `adjust on hand inventory for fulfilled brand order if order item is canceled`() {
        val product = productBuilderProvider.get()
            .setUnitMultiplier(10)
            .build(brand)
        val productOptionToken = product.getDefaultOption().token!!.toToken<PRODUCT_OPTION>()

        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = product.token!!.toToken(),
            productOptionToken = productOptionToken,
            onHandQuantity = InventoryQuantity.Quantity(100L),
        )

        val ordersResponse = retailerUser.submitOrder(2, product)
        ordersResponse.advanceToProcessing()

        brandUser.createOrUpdateShipments(ordersResponse.getBrandOrderToken(), Shipment(brandPrice = FaireMoney(1_00L, "USD")))
        assertThat(ordersResponse.getBrandOrder().fulfillmentState).isEqualTo(FULFILLED)

        transactor.callReplicaReadOnly { session ->
            val dbOnHandInventory = ProductOptionInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(dbOnHandInventory.replicatedOnHandUnits).isQuantity(80L)
        }

        jobPublisher.takePublishedJobs<AdjustProductInventoryJob>()

        cancelOneUnitOfOrderItem(ordersResponse)

        assertThat(jobPublisher.takePublishedJobs<AdjustProductInventoryJob>()).singleElement()
            .satisfies { job ->
                // Cancelling an item adds one to the on-hand quantity
                assertThat(job.adjustments).singleElement().isEqualTo(onHandAdjustment(productOptionToken.id, +1))
                assertThat(job.changeSource?.createdWith).isEqualTo(Product.CreatedWith.ORDER_MANAGEMENT)
                assertThat(job.changeSource?.createdBy).isNull()
                assertThat(job.changeSource?.createdByUserToken).isNull()
                assertThat(job.changeSource?.createdWithApiPartnerToken).isNull()
            }

        transactor.callPrimaryReadOnly { session ->
            val dbOnHandInventory = ProductOptionInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(dbOnHandInventory.replicatedOnHandUnits).isQuantity(81L)
        }
    }

    @Test
    @RunJobs
    fun `adjust inventory for backorder if order item is canceled`() {
        val product = productBuilderProvider.get()
            .setUnitMultiplier(10)
            .build(brand)

        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = product.token!!.toToken(),
            productOptionToken = product.options.single().token!!.toToken(),
            onHandQuantity = InventoryQuantity.Quantity(100L),
        )

        val ordersResponse = retailerUser.submitOrder(2, product)
        val brandOrder = ordersResponse.getBrandOrder()

        brandUser.updateOrderItemAvailability(
            brandOrderToken = brandOrder.token!!,
            orderItemToken = brandOrder.orderItems.single().token!!,
            availableQuantity = 8, // 12 were backordered
            backorderedUntilDate = clock.currentDateTime().plusDays(7).millis,
            isDiscontinued = false,
        )

        val backorder = ordersResponse.getBrandOrders()
            .single { it.state == BrandOrder.State.PENDING_RETAILER_CONFIRMATION }
        retailerUser.confirmBackorderedOrder(backorder)

        jobPublisher.takePublishedJobs<AdjustProductInventoryJob>()

        adminUser.cancelItems(
            brandOrderToken = backorder.token!!,
            request = CancelBrandOrderItemsRequest(
                items = listOf(
                    CancelBrandOrderItemsRequest.Item(
                        orderItemToken = backorder.orderItems.single().token,
                        quantity = 1,
                        reason = OrderItemCancelReason.CHANGED_MY_MIND,
                        note = "Retailer changed their mind",
                    ),
                ),
            ),
        )

        val publishedJob = jobPublisher.lastPublishedJob<AdjustProductInventoryJob>()
        with(publishedJob) {
            assertThat(productToken.id).isEqualTo(product.token!!)
            assertThat(adjustments).singleElement().isEqualTo(committedAdjustment(product.options.single().token, -1))
            assertThat(changeSource?.createdWith).isEqualTo(Product.CreatedWith.ORDER_MANAGEMENT)
            assertThat(changeSource?.createdBy).isNull()
            assertThat(changeSource?.createdByUserToken).isNull()
            assertThat(changeSource?.createdWithApiPartnerToken).isNull()
        }
    }

    @Test
    @RunJobs
    fun `do not deduct committed inventory for order item pending retailer confirmation`() {
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .build(brand)
        val productOptionToken = product.getDefaultOption().token!!.toToken<PRODUCT_OPTION>()

        val ordersResponse = retailerUser.submitOrder(6, product)
        val brandOrder = ordersResponse.getBrandOrder()

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedCommittedUnits = 6L,
        )

        brandUser.updateOrderItemAvailability(
            brandOrderToken = brandOrder.token!!,
            orderItemToken = brandOrder.orderItems.single().token!!,
            availableQuantity = 4, // 2 were backordered
            backorderedUntilDate = clock.currentDateTime().plusDays(7).millis,
            isDiscontinued = false,
        )

        val orderPendingConfirmation = ordersResponse.getBrandOrders()
            .single { it.state == BrandOrder.State.PENDING_RETAILER_CONFIRMATION }

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 4L,
            expectedCommittedUnits = 4L,
            expectedAvailableUnits = 0L,
        )

        // Simulate cancellation due to being stuck in pending retailer confirmation
        transactor.callPrimary { session ->
            val dbBrandOrder = BrandOrderQueries.findByToken(session, orderPendingConfirmation.token!!)
            brandOrderCanceller.unsafeCancel(
                session = session,
                dbBrandOrder = dbBrandOrder,
                cancelingUserId = null,
                reason = BrandOrder.CancelReason.STUCK_PENDING_RETAILER_CONFIRMATION,
                externalTaxRateInfo = ExternalTaxRateInfo.NotApplicable,
            )
        }

        // No change in inventory
        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 4L,
            expectedCommittedUnits = 4L,
            expectedAvailableUnits = 0L,
        )
    }

    @Test
    @RunJobs
    fun `does not adjust committed inventory when canceled pending item was previously released with the event field on`() {
        settingsMutator.writeSingleValue(USE_BRAND_ORDER_EVENT_COMMITTED_INVENTORY_FIELD_261022, true)

        assertThat(cancelPendingItemWithCommittedInventoryPreviouslyReleased(cases = 3L).publishedJobs).isEmpty()
    }

    @Test
    @RunJobs
    fun `deducts committed inventory when canceled pending item was previously released with the event field off`() {
        settingsMutator.writeSingleValue(USE_BRAND_ORDER_EVENT_COMMITTED_INVENTORY_FIELD_261022, false)

        val canceledItem = cancelPendingItemWithCommittedInventoryPreviouslyReleased(cases = 3L)

        assertThat(canceledItem.publishedJobs).singleElement().satisfies { job ->
            assertThat(job.adjustments).singleElement()
                .isEqualTo(committedAdjustment(canceledItem.productOptionToken.id, -3L))
        }
    }

    @Test
    @RunJobs
    fun `does not restock canceled items only if doNotRestockItems is true, otherwise restocks`() {
        val product = setUpInventoryStockoutLogicTest(availableAndOnHandInventory = 8L)

        // doNotRestock == false
        submitAndCancelBrandOrder(
            cases = 7L,
            product = product,
            doNotRestockItems = false,
        )
        assertCanceledItemsRestocked(product.options.first().token!!.toToken(), 8L)

        // doNotRestock == true. This behaviour is correct according to our product spec but likely not the most accurate
        // in terms of the brand's true inventory count. Going with this behaviour for now in the spirit of testing stockout
        // controls in a fast way and adapting as we get customer feedback
        submitAndCancelBrandOrder(
            cases = 7L,
            product = product,
            doNotRestockItems = true,
        )
        assertCanceledItemsNotRestocked(product.options.first().token!!.toToken(), 8L, 7L)
    }

    @Test
    @RunJobs
    fun `passes ORDER_MANAGEMENT change source when doNotRestockItems is true`() {
        val product = setUpInventoryStockoutLogicTest(availableAndOnHandInventory = 8L)

        val orderTester = retailerUser.submitOrder(7L, product)
        val brandOrder = orderTester.getBrandOrder()
        orderTester.advanceToBrandContacted()

        jobPublisher.takePublishedJobs<AdjustProductInventoryJob>()

        brandUser.cancelBrandOrder(
            brandOrderToken = brandOrder.token!!,
            reason = BrandOrder.CancelReason.RETAILER_NOT_GOOD_FIT,
            doNotRestockItems = true,
        )

        val publishedJob = jobPublisher.lastPublishedJob<AdjustProductInventoryJob>()
        with(publishedJob) {
            assertThat(productToken.id).isEqualTo(product.token!!)
            assertThat(changeSource?.createdWith).isEqualTo(Product.CreatedWith.ORDER_MANAGEMENT)
            assertThat(changeSource?.createdBy).isNull()
            assertThat(changeSource?.createdByUserToken).isNull()
            assertThat(changeSource?.createdWithApiPartnerToken).isNull()
        }
    }

    @Test
    @RunJobs
    fun `restores inventory when a fulfilled sample order is canceled together with its shipments`() {
        settingsMutator.writeSingleValue(ENABLE_SWF_CANCELLATION, true)

        val sampleRetailerUser = retailerUserTesterFactory.signUp { linkCard() }
        val sampleProduct = sampleTestUtils.createProductForSampleTestScenario(brandUser)
        val productOptionToken = sampleProduct.getDefaultOption().token!!.toToken<PRODUCT_OPTION>()

        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = sampleProduct.token!!.toToken(),
            productOptionToken = productOptionToken,
            onHandQuantity = InventoryQuantity.Quantity(10L),
        )

        val ordersResponse = sampleTestUtils.createSampleBrandOrder(sampleRetailerUser, brandUser, sampleProduct)
        assertThat(ordersResponse.getBrandOrder().isSampleOrder).isTrue()

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 10L,
            expectedCommittedUnits = 1L,
            expectedAvailableUnits = 9L,
        )

        adminUser.advanceAllBrandOrdersTo(ordersResponse, BrandOrder.State.PROCESSING)
        brandUser.createOrUpdateShipments(
            brandOrderToken = ordersResponse.getBrandOrderToken(),
            shipment = Shipment(brandPrice = FaireMoney(1_00L, "USD")),
        )
        assertThat(ordersResponse.getBrandOrder().fulfillmentState).isEqualTo(FULFILLED)

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 9L,
            expectedCommittedUnits = 0L,
            expectedAvailableUnits = 9L,
        )

        // Canceling a sample order with shipments first cancels the shipments, which reverts the fulfillment state
        // to UNFULFILLED before the items are canceled in the same transaction (FD-355658)
        brandOrderCanceller.cancel(
            brandOrderTokens = listOf(ordersResponse.getBrandOrderToken().toToken()),
            reason = BrandOrder.CancelReason.OTHER,
            note = "Canceling fulfilled sample order",
            doNotRestockItems = true,
        )

        assertThat(ordersResponse.getBrandOrder().state).isEqualTo(BrandOrder.State.CANCELED)
        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 10L,
            expectedCommittedUnits = 0L,
            expectedAvailableUnits = 10L,
        )
    }

    @Test
    @RunJobs
    fun `tester does not allocate committed inventory`() {
        val productWithTester = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setTesterPrice(moneyOf(15_00, USD))
            .setProductAndOptionPrice(wholesalePriceUsdCents = 20_00, retailPriceUsdCents = 35_00)
            .build(brand)
        val productWithTesterOptionToken = productWithTester.getDefaultOption().token!!.toToken<PRODUCT_OPTION>()

        // Places 10 units of product with tester
        val brandOrder = retailerUser.submitOrder(10, productWithTester).getBrandOrder()

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productWithTesterOptionToken,
            expectedCommittedUnits = 10L,
        )

        adminUser.cancelWholeBrandOrder(brandOrder)

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productWithTesterOptionToken,
            expectedCommittedUnits = 0L,
        )
    }

    private fun cancelPendingItemWithCommittedInventoryPreviouslyReleased(cases: Long): CanceledPendingItem {
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .build(brand)
        val orderItemToken = retailerUser.submitOrder(cases, product).getOrderItem().token!!.toToken<ORDER_ITEM>()

        jobPublisher.takePublishedJobs<AdjustProductInventoryJob>()

        transactor.callPrimary { session ->
            session.update(
                OrderItemQueries.findByToken(session, orderItemToken)
                    .setNonCanceledState(OrderItem.State.PENDING_RETAILER_CONFIRMATION),
            )
            orderEventPublisherFactory.get()
                .orderItemCanceled(orderItemToken, committedInventoryPreviouslyReleased = true)
                .publish()
        }

        return CanceledPendingItem(
            productOptionToken = product.getDefaultOption().token!!.toToken(),
            publishedJobs = jobPublisher.takePublishedJobs<AdjustProductInventoryJob>(),
        )
    }

    private data class CanceledPendingItem(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val publishedJobs: List<AdjustProductInventoryJob>,
    )

    private fun setUpInventoryStockoutLogicTest(availableAndOnHandInventory: Long): Product {
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .build(brand)

        serviceEventFixture.resetOnHandInventory(
            brandToken = brand.token!!.toToken(),
            productToken = product.token!!.toToken(),
            productOptionToken = product.options.single().token!!.toToken(),
            onHandQuantity = InventoryQuantity.Quantity(availableAndOnHandInventory),
        )

        return product
    }

    private fun submitAndCancelBrandOrder(
        cases: Long,
        product: Product,
        doNotRestockItems: Boolean = false,
    ) {
        val orderTester = retailerUser.submitOrder(cases, product)
        val brandOrder = orderTester.getBrandOrder()
        orderTester.advanceToBrandContacted()
        brandUser.cancelBrandOrder(
            brandOrderToken = brandOrder.token!!,
            reason = BrandOrder.CancelReason.RETAILER_NOT_GOOD_FIT,
            doNotRestockItems = doNotRestockItems,
        )
    }

    private fun assertCanceledItemsNotRestocked(
        productOptionToken: Token<PRODUCT_OPTION>,
        startingInventory: Long,
        orderQuantity: Long,
    ) {
        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = startingInventory - orderQuantity,
            expectedCommittedUnits = 0,
            expectedAvailableUnits = startingInventory - orderQuantity,
        )
    }

    private fun assertCanceledItemsRestocked(
        productOptionToken: Token<PRODUCT_OPTION>,
        startingInventory: Long,
    ) {
        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = startingInventory,
            expectedCommittedUnits = 0,
            expectedAvailableUnits = startingInventory,
        )
    }

    private fun cancelOneUnitOfOrderItem(ordersResponse: OrdersResponseTester) {
        adminUser.cancelItems(
            brandOrderToken = ordersResponse.getBrandOrderToken(),
            request = CancelBrandOrderItemsRequest(
                items = listOf(
                    CancelBrandOrderItemsRequest.Item(
                        orderItemToken = ordersResponse.getOrderItem().token,
                        quantity = 1,
                        reason = OrderItemCancelReason.BRAND_REJECTED,
                        note = "Brand rejected this order item",
                    ),
                ),
            ),
        )
    }

    private fun committedAdjustment(
        productOptionToken: String?,
        committedQuantity: Long,
    ): InventoryServiceClient.OptionAdjustment {
        return InventoryServiceClient.OptionAdjustment(
            productOptionToken = productOptionToken!!.toToken(),
            onHandAdjustment = null,
            committedAdjustment = InventoryAdjustment.Adjustment(committedQuantity),
            inventoryLocationToken = brandLocationToken(),
        )
    }

    private fun onHandAdjustment(
        productOptionToken: String?,
        onHandAdjustment: Long,
    ): InventoryServiceClient.OptionAdjustment {
        return InventoryServiceClient.OptionAdjustment(
            productOptionToken = productOptionToken!!.toToken(),
            onHandAdjustment = InventoryAdjustment.Adjustment(onHandAdjustment),
            committedAdjustment = null,
            inventoryLocationToken = brandLocationToken(),
        )
    }

    private fun brandLocationToken(): Token<INVENTORY_LOCATION> = transactor.callReplicaReadOnly { session ->
        InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
            session = session,
            brandToken = brand.token!!.toToken(),
            managedBy = InventoryLocationManagedBy.BRAND,
        )!!.token
    }
}
