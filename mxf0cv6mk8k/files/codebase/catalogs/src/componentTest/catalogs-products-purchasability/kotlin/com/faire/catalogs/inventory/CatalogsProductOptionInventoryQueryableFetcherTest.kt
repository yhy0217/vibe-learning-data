package com.faire.catalogs.inventory

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.api.ProductOptionInventoryQueryableFetcher
import com.faire.catalogs.inventory.api.quantitiesByInventoryLocationToken
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnit
import com.faire.catalogs.inventory.service.CatalogsProductOptionInventoryQueryableFetcher
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionGmv
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.OrderInventoryTestUtils
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.GetOptionInventoriesRequest.FilterBy
import com.faire.proto.data.GetOptionInventoriesRequest.SortBy
import com.faire.proto.data.GetOptionInventoriesRequest.State
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.RequestFilters.BooleanFilter
import com.faire.proto.data.SortOrder
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private object CatalogsProductOptionInventoryQueryableFetcherTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
    }
}

/**
 * Component test for [CatalogsProductOptionInventoryQueryableFetcher]'s RECENTLY_OUT_OF_STOCK filter with GMV
 * sorting. Tests filtering by options that went OOS in the last 14 days and sorting by GMV.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class CatalogsProductOptionInventoryQueryableFetcherTest {
    @MiskTestModule
    private val module = CatalogsProductOptionInventoryQueryableFetcherTestModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var orderInventoryTestUtils: OrderInventoryTestUtils

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var fetcher: ProductOptionInventoryQueryableFetcher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @Inject
    private lateinit var locationAvailableFactory: DbCatalogsProductOptionLocationAvailableInventoryUnit.Factory

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs
    fun `Recently OOS filter returns only options that went OOS in last 14 days`() {
        val recentOosOptionToken = createProductOption("Recent OOS")
        val oldOosOptionToken = createProductOption("Old OOS")
        // for-sale product that should not be counted
        createProductOption("Never OOS")

        val now = clock.currentDateTime()

        // Mark one as OOS 10 days ago (should be included)
        clock.setNow(now.minusDays(10))
        pauseSalesForOption(recentOosOptionToken)

        // Mark one as OOS 20 days ago (should be excluded - too old)
        clock.setNow(now.minusDays(20))
        pauseSalesForOption(oldOosOptionToken)

        clock.setNow(now)

        // Don't mark the third one as OOS (should be excluded - never went OOS)

        val response = getOptionInventories()

        // Should only return the option that went OOS in last 14 days
        assertThat(response.inventoryOptions).hasSize(1)
        assertThat(response.inventoryOptions[0].token).isEqualTo(recentOosOptionToken.id)
    }

    @Test
    @RunJobs
    fun `Recently OOS filter works with GMV sort orders options by GMV descending`() {
        // Create four options that went OOS recently
        val highGmvOptionToken = createProductOption("High GMV")
        val mediumGmvOptionToken = createProductOption("Medium GMV")
        val lowGmvOptionToken = createProductOption("Low GMV")
        val noGmvOptionToken = createProductOption("No GMV")

        val now = clock.currentDateTime()

        // Mark all as OOS within last 14 days
        clock.setNow(now.minusDays(10))
        pauseSalesForOption(highGmvOptionToken)
        pauseSalesForOption(mediumGmvOptionToken)
        pauseSalesForOption(lowGmvOptionToken)
        pauseSalesForOption(noGmvOptionToken)

        clock.setNow(now)

        // Populate GMV data
        setGmvFor(highGmvOptionToken, 1000.0)
        setGmvFor(mediumGmvOptionToken, 500.0)
        setGmvFor(lowGmvOptionToken, 100.0)
        // noGmvOptionToken has no GMV data

        val response = getOptionInventories()

        // Should return all 4 options sorted by GMV (nulls last)
        assertThat(response.inventoryOptions).hasSize(4)
        val tokens = response.inventoryOptions.map { it.token }
        assertThat(tokens).containsExactly(
            highGmvOptionToken.id,
            mediumGmvOptionToken.id,
            lowGmvOptionToken.id,
            noGmvOptionToken.id,
        )
    }

    @Test
    @RunJobs
    fun `Recently OOS filter excludes options that went back in stock after going OOS`() {
        // Create option that went OOS and then back in stock
        val backInStockOptionToken = createProductOption("Back In Stock")
        val stillOosOptionToken = createProductOption("Still OOS")

        val now = clock.currentDateTime()

        // Option 1: Went OOS 15 days ago, back in stock 5 days ago
        clock.setNow(now.minusDays(15))
        pauseSalesForOption(backInStockOptionToken)

        clock.setNow(now.minusDays(5))
        resumeSalesForOption(backInStockOptionToken)

        // Option 2: Went OOS 10 days ago, still OOS
        clock.setNow(now.minusDays(10))
        pauseSalesForOption(stillOosOptionToken)

        clock.setNow(now)

        val response = getOptionInventories()

        // Should only return the option that is still OOS
        assertThat(response.inventoryOptions).hasSize(1)
        assertThat(response.inventoryOptions.single().token).isEqualTo(stillOosOptionToken.id)
    }

    @Test
    @RunJobs
    fun `GMV sort works independently without RECENTLY_OUT_OF_STOCK filter`() {
        // Create products with names that would sort differently than GMV
        val zebraProductOptionToken = createProductOption("Zebra Product")
        val appleProductOptionToken = createProductOption("Apple Product")

        val now = clock.currentDateTime()

        // Mark both as OOS for state filter
        clock.setNow(now.minusDays(10))
        pauseSalesForOption(zebraProductOptionToken)
        pauseSalesForOption(appleProductOptionToken)

        clock.setNow(now)

        // Add GMV - Zebra has higher GMV than Apple
        setGmvFor(zebraProductOptionToken, 1000.0)
        setGmvFor(appleProductOptionToken, 100.0)

        val response = getOptionInventories(
            filterBy = FilterBy.FILTER_BY_UNKNOWN,
            state = State.OUT_OF_STOCK,
            sortBy = SortBy.GMV_180D,
            sortOrder = SortOrder.DESC,
        )

        // Should sort by GMV (descending: Zebra > Apple), not by name
        assertThat(response.inventoryOptions).hasSize(2)
        val tokens = response.inventoryOptions.map { it.token }
        assertThat(tokens).containsExactly(zebraProductOptionToken.id, appleProductOptionToken.id)
    }

    @Test
    @RunJobs
    fun `Recently OOS filter respects 14 day boundary exactly`() {
        // Create options at the boundary
        val earlyMorningOptionToken = createProductOption("Early Morning OOS")
        val lateEveningOptionToken = createProductOption("Late Evening OOS")
        val justOverFourteenDaysOptionToken = createProductOption("Just Over 14 Days")

        val now = clock.currentDateTime()

        // Mark one as OOS exactly 14 days ago at 1am (early morning - should be included)
        clock.setNow(now.minusDays(14).withHourOfDay(1))
        pauseSalesForOption(earlyMorningOptionToken)

        // Mark another as OOS exactly 14 days ago at 11pm (late evening - should be included)
        clock.setNow(now.minusDays(14).withHourOfDay(23))
        pauseSalesForOption(lateEveningOptionToken)

        // Mark one as OOS 15 days ago (should be excluded)
        clock.setNow(now.minusDays(15))
        pauseSalesForOption(justOverFourteenDaysOptionToken)

        clock.setNow(now)

        val response = getOptionInventories()

        // Should include both options from day 14 (regardless of time), but not day 15
        assertThat(response.inventoryOptions).hasSize(2)
        val tokens = response.inventoryOptions.map { it.token }
        assertThat(tokens).containsExactlyInAnyOrder(earlyMorningOptionToken.id, lateEveningOptionToken.id)
    }

    @ParameterizedTest
    @EnumSource(SortBy::class, names = ["ON_HAND_UNITS", "COMMITTED_UNITS", "AVAILABLE_UNITS"])
    @RunJobs
    fun `Recently OOS filter works with the inventory unit sorts`(sortBy: SortBy) {
        val recentOosOptionToken = createProductOption("Recent OOS")
        val now = clock.currentDateTime()
        clock.setNow(now.minusDays(10))
        pauseSalesForOption(recentOosOptionToken)
        clock.setNow(now)

        val tokens = getOptionInventories(sortBy = sortBy, sortOrder = SortOrder.ASC).inventoryOptions.map { it.token }

        assertThat(tokens).containsExactly(recentOosOptionToken.id)
    }

    @Test
    @RunJobs
    fun `Recently OOS filter works with the Faire on hand sort`() {
        val recentOosOptionToken = createProductOption("Recent OOS")
        stockAtLocation(createFaireLocation(), recentOosOptionToken, onHandUnits = InventoryQuantity.Quantity.Zero)
        val now = clock.currentDateTime()
        clock.setNow(now.minusDays(10))
        pauseSalesForOption(recentOosOptionToken)
        clock.setNow(now)

        val tokens = getOptionInventories(sortBy = SortBy.FAIRE_ON_HAND_UNITS, sortOrder = SortOrder.ASC)
            .inventoryOptions
            .map { it.token }

        assertThat(tokens).containsExactly(recentOosOptionToken.id)
    }

    @Test
    @RunJobs
    fun `Recently OOS filter works with other sorts like NAME and SKU sorts`() {
        // Create options with specific SKUs to test sorting
        // Names alphabetically: Apple < Banana < Cherry
        // SKUs alphabetically: SKU-003 < SKU-001 < SKU-002
        val appleOptionToken = createProductOptionWithSku("Apple Product", "SKU-002")
        val bananaOptionToken = createProductOptionWithSku("Banana Product", "SKU-003")
        val cherryOptionToken = createProductOptionWithSku("Cherry Product", "SKU-001")

        val now = clock.currentDateTime()

        // Mark all as OOS within last 14 days
        clock.setNow(now.minusDays(10))
        pauseSalesForOption(cherryOptionToken)
        pauseSalesForOption(bananaOptionToken)
        pauseSalesForOption(appleOptionToken)

        clock.setNow(now)

        // Test with NAME sort ascending
        val nameResponse = getOptionInventories(sortBy = SortBy.NAME, sortOrder = SortOrder.ASC)

        assertThat(nameResponse.inventoryOptions).hasSize(3)
        val nameTokens = nameResponse.inventoryOptions.map { it.token }
        // Alphabetical by name: Apple, Banana, Cherry
        assertThat(nameTokens).containsExactly(appleOptionToken.id, bananaOptionToken.id, cherryOptionToken.id)

        // Test with SKU sort ascending
        val skuResponse = getOptionInventories(sortBy = SortBy.SKU, sortOrder = SortOrder.ASC)

        // Alphabetical by SKU: SKU-001 (Cherry), SKU-002 (Apple), SKU-003 (Banana)
        assertThat(skuResponse.inventoryOptions).hasSize(3)
        val skuTokens = skuResponse.inventoryOptions.map { it.token }
        assertThat(skuTokens).containsExactly(cherryOptionToken.id, appleOptionToken.id, bananaOptionToken.id)
    }

    @Test
    @RunJobs
    fun `GMV sort treats NULL GMV as zero and sorts them last in DESC order`() {
        // Create 3 options with different GMV scenarios
        val highGmvOptionToken = createProductOption("High GMV Option")
        val lowGmvOptionToken = createProductOption("Low GMV Option")
        val noGmvOptionToken = createProductOption("No GMV Option")

        val now = clock.currentDateTime()

        // Mark all as OOS within last 14 days
        clock.setNow(now.minusDays(5))
        pauseSalesForOption(highGmvOptionToken)
        pauseSalesForOption(lowGmvOptionToken)
        pauseSalesForOption(noGmvOptionToken)

        clock.setNow(now)

        // Set GMV for only two of them
        setGmvFor(highGmvOptionToken, 10000.0)
        setGmvFor(lowGmvOptionToken, 1000.0)
        // noGmvOptionToken intentionally has NO GMV record (NULL)

        val response = getOptionInventories()

        // Should return all 3, sorted: high GMV, low GMV, then NULL GMV last
        assertThat(response.inventoryOptions).hasSize(3)
        val tokens = response.inventoryOptions.map { it.token }
        assertThat(tokens).containsExactly(highGmvOptionToken.id, lowGmvOptionToken.id, noGmvOptionToken.id)
    }

    @Test
    @RunJobs
    fun `filter excludes options without purchasability tracking`() {
        // Create two OOS options
        val trackedOptionToken = createProductOption("Tracked Option")
        val untrackedOptionToken = createProductOption("Untracked Option")

        val now = clock.currentDateTime()

        // Option 1: Mark as OOS 5 days ago (creates purchasability tracking)
        clock.setNow(now.minusDays(5))
        pauseSalesForOption(trackedOptionToken)

        clock.setNow(now)

        // Option 2: Manually set as unavailable WITHOUT going through pauseSalesForOption
        // This simulates an option that is OOS but has no purchasability tracking record
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, untrackedOptionToken)
            dbOption.setAvailability(false)
            // Explicitly do NOT call setSalesPaused() so no tracking record is created
        }

        val response = getOptionInventories()

        // Should only return the option with purchasability tracking
        assertThat(response.inventoryOptions).hasSize(1)
        assertThat(response.inventoryOptions[0].token).isEqualTo(trackedOptionToken.id)
    }

    @Test
    @RunJobs
    fun `Recently OOS filter includes preorder product options with zero available inventory`() {
        val immediateOptionToken = createProductOption("Immediate Product")
        val preorderProduct = productBuilderProvider.get()
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
            ) {
                orderabilityType(ProductOption.OrderabilityType.PREORDER)
                expectedShipDate(clock.currentDateTime().plusDays(1).millis)
            }
            .build(brand)
        val preorderProductOption = preorderProduct.options.single()
        val preorderOptionToken = preorderProductOption.token!!.toToken<PRODUCT_OPTION>()

        // Set the preorder option to have zero available inventory
        setOnHandInventory(preorderOptionToken, InventoryQuantity.Quantity.Zero)

        pauseSalesForOption(preorderOptionToken)
        pauseSalesForOption(immediateOptionToken)

        assertThat(preorderProductOption.orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)

        val response = getOptionInventories()

        // Should return both: immediate option AND preorder option with zero available inventory
        assertThat(response.inventoryOptions).hasSize(2)
    }

    @Test
    @RunJobs
    fun `Recently OOS filter excludes preorder product options with positive available inventory`() {
        val immediateOptionToken = createProductOption("Immediate Product")
        val preorderProduct = productBuilderProvider.get()
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
            ) {
                orderabilityType(ProductOption.OrderabilityType.PREORDER)
                expectedShipDate(clock.currentDateTime().plusDays(1).millis)
            }
            .build(brand)
        val preorderProductOption = preorderProduct.options.single()
        val preorderOptionToken = preorderProductOption.token!!.toToken<PRODUCT_OPTION>()

        // Set the preorder option to have positive available inventory
        setOnHandInventory(preorderOptionToken, InventoryQuantity.Quantity(10))

        pauseSalesForOption(preorderOptionToken)
        pauseSalesForOption(immediateOptionToken)

        assertThat(preorderProductOption.orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)

        val response = getOptionInventories()

        // Should only return the immediate product option, not the preorder one (with positive available)
        assertThat(response.inventoryOptions).hasSize(1)
        assertThat(response.inventoryOptions[0].token).isEqualTo(immediateOptionToken.id)
    }

    @Test
    @RunJobs
    fun `Recently OOS filter excludes preorder product options with untracked inventory`() {
        val immediateOptionToken = createProductOption("Immediate Product")
        val preorderProduct = productBuilderProvider.get()
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
            ) {
                orderabilityType(ProductOption.OrderabilityType.PREORDER)
                expectedShipDate(clock.currentDateTime().plusDays(1).millis)
            }
            .build(brand)
        val preorderProductOption = preorderProduct.options.single()
        val preorderOptionToken = preorderProductOption.token!!.toToken<PRODUCT_OPTION>()

        // Set the preorder option to have untracked inventory (null)
        setOnHandInventory(preorderOptionToken, InventoryQuantity.Untracked)

        pauseSalesForOption(preorderOptionToken)
        pauseSalesForOption(immediateOptionToken)

        assertThat(preorderProductOption.orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)

        val response = getOptionInventories()

        // Should only return the immediate product option, not the preorder one (with untracked inventory)
        assertThat(response.inventoryOptions).hasSize(1)
        assertThat(response.inventoryOptions[0].token).isEqualTo(immediateOptionToken.id)
    }

    @Test
    @RunJobs
    fun `Recently OOS filter includes backordered items`() {
        val backorderedProductOption = createBackorderedOption()

        // sanity check
        with(backorderedProductOption) {
            assertThat(this.state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(this.brandAvailability).isEqualTo(Product.BrandAvailability.OUT_OF_STOCK)
            assertThat(this.backorderedUntilDate).isNotNull()
        }

        val response = getOptionInventories()

        // Should include backordered item (it's truly OOS from retailer perspective)
        assertThat(response.inventoryOptions).hasSize(1)
        assertThat(response.inventoryOptions[0].token).isEqualTo(backorderedProductOption.token!!)
    }

    @Test
    @RunJobs
    fun `Recently OOS filter excludes allowSalesWhenOutOfStock items`() {
        // Continue selling when OOS: remains purchasable despite 0 inventory
        val continueSellProduct = productBuilderProvider.get()
            .setName("Continue Selling Product")
            .setAllowSalesWhenOutOfStock(true)
            .setAvailableUnits(0)
            .build(brand)

        // sanity check
        assertThat(continueSellProduct.allowSalesWhenOutOfStock).isTrue()
        with(continueSellProduct.options.single()) {
            assertThat(this.brandAvailability).isEqualTo(Product.BrandAvailability.OUT_OF_STOCK)
            assertThat(this.state).isEqualTo(Product.State.FOR_SALE)
        }

        val response = getOptionInventories()

        // Should NOT include allowSalesWhenOutOfStock item (remains purchasable, not truly OOS)
        assertThat(response.inventoryOptions).isEmpty()
    }

    @Test
    fun `returns each option's quantities at each inventory location`() {
        val productOptionToken = createProductOption("Located")
        val faireLocationToken = createFaireLocation()
        stockAtLocation(
            locationToken = faireLocationToken,
            optionToken = productOptionToken,
            onHandUnits = InventoryQuantity.Quantity(7),
            committedUnits = InventoryQuantity.Quantity(3),
        )

        val response = getOptionInventories(
            filterBy = FilterBy.FILTER_BY_UNKNOWN,
            state = null,
            sortBy = SortBy.NAME,
            sortOrder = SortOrder.ASC,
        )

        val faireQuantities = response.inventoryOptions
            .single { it.token == productOptionToken.id }
            .quantitiesByInventoryLocationToken
            .getValue(faireLocationToken.id)
        assertThat(faireQuantities.onHandQuantity).isEqualTo(InventoryQuantity.Quantity(7).toProto())
        assertThat(faireQuantities.committedQuantity).isEqualTo(InventoryQuantity.Quantity(3).toProto())
        assertThat(faireQuantities.availableQuantity).isEqualTo(InventoryQuantity.Quantity(4).toProto())
        assertThat(response.inventoryLocations.map { it.inventoryLocationToken }).contains(faireLocationToken.id)
    }

    @Test
    fun `returns no per-location quantities when multi-location is off for the brand`() {
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false, brand.token.id)
        val product = productBuilderProvider.get().setName("Unlocated").build(brand)

        val response = getOptionInventories(
            filterBy = FilterBy.FILTER_BY_UNKNOWN,
            state = null,
            sortBy = SortBy.NAME,
            sortOrder = SortOrder.ASC,
        )

        assertThat(
            response.inventoryOptions.single { it.token == product.options.single().token }
                .quantitiesByInventoryLocationToken,
        ).isEmpty()
        assertThat(response.inventoryLocations).isEmpty()
    }

    @Test
    fun `Faire on hand sort orders by the Faire location's units`() {
        val mostlyBrandStockedOptionToken = createProductOption("Mostly brand stocked")
        val mostlyFaireStockedOptionToken = createProductOption("Mostly Faire stocked")
        setOnHandInventory(mostlyBrandStockedOptionToken, InventoryQuantity.Quantity(100))
        setOnHandInventory(mostlyFaireStockedOptionToken, InventoryQuantity.Quantity(1))
        val faireLocationToken = createFaireLocation()
        stockAtLocation(faireLocationToken, mostlyBrandStockedOptionToken, onHandUnits = InventoryQuantity.Quantity(5))
        stockAtLocation(faireLocationToken, mostlyFaireStockedOptionToken, onHandUnits = InventoryQuantity.Quantity(50))

        assertThat(getOptionTokensSortedBy(SortBy.FAIRE_ON_HAND_UNITS, SortOrder.ASC))
            .containsExactly(mostlyBrandStockedOptionToken.id, mostlyFaireStockedOptionToken.id)
        assertThat(getOptionTokensSortedBy(SortBy.FAIRE_ON_HAND_UNITS, SortOrder.DESC))
            .containsExactly(mostlyFaireStockedOptionToken.id, mostlyBrandStockedOptionToken.id)
    }

    @Test
    fun `Faire on hand sort ignores the sort order when the brand has no Faire location`() {
        val firstOptionToken = createProductOption("First")
        val secondOptionToken = createProductOption("Second")
        setOnHandInventory(firstOptionToken, InventoryQuantity.Quantity(10))
        setOnHandInventory(secondOptionToken, InventoryQuantity.Quantity(2))

        val ascendingTokens = getOptionTokensSortedBy(SortBy.FAIRE_ON_HAND_UNITS, SortOrder.ASC)
        val descendingTokens = getOptionTokensSortedBy(SortBy.FAIRE_ON_HAND_UNITS, SortOrder.DESC)

        assertThat(ascendingTokens).containsExactlyInAnyOrder(firstOptionToken.id, secondOptionToken.id)
        assertThat(descendingTokens).isEqualTo(ascendingTokens)
    }

    @Test
    fun `on hand sort orders by the brand location's units when multi-location is on`() {
        val mostlyFaireStockedOptionToken = createMostlyFaireStockedOption()
        val brandStockedOptionToken = createBrandStockedOption()

        assertThat(getOptionTokensSortedBy(SortBy.ON_HAND_UNITS, SortOrder.ASC))
            .containsExactly(mostlyFaireStockedOptionToken.id, brandStockedOptionToken.id)
    }

    @Test
    fun `on hand sort orders by the total across locations when multi-location is off`() {
        settingsMutator.writeSingleValue(ENABLE_FBF_MULTI_LOCATION_261026, false, brand.token.id)
        val mostlyFaireStockedOptionToken = createMostlyFaireStockedOption()
        val brandStockedOptionToken = createBrandStockedOption()

        assertThat(getOptionTokensSortedBy(SortBy.ON_HAND_UNITS, SortOrder.ASC))
            .containsExactly(brandStockedOptionToken.id, mostlyFaireStockedOptionToken.id)
    }

    private fun createMostlyFaireStockedOption(): Token<PRODUCT_OPTION> {
        val optionToken = createProductOption("Mostly Faire stocked")
        setOnHandInventory(optionToken, InventoryQuantity.Quantity(2))
        stockAtLocation(createFaireLocation(), optionToken, onHandUnits = InventoryQuantity.Quantity(50))
        return optionToken
    }

    private fun createBrandStockedOption(): Token<PRODUCT_OPTION> {
        val optionToken = createProductOption("Brand stocked")
        setOnHandInventory(optionToken, InventoryQuantity.Quantity(10))
        return optionToken
    }

    private fun getOptionTokensSortedBy(sortBy: SortBy, sortOrder: SortOrder = SortOrder.ASC): List<String?> {
        return getOptionInventories(
            filterBy = FilterBy.FILTER_BY_UNKNOWN,
            state = null,
            sortBy = sortBy,
            sortOrder = sortOrder,
        ).inventoryOptions.map { it.token }
    }

    private fun createFaireLocation(): Token<INVENTORY_LOCATION> {
        return transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brand.token,
                brandShippingOriginToken = Token.generate(),
                managedBy = InventoryLocationManagedBy.FAIRE,
            ).token
        }
    }

    private fun stockAtLocation(
        locationToken: Token<INVENTORY_LOCATION>,
        optionToken: Token<PRODUCT_OPTION>,
        onHandUnits: InventoryQuantity,
        committedUnits: InventoryQuantity.Quantity = InventoryQuantity.Quantity.Zero,
    ) {
        transactor.callPrimary { session ->
            locationAvailableFactory.create(
                session = session,
                brandToken = brand.token,
                productToken = ProductOptionQueries.findByToken(session, optionToken).productToken,
                productOptionToken = optionToken,
                inventoryLocationToken = locationToken,
                onHandUnits = onHandUnits,
                committedUnits = committedUnits,
            )
        }
    }

    private fun getOptionInventories(
        filterBy: FilterBy = FilterBy.RECENTLY_OUT_OF_STOCK,
        state: State? = State.OUT_OF_STOCK,
        sortBy: SortBy = SortBy.GMV_180D,
        sortOrder: SortOrder = SortOrder.DESC,
    ): ProductOptionInventoryQueryableFetcher.GetProductOptionsResult =
        actionScopedRequestInformationProvider.enteringActionScope {
            fetcher.getProductOptions(
                brandToken = brand.token,
                pageNumber = 1,
                pageSize = 10,
                sortOrder = sortOrder,
                sortBy = sortBy,
                filterBy = filterBy,
                state = state,
                query = null,
                optionLifecycleStates = null,
                effectiveLifecycleState = null,
                dormantProductsFilter = BooleanFilter.ALL,
            )
        }

    private fun createProductOption(productName: String): Token<PRODUCT_OPTION> {
        return productBuilderProvider.get()
            .setName(productName)
            .build(brand)
            .options[0].token!!.toToken()
    }

    private fun createProductOptionWithSku(productName: String, sku: String): Token<PRODUCT_OPTION> {
        return productBuilderProvider.get()
            .setName(productName)
            .setBrandCode(sku)
            .build(brand)
            .options[0].token!!.toToken()
    }

    private fun pauseSalesForOption(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            dbOption.states.setSalesPaused(clock, backorderedDate = null)
            dbOption.setAvailability(false)
        }
    }

    private fun resumeSalesForOption(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            dbOption.states.setForSale()
            dbOption.setAvailability(true)
        }
    }

    private fun setGmvFor(optionToken: Token<PRODUCT_OPTION>, gmv: Double) {
        transactor.callPrimary { session ->
            val gmvRecord = DbCatalogProductOptionGmv(
                productOptionToken = optionToken,
                last180DGmv = gmv,
            )
            session.save(gmvRecord)
        }
    }

    private fun setOnHandInventory(optionToken: Token<PRODUCT_OPTION>, quantity: InventoryQuantity) {
        orderInventoryTestUtils.resetOnHandUnits(optionToken, quantity)
    }

    private fun createBackorderedOption(): ProductOption {
        // Backordered product: truly out of stock from retailer perspective
        val setupProduct = productBuilderProvider.get()
            .setName("Backordered Product")
            .addProductOption(
                productVariants = listOf(ProductVariation("Size", "S")),
                brandCode = "1A1A1A",
            ) {
                orderabilityType(ProductOption.OrderabilityType.IMMEDIATE)
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(Product.State.FOR_SALE)
            }
            .build(brand)

        val productUpdateRequest = setupProduct.toBrandProductUpdate()

        // due to constraints, we must update it after the product is created
        // so that we create a purchasability tracking record
        val backorderedProductOption = brandUser.updateProduct(
            productUpdateRequest.copy(
                updateMask = FieldMaskBuilder<BrandProductUpdate>().add(BrandProductUpdate::options).build(),
                options = productUpdateRequest.options.map { option ->
                    option.copy(
                        updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                            .add(BrandProductOptionUpdate::backorderedUntilDate)
                            .add(BrandProductOptionUpdate::state)
                            .build(),
                        state = Product.State.SALES_PAUSED,
                        backorderedUntilDate = clock.currentDateTime().plusDays(10).millis,
                    )
                },
            ),
        ).product!!.options.single()

        return backorderedProductOption
    }
}
