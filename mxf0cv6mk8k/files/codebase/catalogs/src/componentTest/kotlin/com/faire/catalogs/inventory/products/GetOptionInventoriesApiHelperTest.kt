package com.faire.catalogs.inventory.products

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.setTimeForPreorderDates
import com.faire.products.createAdminDelistedProduct
import com.faire.products.inventory.InventoryAdjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.GetOptionInventoriesRequest
import com.faire.proto.data.GetOptionInventoriesRequest.State.LOW_ACTIVITY_PRODUCTS
import com.faire.proto.data.GetOptionInventoriesResponse
import com.faire.proto.data.Image
import com.faire.proto.data.InventoryLocation
import com.faire.proto.data.InventoryQuantity.Type
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.retailers.createEventSubscription
import com.faire.retailers.updateEventSubscription
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class GetOptionInventoriesApiHelperTest {
    @MiskTestModule
    private val module = OptionInventoryComponentTestModule

    @Inject
    private lateinit var fixture: OptionInventoryComponentTestFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var localInventoryServiceClient: LocalInventoryServiceClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = fixture.seedBrandAndSignIn()
    }

    @Test
    fun `brand can fetch product option inventories when one product has multiple options`() {
        val colorProduct = productBuilderProvider.get()
            .setName("product1")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("color", "Red")),
                        lifecycleState = PUBLISHED,
                        brandCode = "RED",
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("color", "Blue")),
                        lifecycleState = PUBLISHED,
                        brandCode = "BLUE",
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("color", "Yellow")),
                        lifecycleState = PUBLISHED,
                        brandCode = "YELLOW",
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("color", "Black")),
                        lifecycleState = PUBLISHED,
                        brandCode = "BLACK",
                    ),
                ),
            ).build(brand)

        // product options are sorted by names by default
        val chunkedList = (colorProduct.options).toList().sortedBy { it.name }.chunked(2)

        var request: GetOptionInventoriesRequest? = GetOptionInventoriesRequest(RequestPaginationData(1L, 2))
        for (index in chunkedList.indices) {
            with(fixture.getOptionInventories(request!!)) {
                val pageData = this.paginationData
                val options = this.options
                request = this.nextRequest

                assertThat(options.map { it.token }).containsExactlyElementsOf(chunkedList[index].map { it.token })
                assertThat(pageData?.pageCount).isEqualTo(2)
                assertThat(pageData?.totalResults).isEqualTo(4)
            }
        }
        assertThat(request).isNull()
    }

    @Test
    fun `brand can see product details for each option`() {
        (0..9).map { idx ->
            productBuilderProvider.get()
                .setName("p$idx")
                .setUnitMultiplier(4)
                .setMinOrderQuantity(if (idx > 4) 8 else 4)
                .setAllowSalesWhenOutOfStock(idx % 2 == 0)
                .setAvailableUnits(if (idx > 4) 10 else null)
                .build(brand)
        }

        with(fixture.getOptionInventories()) {
            for ((i, option) in options.withIndex()) assertThat(option.productName).isEqualTo("p$i")
            for ((i, option) in options.withIndex()) assertThat(option.allowSalesWhenOutOfStock).isEqualTo(i % 2 == 0)
            assertThat(options.subList(0, 4).map { it.minInStockLevel }).allMatch { it == 4L }
            assertThat(options.subList(5, 9).map { it.minInStockLevel }).allMatch { it == 8L }
            assertThat(options.subList(0, 4).map { it.availableUnits }).allMatch { it == null }
            assertThat(options.subList(5, 9).map { it.availableUnits }).allMatch { it == 10L }
            assertThat(options.map { it.brandAvailability }).allMatch { it == Product.BrandAvailability.IN_STOCK }
        }
    }

    @Test
    fun `brand can see the demand for out of stock product variants`() {
        val product = fixture.createTestProduct(brand)
        val redOptionToken = product.options.single { it.name == "Red" }.token!!.toToken<PRODUCT_OPTION>()
        val yellowOptionToken = product.options.single { it.name == "Yellow" }.token!!.toToken<PRODUCT_OPTION>()
        val retailerUser = Token.generate<USER>()
        val retailerUser2 = Token.generate<USER>()
        val redOptionSubscription = serviceEventFixture.createEventSubscription(
            eventIdentifier = redOptionToken,
            recipientIdentifier = retailerUser,
        )
        val redOptionSubscription2 = serviceEventFixture.createEventSubscription(
            eventIdentifier = redOptionToken,
            recipientIdentifier = retailerUser2,
        )
        val yellowOptionSubscription = serviceEventFixture.createEventSubscription(
            eventIdentifier = yellowOptionToken,
            recipientIdentifier = retailerUser,
        )
        val yellowOptionSubscription2 = serviceEventFixture.createEventSubscription(
            eventIdentifier = yellowOptionToken,
            recipientIdentifier = retailerUser2,
        )
        // The following should have no impact since it is product token
        serviceEventFixture.createEventSubscription(
            eventIdentifier = product.token!!.toToken<PRODUCT>(),
            recipientIdentifier = retailerUser,
        )

        with(fixture.getOptionInventories()) {
            assertThat(redOption().backInStockSubscriptionCount).isEqualTo(2)
            assertThat(yellowOption().backInStockSubscriptionCount).isEqualTo(2)
        }

        // retailerUser unsubscribes from product
        serviceEventFixture.updateEventSubscription(
            eventIdentifier = redOptionSubscription.eventIdentifier.toToken<PRODUCT_OPTION>(),
            recipientIdentifier = redOptionSubscription.recipientIdentifier.toToken<USER>(),
        ) { it.copy(deletedByRecipient = true) }
        serviceEventFixture.updateEventSubscription(
            eventIdentifier = yellowOptionSubscription.eventIdentifier.toToken<PRODUCT_OPTION>(),
            recipientIdentifier = yellowOptionSubscription.recipientIdentifier.toToken<USER>(),
        ) { it.copy(deletedByRecipient = true) }

        with(fixture.getOptionInventories()) {
            assertThat(redOption().backInStockSubscriptionCount).isEqualTo(1)
            assertThat(yellowOption().backInStockSubscriptionCount).isEqualTo(1)
        }

        // retailerUser2 unsubscribes from product
        serviceEventFixture.updateEventSubscription(
            eventIdentifier = redOptionSubscription2.eventIdentifier.toToken<PRODUCT_OPTION>(),
            recipientIdentifier = redOptionSubscription2.recipientIdentifier.toToken<USER>(),
        ) { it.copy(deletedByRecipient = true) }
        serviceEventFixture.updateEventSubscription(
            eventIdentifier = yellowOptionSubscription2.eventIdentifier.toToken<PRODUCT_OPTION>(),
            recipientIdentifier = yellowOptionSubscription2.recipientIdentifier.toToken<USER>(),
        ) { it.copy(deletedByRecipient = true) }

        with(fixture.getOptionInventories()) {
            assertThat(redOption().backInStockSubscriptionCount).isEqualTo(0)
            assertThat(yellowOption().backInStockSubscriptionCount).isEqualTo(0)
        }

        // retailerUser2 resubscribes to product
        serviceEventFixture.createEventSubscription(
            eventIdentifier = redOptionToken,
            recipientIdentifier = retailerUser2,
        )

        assertThat(fixture.getOptionInventories().redOption().backInStockSubscriptionCount).isEqualTo(1)
    }

    @Test
    fun `demand for out of stock product count becomes 0 when catalogs is notified of completed subscriptions`() {
        val product = fixture.createTestProduct(brand)

        val redOptionToken = product.options.single { it.name == "Red" }.token!!.toToken<PRODUCT_OPTION>()
        // create back in stock subscriptions for two different retailers
        val subscription = serviceEventFixture.createEventSubscription(
            eventIdentifier = redOptionToken,
            recipientIdentifier = Token.generate<USER>(),
        )
        val subscription2 = serviceEventFixture.createEventSubscription(
            eventIdentifier = redOptionToken,
            recipientIdentifier = Token.generate<USER>(),
        )

        assertThat(fixture.getOptionInventories().redOption().backInStockSubscriptionCount).isEqualTo(2)

        // backend owns the act of completing the subscriptions, so we simulate
        // the result
        serviceEventFixture.updateEventSubscription(
            eventIdentifier = subscription.eventIdentifier.toToken<PRODUCT_OPTION>(),
            recipientIdentifier = subscription.recipientIdentifier.toToken<USER>(),
        ) { it.copy(completedAt = clock.currentDateTime()) }
        serviceEventFixture.updateEventSubscription(
            eventIdentifier = subscription2.eventIdentifier.toToken<PRODUCT_OPTION>(),
            recipientIdentifier = subscription2.recipientIdentifier.toToken<RETAILER>(),
        ) { it.copy(completedAt = clock.currentDateTime()) }

        assertThat(fixture.getOptionInventories().redOption().backInStockSubscriptionCount).isEqualTo(0)
    }

    @Test
    fun `brand can filter options by searching for name and sku`() {
        productBuilderProvider.get()
            .setName("candle")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("Color", "Red")),
                        brandCode = "C-123",
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("Color", "Blue")),
                        brandCode = "C-456",
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("Color", "Green")),
                        brandCode = "C-789",
                    ),
                ),
            )
            .build(brand)

        productBuilderProvider.get()
            .setName("mug")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("Color", "Red")),
                        brandCode = "M-456",
                    ),
                ),
            )
            .build(brand)

        with(fixture.getOptionInventories(query = "red")) {
            assertThat(options).hasSize(2)
            assertThat(options.map { it.brandCode }).containsExactlyInAnyOrder("C-123", "M-456")
        }

        with(fixture.getOptionInventories(query = "cand")) {
            assertThat(options).hasSize(3)
            assertThat(options.map { it.brandCode }).containsExactlyInAnyOrder("C-123", "C-456", "C-789")
        }

        with(fixture.getOptionInventories(query = "456")) {
            assertThat(options).hasSize(2)
            assertThat(options.map { it.brandCode }).containsExactlyInAnyOrder("C-456", "M-456")
        }

        assertThat(fixture.getOptionInventories(query = " M-4  ").options.single().brandCode).isEqualTo("M-456")

        assertThat(fixture.getOptionInventories(query = " ").options).hasSize(4)
    }

    @Test
    fun `requesting the low activity products count key as a state is rejected`() {
        assertThatThrownBy {
            fixture.getOptionInventories(state = LOW_ACTIVITY_PRODUCTS)
        }.isBadRequest()
    }

    @Test
    fun `returns the brand's inventory locations even when no option is on the page`() {
        val faireLocationToken = transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brand.token,
                brandShippingOriginToken = Token.generate(),
                displayName = "Faire warehouse",
                managedBy = InventoryLocationManagedBy.FAIRE,
            ).token
        }

        val response = fixture.getOptionInventories()
        assertThat(response.options).isEmpty()
        with(response.inventoryLocations.single { it.inventoryLocationToken == faireLocationToken.id }) {
            assertThat(displayName).isEqualTo("Faire warehouse")
            assertThat(managedBy).isEqualTo(InventoryLocation.ManagedBy.FAIRE)
        }
    }

    @Test
    fun `returns no inventory locations when multi-location is off for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false, brand.token.id)

        assertThat(fixture.getOptionInventories().inventoryLocations).isEmpty()
    }

    @Test
    fun `can get on hand and committed inventory`() {
        val product = productBuilderProvider.get().setUnitMultiplier(1).build(brand)

        localInventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = "i_000",
            productToken = product.token!!.toToken(),
            adjustments = listOf(
                InventoryServiceClient.OptionAdjustment(
                    productOptionToken = product.options.single().token!!.toToken(),
                    onHandAdjustment = null,
                    committedAdjustment = InventoryAdjustment.Adjustment(+8),
                ),
            ),
            changeSource = null,
        )

        with(fixture.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.type).isEqualTo(Type.UNTRACKED)
            assertThat(committedQuantity!!.quantity).isEqualTo(8)
            assertThat(availableQuantity!!.type).isEqualTo(Type.UNTRACKED)
            assertThat(availableUnits).isNull() // Untracked
        }

        fixture.resetOnHand(product.token!!, product.options.first().token!!, InventoryQuantity.Quantity(20))

        with(fixture.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(20)
            assertThat(committedQuantity!!.quantity).isEqualTo(8)
            assertThat(availableQuantity!!.quantity).isEqualTo(12)
            assertThat(availableUnits).isEqualTo(12)
        }
    }

    @Test
    fun `get option inventory endpoint filters out delisted products`() {
        val delistedProduct = productBuilderProvider.get().setName("Delisted").build(brand)
        val relistedProduct = productBuilderProvider.get().setName("Relisted").build(brand)
        val publishedProduct = fixture.createTestProduct(brand)

        val adminUserToken = Token.generate<USER>()

        // TODO(FD-275703): Delist product rather than replicate it
        serviceEventFixture.createAdminDelistedProduct(
            productToken = delistedProduct.token!!.toToken(),
            brandToken = brand.token,
            delistedByUserToken = adminUserToken,
            delistReason = DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
            delistComment = "Delist for good",
        )
        serviceEventFixture.createAdminDelistedProduct(
            productToken = relistedProduct.token!!.toToken(),
            brandToken = brand.token,
            delistedByUserToken = adminUserToken,
            delistReason = DelistedProduct.Reason.MISPRICED_RESOLD_PRODUCT,
            delistComment = "Delist for now",
            relistedByUserToken = adminUserToken,
            relistedAt = clock.currentDateTime(),
            relistComment = "Relist! you did good.",
        )

        val inventories = fixture.getOptionInventories().options
        assertThat(inventories.firstOrNull { it.productToken == delistedProduct.token }).isNull()
        assertThat(inventories.firstOrNull { it.productToken == relistedProduct.token }).isNotNull()
        assertThat(inventories.count { it.productToken == publishedProduct.token }).isEqualTo(publishedProduct.options.size)
    }

    @Test
    fun `brand can see lifecycle state for each product option`() {
        productBuilderProvider.get()
            .setName("multi_lifecycle_product")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("state", "published")),
                        lifecycleState = PUBLISHED,
                        brandCode = "1",
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("state", "unpublished")),
                        lifecycleState = UNPUBLISHED,
                        brandCode = "2",
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("state", "soft_deleted")),
                        lifecycleState = SOFT_DELETED,
                        brandCode = "3",
                    ),
                ),
            )
            .build(brand)

        productBuilderProvider.get()
            .setName("single_published_product")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("type", "standard")),
                        lifecycleState = PUBLISHED,
                        brandCode = "4",
                    ),
                ),
            )
            .build(brand)

        with(fixture.getOptionInventories()) {
            // Should have 3 options total (soft deleted is filtered out from results, but we're testing the ones that are returned)
            assertThat(options).hasSize(3)

            val publishedOption = options.single { it.brandCode == "1" }
            assertThat(publishedOption.lifecycleState).isEqualTo(PUBLISHED)

            val unpublishedOption = options.single { it.brandCode == "2" }
            assertThat(unpublishedOption.lifecycleState).isEqualTo(UNPUBLISHED)

            val standardOption = options.single { it.brandCode == "4" }
            assertThat(standardOption.lifecycleState).isEqualTo(PUBLISHED)
        }
    }

    @Test
    fun `fetch inventory endpoint returns option best image`() {
        productBuilderProvider.get()
            .setName("product with options")
            .setImages(listOf(Image(url = "https://example.com/one.jpg", type = Image.Type.HERO)))
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("state", "published")),
                        lifecycleState = PUBLISHED,
                        brandCode = "1",
                        images = listOf(Image(url = "https://example.com/option1.jpg")),
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("state", "unpublished")),
                        lifecycleState = UNPUBLISHED,
                        brandCode = "2",
                        images = listOf(Image(url = "https://example.com/option2.jpg")),
                    ),
                ),
            )
            .build(brand)

        with(fixture.getOptionInventories()) {
            val publishedOption = options.single { it.brandCode == "1" }
            assertThat(publishedOption.image).isNotNull()
            assertThat(publishedOption.image!!.url).isEqualTo("https://example.com/option1.jpg")

            val unpublishedOption = options.single { it.brandCode == "2" }
            assertThat(unpublishedOption.image).isNotNull()
            assertThat(unpublishedOption.image!!.url).isEqualTo("https://example.com/option2.jpg")
        }
    }

    @Test
    fun `brand can see orderability information for product options`() {
        productBuilderProvider.get()
            .setName("immediate_product")
            .addOrderabilityProductOption(
                listOf(ProductVariation("Size", "L")),
                ProductOption.OrderabilityType.IMMEDIATE,
            ).build(brand)

        productBuilderProvider.get()
            .setName("preorder_product")
            .setExpectedShipDate(clock.currentDateTime().plusDays(30).millis)
            .addOrderabilityProductOption(
                listOf(ProductVariation("Size", "L")),
                ProductOption.OrderabilityType.PREORDER,
            ).build(brand)

        productBuilderProvider.get()
            .setName("backordered_product")
            .setBackorderedUntilDate(clock.currentDateTime().plusDays(10).millis)
            .build(brand)

        with(fixture.getOptionInventories()) {
            val immediateOption = options.single { it.productName == "immediate_product" }
            assertThat(immediateOption.orderabilityType).isEqualTo(ProductOption.OrderabilityType.IMMEDIATE)
            assertThat(immediateOption.expectedShipDate).isNull()
            assertThat(immediateOption.backorderedUntilDate).isNull()

            val preorderOption = options.single { it.productName == "preorder_product" }
            assertThat(preorderOption.orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)
            assertThat(preorderOption.expectedShipDate).isEqualTo(clock.currentDateTime().plusDays(30).setTimeForPreorderDates().millis)
            assertThat(preorderOption.backorderedUntilDate).isNull()

            val backorderedOption = options.single { it.productName == "backordered_product" }
            assertThat(backorderedOption.backorderedUntilDate).isEqualTo(clock.currentDateTime().plusDays(10).millis)
        }
    }

    private fun GetOptionInventoriesResponse.redOption(): GetOptionInventoriesResponse.InventoryProductOption {
        return options.single { it.name == "Red" }
    }

    private fun GetOptionInventoriesResponse.yellowOption(): GetOptionInventoriesResponse.InventoryProductOption {
        return options.single { it.name == "Yellow" }
    }
}
