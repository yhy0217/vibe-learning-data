package com.faire.catalogs.inventory.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.CatalogEventSubscriptionTestScenario
import com.faire.catalogs.inventory.api.ProductOptionInventoryStatus
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.product.getDefaultOption
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.GetOptionInventoriesRequest
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SortOrder
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class GetOptionInventoriesApiHelperSortTest {
    @MiskTestModule
    private val module = OptionInventoryComponentTestModule

    @Inject
    private lateinit var fixture: OptionInventoryComponentTestFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogEventSubscriptionTestScenario: CatalogEventSubscriptionTestScenario.Factory

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = fixture.seedBrandAndSignIn()
    }

    @Test
    fun `brand can sort the search result of product option inventories`() {
        val product1 = productBuilderProvider.get()
            .setName("p1")
            .setBrandCode("p1")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("color", "Red")),
                        lifecycleState = PUBLISHED,
                        brandCode = "apple_red",
                        availableUnits = 10,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("color", "Blue")),
                        lifecycleState = PUBLISHED,
                        brandCode = "Banana_blue",
                        availableUnits = 1,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("color", "Yellow")),
                        lifecycleState = PUBLISHED,
                        brandCode = "cherry_yellow",
                        availableUnits = 5,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("color", "Black")),
                        lifecycleState = PUBLISHED,
                        brandCode = "Damson_black",
                        availableUnits = 15,
                    ),
                ),
            )
            .build(brand)

        val product2 = productBuilderProvider.get()
            .setName("p2")
            .setBrandCode("p2")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("inventory", "3")),
                        lifecycleState = PUBLISHED,
                        brandCode = "3",
                        availableUnits = 50,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("inventory", "2")),
                        lifecycleState = PUBLISHED,
                        availableUnits = 1000,
                        brandCode = "2",
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("inventory", "5")),
                        lifecycleState = PUBLISHED,
                        availableUnits = 952,
                        brandCode = "5",
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation("inventory", "9")),
                        availableUnits = 19,
                        lifecycleState = PUBLISHED,
                        brandCode = "9",
                    ),
                ),
            )
            .build(brand)

        val product3WithoutVariations = productBuilderProvider.get()
            .setAvailableUnits(1)
            .setName("p3")
            .setBrandCode("p3")
            .build(brand)
        val product4WithoutVariations = productBuilderProvider.get()
            .setAvailableUnits(1)
            .setName("p4")
            .setBrandCode(null)
            .build(brand)
        val allOptions =
            product1.options + product2.options + product3WithoutVariations.options + product4WithoutVariations.options

        // sort by available units
        var request: GetOptionInventoriesRequest? = GetOptionInventoriesRequest(
            RequestPaginationData(1L, 3),
            sortBy = GetOptionInventoriesRequest.SortBy.AVAILABLE_UNITS,
            sortOrder = SortOrder.ASC,
        )
        var chunkedList = allOptions.sortedBy { it.availableUnits }.chunked(3)
        for (index in chunkedList.indices) {
            with(fixture.getOptionInventories(request!!)) {
                val pageData = this.paginationData
                val options = this.options
                request = this.nextRequest

                assertThat(options.map { it.name }).containsAll(chunkedList[index].map { it.name })
                assertThat(options.map { it.token }).containsAll(chunkedList[index].map { it.token })
                assertThat(pageData?.pageCount).isEqualTo(4)
                assertThat(pageData?.totalResults).isEqualTo(10)
            }
        }
        assertThat(request).isNull()

        // sort by sku/brandCode descending
        request = GetOptionInventoriesRequest(
            RequestPaginationData(1L, 3),
            sortBy = GetOptionInventoriesRequest.SortBy.SKU,
            sortOrder = SortOrder.DESC,
        )
        chunkedList = allOptions
            .sortedWith(
                nullsLast(compareByDescending<ProductOption> { it.brandCode?.lowercase() })
                    .thenBy { it?.token },
            )
            .chunked(3)
        for (index in chunkedList.indices) {
            with(fixture.getOptionInventories(request!!)) {
                val pageData = this.paginationData
                val options = this.options
                request = this.nextRequest

                assertThat(options.map { it.token }).containsExactlyElementsOf(chunkedList[index].map { it.token })
                assertThat(pageData?.pageCount).isEqualTo(4)
                assertThat(pageData?.totalResults).isEqualTo(10)
            }
        }
        assertThat(request).isNull()

        // sort by name
        // build the order
        val sortByName = product1.options.sortedBy { it.name } +
            product2.options.sortedBy { it.name } +
            product3WithoutVariations.options +
            product4WithoutVariations.options
        chunkedList = sortByName.chunked(3)
        request = GetOptionInventoriesRequest(RequestPaginationData(1L, 3))
        for (index in chunkedList.indices) {
            // product options are sorted by names by default
            with(fixture.getOptionInventories(request!!)) {
                val pageData = this.paginationData
                val options = this.options
                request = this.nextRequest

                assertThat(options.map { it.name }).containsExactlyElementsOf(chunkedList[index].map { it.name })
                assertThat(options.map { it.token }).containsExactlyElementsOf(chunkedList[index].map { it.token })
                assertThat(pageData?.pageCount).isEqualTo(4)
                assertThat(pageData?.totalResults).isEqualTo(10)
            }
        }
        assertThat(request).isNull()
    }

    @Test
    fun `brand can sort by on hand and committed inventory units`() {
        val product1 = productBuilderProvider.get().setUnitMultiplier(1L).setName("p1").build(brand)
        val product2 = productBuilderProvider.get().setUnitMultiplier(1L).setName("p2").build(brand)
        val product3 = productBuilderProvider.get().setUnitMultiplier(1L).setName("p3").build(brand)
        val productOptionToken1 = product1.getDefaultOption().token!!
        val productOptionToken2 = product2.getDefaultOption().token!!
        val productOptionToken3 = product3.getDefaultOption().token!!

        // insert
        fixture.resetOnHand(product1.token!!, productOptionToken1, InventoryQuantity.Quantity(50))
        fixture.resetOnHand(product2.token!!, productOptionToken2, InventoryQuantity.Quantity(40))
        fixture.resetOnHand(product3.token!!, productOptionToken3, InventoryQuantity.Quantity(30))

        val sortByOnHandDescRequest = GetOptionInventoriesRequest(
            paginationData = RequestPaginationData(1L, 3),
            sortBy = GetOptionInventoriesRequest.SortBy.ON_HAND_UNITS,
            sortOrder = SortOrder.DESC,
        )
        assertThat(fixture.getOptionInventories(sortByOnHandDescRequest).options.map { it.token }).containsExactly(
            productOptionToken1,
            productOptionToken2,
            productOptionToken3,
        )

        fixture.resetCommitted(product1.token!!, productOptionToken1, InventoryQuantity.Quantity(1))
        fixture.resetCommitted(product2.token!!, productOptionToken2, InventoryQuantity.Quantity(10))
        fixture.resetCommitted(product3.token!!, productOptionToken3, InventoryQuantity.Quantity(20))

        assertThat(fixture.getOptionInventories(sortByOnHandDescRequest).options.map { it.token }).containsExactly(
            productOptionToken1,
            productOptionToken2,
            productOptionToken3,
        )

        val sortByCommittedDescRequest = GetOptionInventoriesRequest(
            paginationData = RequestPaginationData(1L, 3),
            sortBy = GetOptionInventoriesRequest.SortBy.COMMITTED_UNITS,
            sortOrder = SortOrder.DESC,
        )
        assertThat(fixture.getOptionInventories(sortByCommittedDescRequest).options.map { it.token }).containsExactly(
            productOptionToken3,
            productOptionToken2,
            productOptionToken1,
        )

        fixture.resetOnHand(product1.token!!, productOptionToken1, InventoryQuantity.Quantity(5))

        val sortByOnHandAscRequest = GetOptionInventoriesRequest(
            paginationData = RequestPaginationData(1L, 3),
            sortBy = GetOptionInventoriesRequest.SortBy.ON_HAND_UNITS,
            sortOrder = SortOrder.ASC,
        )
        val optionInventories = fixture.getOptionInventories(sortByOnHandAscRequest).options
        assertThat(optionInventories.map { it.token }).containsExactly(
            productOptionToken1,
            productOptionToken3,
            productOptionToken2,
        )
        assertThat(optionInventories.map { it.onHandQuantity!!.quantity }).isEqualTo(listOf(5L, 30L, 40L))
    }

    @Test
    fun `brand can sort by available inventory units`() {
        val product1 = productBuilderProvider.get().setUnitMultiplier(1L).setName("p1").build(brand)
        val product2 = productBuilderProvider.get().setUnitMultiplier(1L).setName("p2").build(brand)
        val product3 = productBuilderProvider.get().setUnitMultiplier(1L).setName("p3").build(brand)
        val productOptionToken1 = product1.getDefaultOption().token!!
        val productOptionToken2 = product2.getDefaultOption().token!!
        val productOptionToken3 = product3.getDefaultOption().token!!

        // insert
        fixture.resetOnHand(product1.token!!, productOptionToken1, InventoryQuantity.Quantity(4))
        fixture.resetOnHand(product2.token!!, productOptionToken2, InventoryQuantity.Quantity(8))
        fixture.resetOnHand(product3.token!!, productOptionToken3, InventoryQuantity.Quantity(12))

        fixture.resetCommitted(product2.token!!, productOptionToken2, InventoryQuantity.Quantity(7))
        fixture.resetCommitted(product3.token!!, productOptionToken3, InventoryQuantity.Quantity(10))

        val sortByAvailableDescRequest = GetOptionInventoriesRequest(
            paginationData = RequestPaginationData(1L, 3),
            sortBy = GetOptionInventoriesRequest.SortBy.AVAILABLE_UNITS,
            sortOrder = SortOrder.DESC,
        )
        val optionInventoriesDesc = fixture.getOptionInventories(sortByAvailableDescRequest).options
        assertThat(optionInventoriesDesc.map { it.token }).containsExactly(
            productOptionToken1,
            productOptionToken3,
            productOptionToken2,
        )
        assertThat(optionInventoriesDesc.map { it.availableQuantity!!.quantity }).isEqualTo(listOf(4L, 2L, 1L))

        val sortByAvailableAscRequest = GetOptionInventoriesRequest(
            paginationData = RequestPaginationData(1L, 3),
            sortBy = GetOptionInventoriesRequest.SortBy.AVAILABLE_UNITS,
            sortOrder = SortOrder.ASC,
        )
        val optionInventoriesAsc = fixture.getOptionInventories(sortByAvailableAscRequest).options
        assertThat(optionInventoriesAsc.map { it.token }).containsExactly(
            productOptionToken2,
            productOptionToken3,
            productOptionToken1,
        )
        assertThat(optionInventoriesAsc.map { it.availableQuantity!!.quantity }).isEqualTo(listOf(1L, 2L, 4L))
    }

    @Test
    fun `untracked inventory sorts as the largest quantity`() {
        val product1 = productBuilderProvider.get().setUnitMultiplier(1L).setName("p1").build(brand)
        val product2 = productBuilderProvider.get().setUnitMultiplier(1L).setName("p2").build(brand)
        val product3 = productBuilderProvider.get().setUnitMultiplier(1L).setName("p3").build(brand)
        val trackedLowToken = product1.getDefaultOption().token!!
        val untrackedToken = product2.getDefaultOption().token!!
        val trackedHighToken = product3.getDefaultOption().token!!

        fixture.resetOnHand(product1.token!!, trackedLowToken, InventoryQuantity.Quantity(0))
        fixture.resetOnHand(product2.token!!, untrackedToken, InventoryQuantity.Untracked)
        fixture.resetOnHand(product3.token!!, trackedHighToken, InventoryQuantity.Quantity(1_000_000))

        for (sortBy in listOf(
            GetOptionInventoriesRequest.SortBy.AVAILABLE_UNITS,
            GetOptionInventoriesRequest.SortBy.ON_HAND_UNITS,
        )) {
            val desc = GetOptionInventoriesRequest(
                paginationData = RequestPaginationData(1L, 3),
                sortBy = sortBy,
                sortOrder = SortOrder.DESC,
            )
            assertThat(fixture.getOptionInventories(desc).options.map { it.token })
                .`as`("$sortBy DESC")
                .containsExactly(untrackedToken, trackedHighToken, trackedLowToken)

            val asc = desc.copy(sortOrder = SortOrder.ASC)
            assertThat(fixture.getOptionInventories(asc).options.map { it.token })
                .`as`("$sortBy ASC")
                .containsExactly(trackedLowToken, trackedHighToken, untrackedToken)
        }
    }

    @Test
    @RunJobs
    fun `brand can sort by retailer event subscriptions`() {
        val eventSubscriptionTestData = catalogEventSubscriptionTestScenario.createWithSubscriptions(
            product1SmallOptionCount = 10,
            product1XLargeOptionCount = 8,
            product2MediumOptionCount = 7,
            product1MediumOptionCount = 5,
            product2SmallOptionCount = 3,
        )

        fixture.signInAs(eventSubscriptionTestData.shirtProductData.brand)

        var sortByRetailerRequestsCountDesc = GetOptionInventoriesRequest(
            paginationData = RequestPaginationData(1L, 6),
            sortBy = GetOptionInventoriesRequest.SortBy.RETAILER_REQUESTS,
            sortOrder = SortOrder.DESC,
        )
        var optionInventoriesDesc = fixture.getOptionInventories(sortByRetailerRequestsCountDesc).options

        assertThat(optionInventoriesDesc.map { it.token!!.toToken<PRODUCT_OPTION>() }).containsExactly(
            eventSubscriptionTestData.shirtProductData.product1SmallOptionToken,
            eventSubscriptionTestData.shirtProductData.product1XLargeOptionToken,
            eventSubscriptionTestData.shirtProductData.product2MediumOptionToken,
            eventSubscriptionTestData.shirtProductData.product1MediumOptionToken,
            eventSubscriptionTestData.shirtProductData.product2SmallOptionToken,
            eventSubscriptionTestData.shirtProductData.product1LargeOptionToken,
        )

        sortByRetailerRequestsCountDesc = GetOptionInventoriesRequest(
            paginationData = RequestPaginationData(1L, 6),
            sortBy = GetOptionInventoriesRequest.SortBy.RETAILER_REQUESTS,
            sortOrder = SortOrder.ASC,
        )

        optionInventoriesDesc = fixture.getOptionInventories(sortByRetailerRequestsCountDesc).options

        assertThat(optionInventoriesDesc.map { it.token!!.toToken<PRODUCT_OPTION>() }).containsExactly(
            eventSubscriptionTestData.shirtProductData.product1LargeOptionToken,
            eventSubscriptionTestData.shirtProductData.product2SmallOptionToken,
            eventSubscriptionTestData.shirtProductData.product1MediumOptionToken,
            eventSubscriptionTestData.shirtProductData.product2MediumOptionToken,
            eventSubscriptionTestData.shirtProductData.product1XLargeOptionToken,
            eventSubscriptionTestData.shirtProductData.product1SmallOptionToken,
        )
    }

    @Test
    fun `sort by effective lifecycle state puts published before unpublished`() {
        productBuilderProvider.get()
            .setName("Zebra published")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                        brandCode = "PUBLISHED-SORT",
                    ),
                ),
            )
            .build(brand)

        productBuilderProvider.get()
            .setName("Apple unpublished")
            .setLifecycleState(UNPUBLISHED)
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = UNPUBLISHED,
                        brandCode = "UNPUBLISHED-SORT",
                    ),
                ),
            )
            .build(brand)

        val response = fixture.getOptionInventories(
            GetOptionInventoriesRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 20),
                sortBy = GetOptionInventoriesRequest.SortBy.EFFECTIVE_LIFECYCLE_STATE,
                sortOrder = SortOrder.ASC,
            ),
        )

        assertThat(response.options.map { it.brandCode }).containsExactly("PUBLISHED-SORT", "UNPUBLISHED-SORT")
        assertThat(response.options.map { it.effectiveLifecycleState }).containsExactly(PUBLISHED, UNPUBLISHED)
    }

    @Test
    fun `sort by availability puts the least available options first when ascending`() {
        fun option(code: String, brandAvailability: Product.BrandAvailability): ProductOption = ProductOption(
            variations = listOf(ProductVariation("val", code)),
            lifecycleState = PUBLISHED,
            brandCode = code,
            availableUnits = if (brandAvailability == Product.BrandAvailability.IN_STOCK) 10 else 0,
            brandAvailability = brandAvailability,
        )
        val product = productBuilderProvider.get()
            .setName("Availability")
            .setProductOptions(
                listOf(
                    option("IN-STOCK", Product.BrandAvailability.IN_STOCK),
                    option("NO-SIGNAL", Product.BrandAvailability.IN_STOCK),
                    option("LOW-STOCK", Product.BrandAvailability.IN_STOCK),
                    option("OUT-OF-STOCK", Product.BrandAvailability.OUT_OF_STOCK),
                ),
            )
            .build(brand)
        val continueSellingProduct = productBuilderProvider.get()
            .setName("Continue selling")
            .setAllowSalesWhenOutOfStock(true)
            .setProductOptions(
                listOf(
                    option("AVAILABLE", Product.BrandAvailability.OUT_OF_STOCK),
                    option("CS-IN-STOCK", Product.BrandAvailability.IN_STOCK),
                ),
            )
            .build(brand)
        val signalsByBrandCode = mapOf(
            "IN-STOCK" to ProductOptionInventoryStatus.IN_STOCK,
            "LOW-STOCK" to ProductOptionInventoryStatus.LOW_STOCK,
            "OUT-OF-STOCK" to ProductOptionInventoryStatus.OUT_OF_STOCK,
            "AVAILABLE" to ProductOptionInventoryStatus.OUT_OF_STOCK,
            "CS-IN-STOCK" to ProductOptionInventoryStatus.IN_STOCK,
        )
        (product.options + continueSellingProduct.options).forEach { option ->
            signalsByBrandCode[option.brandCode]?.let { status ->
                fixture.upsertInventorySignal(checkNotNull(option.token), status)
            }
        }

        fun sortedBrandCodes(sortOrder: SortOrder): List<String?> = fixture.getOptionInventories(
            GetOptionInventoriesRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 20),
                sortBy = GetOptionInventoriesRequest.SortBy.AVAILABILITY,
                sortOrder = sortOrder,
            ),
        ).options.map { it.brandCode }

        assertThat(sortedBrandCodes(SortOrder.ASC))
            .containsExactly("OUT-OF-STOCK", "AVAILABLE", "LOW-STOCK", "IN-STOCK", "NO-SIGNAL", "CS-IN-STOCK")
        assertThat(sortedBrandCodes(SortOrder.DESC))
            .containsExactly("CS-IN-STOCK", "NO-SIGNAL", "IN-STOCK", "LOW-STOCK", "AVAILABLE", "OUT-OF-STOCK")
    }

    @Test
    fun `sort by availability works on the low stock tab`() {
        val product = productBuilderProvider.get()
            .setName("Low stock tab")
            .setProductOptions(
                listOf(
                    ProductOption(
                        variations = listOf(ProductVariation("val", "1")),
                        lifecycleState = PUBLISHED,
                        brandCode = "LOW-STOCK",
                    ),
                ),
            )
            .build(brand)
        fixture.upsertInventorySignal(
            productOptionToken = checkNotNull(product.options.single().token),
            inventoryStatus = ProductOptionInventoryStatus.LOW_STOCK,
        )

        val response = fixture.getOptionInventories(
            GetOptionInventoriesRequest(
                paginationData = RequestPaginationData(pageNumber = 1, pageSize = 20),
                sortBy = GetOptionInventoriesRequest.SortBy.AVAILABILITY,
                sortOrder = SortOrder.ASC,
                filterBy = GetOptionInventoriesRequest.FilterBy.LOW_STOCK,
            ),
        )

        assertThat(response.options.map { it.brandCode }).containsExactly("LOW-STOCK")
    }
}
