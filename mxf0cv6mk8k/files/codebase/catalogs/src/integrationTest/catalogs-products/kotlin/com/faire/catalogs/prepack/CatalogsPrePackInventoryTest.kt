package com.faire.catalogs.prepack

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.client.events.BackInStockNotificationEvent
import com.faire.catalogs.persistence.prepack.entities.DbCatalogProductCollection
import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.createOrUpdatePrepackBatch
import com.faire.catalogs.products.deletePrepackCollection
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.getSinglePrepack
import com.faire.catalogs.products.products
import com.faire.catalogs.products.sale_state.metrics.PrepackDraftOnlySalesPausedMetric
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.products.upsertProductPrepackSettings
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.updateOnHandInventoryForProduct
import com.faire.catalogs.test.product.build
import com.faire.catalogs.test_scenario.CatalogsPrepackTestScenario
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.PrePackProductBuilder
import com.faire.product.ProductBuilder
import com.faire.product.assertLifecycleState
import com.faire.product.getOption
import com.faire.product.getOptionByName
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.inventoryKey
import com.faire.proto.data.BatchUpdateProductCollectionsRequest
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCollection.State
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.UpsertProductPrepackSettingsRequest
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
@ExtendWith(TestMetricsExtension::class)
internal class CatalogsPrePackInventoryTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var prePackProductBuilderProvider: Provider<PrePackProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsPrepackTestScenario.Factory

    @Inject
    private lateinit var productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var product: Product
    private lateinit var collection: ProductCollection

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brandUser = testScenario.brandUser
        brand = testScenario.brand
        product = testScenario.prepackProduct
        collection = testScenario.prepackCollection
    }

    @Test
    fun `prepack has correct inventory info calculated`() {
        brandUser.updateProduct(
            product.copy(
                minOrderQuantity = 12, // shouldn't matter since we are selling in prepacks
            ),
        )

        // enough to sell 2 packs
        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 10L, "M" to 5L, "L" to null, "XL" to 3L))
        with(brandUser.getSinglePrepack(product.token!!)) {
            assertThat(token).isEqualTo(collection.token)
            assertThat(state).isEqualTo(State.PUBLISHED)
            assertThat(items.map { it.quantity }).containsExactlyInAnyOrder(1, 2, 2, 1)
            assertAvailableUnits(listOf(10L, 5L, null, 3L))
        }

        with(brandUser.products.single { it.token == product.token }) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(options).hasSize(4)
            assertThat(options).allMatch { it.state == Product.State.FOR_SALE }
        }

        // infinite stock
        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to null, "M" to null, "L" to null, "XL" to null))

        with(brandUser.getSinglePrepack(product.token!!)) {
            assertThat(token).isEqualTo(collection.token)
            assertThat(items.map { it.quantity }).containsExactlyInAnyOrder(1, 2, 2, 1)
            assertAvailableUnits(listOf(null, null, null, null))
        }

        with(brandUser.products.single { it.token == product.token }) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(options).hasSize(4)
            assertThat(options).allMatch { it.state == Product.State.FOR_SALE }
        }

        // Now actually out of stock: the pack stays PUBLISHED but is no longer sellable, and since this product's
        // prepack settings default to enableOpenSizingForUnpublishedPrePacks=false
        // (PrepackManager.initPrepackSettingsForNewProducts), every option is excluded from sale entirely -
        // regardless of individual inventory - until the pack has enough inventory again.
        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 20L, "M" to 2L, "L" to null, "XL" to 1L))
        brandUser.updateOnHandInventoryForProduct(product, mapOf("M" to 1L))

        with(brandUser.getProduct(product.token!!)) {
            assertThat(getOptionsForSale()).isEmpty()
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(options).allMatch { it.state == Product.State.SALES_PAUSED }
        }

        // Still excluded: M still can't fill a pack, so individual inventory never brings options back for sale.
        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 10L, "M" to 1L, "L" to null, "XL" to 23L))

        with(brandUser.getProduct(product.token!!)) {
            assertThat(getOptionsForSale()).isEmpty()
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(options).allMatch { it.state == Product.State.SALES_PAUSED }
        }

        // Restocking makes the still-PUBLISHED pack sellable again, so the options come back for sale.
        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to null, "M" to null, "L" to null, "XL" to null))

        with(brandUser.getProduct(product.token!!)) {
            assertThat(options).hasSize(4)
            assertThat(options).allMatch { it.state == Product.State.FOR_SALE }
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
        }
    }

    @Test
    fun `options are for_sale after prepack is created`() {
        val product = productBuilderProvider.get()
            .addVariations("Size", "S", "M")
            .setMinOrderQuantity(6)
            .build(brand)

        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 1L, "M" to 2L))

        with(brandUser.products.single { it.token == product.token }) {
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(options).hasSize(2)
            assertThat(options).allMatch { it.state == Product.State.SALES_PAUSED }
        }

        // now if we create a prepack, we should have the product's state back to FOR_SALE
        val prePack = prePackProductBuilderProvider.get()
            .fromProduct(product)
            .setSizeVariations(mapOf("S" to 1, "M" to 2))
            .build(brandUser)
            .second

        with(brandUser.getSinglePrepack(product.token!!)) {
            assertThat(token).isEqualTo(prePack.token)
            assertThat(state).isEqualTo(State.PUBLISHED)
            assertThat(items.map { it.quantity }).containsExactlyInAnyOrder(1, 2)
            assertAvailableUnits(listOf(1L, 2L))
        }

        with(brandUser.products.single { it.token == product.token }) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(options).hasSize(2)
            assertThat(options).allMatch { it.state == Product.State.FOR_SALE }
        }
    }

    @RunJobs
    @Test
    fun `republishing the pack recovers draft-only options and notifies back in stock`() {
        brandUser.updateProduct(product.copy(minOrderQuantity = 1, unitMultiplier = 1))
        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 10L, "M" to 10L, "L" to 10L, "XL" to 10L))

        // Draft the pack; with enableOpenSizingForUnpublishedPrePacks defaulting to false, every option is
        // draft-only and paused.
        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(collection.copy(state = State.DRAFT)),
            ),
        )

        with(brandUser.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(options).allMatch { it.state == Product.State.SALES_PAUSED }
        }
        // Drain events from setup/inventory changes above so only the republish's notification is asserted below.
        eventBus.takeEvents<BackInStockNotificationEvent>()

        // Republish the pack: options and the product roll-up recover to FOR_SALE, and the product-level
        // transition into FOR_SALE fires a back-in-stock notification.
        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(collection.copy(state = State.PUBLISHED)),
            ),
        )

        with(brandUser.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(options).allMatch { it.state == Product.State.FOR_SALE }
        }
        assertThat(eventBus.takeEvents<BackInStockNotificationEvent>())
            .anyMatch { it.productToken == product.token!!.toToken<TokenType.PRODUCT>() && it.productOptionToken == null }
    }

    @Test
    fun `continue-selling product keeps draft-only options for-sale`() {
        brandUser.updateProduct(product.copy(allowSalesWhenOutOfStock = true))

        // Manually draft the pack - allowSalesWhenOutOfStock already skips the automatic inventory-driven
        // deactivation path entirely, so this is the only way to reach a draft-only state for such a product.
        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(collection.copy(state = State.DRAFT)),
            ),
        )

        // The draft-only pause is skipped for continue-selling products: pausing wouldn't add any real
        // protection (the PDP filter and cart validator already reject these options unconditionally), and
        // ProductAvailabilityStatusCalculator.isPurchasable treats SALES_PAUSED as purchasable anyway whenever
        // allowSalesWhenOutOfStock is set, so pausing would only be a state flip with no purchasability effect.
        with(brandUser.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(options).allMatch { it.state == Product.State.FOR_SALE }
        }
    }

    @Test
    fun `only packed options are excluded when some options are not sold in prepacks`() {
        val mixedProduct = productBuilderProvider.get()
            .addVariations("Size", "S", "M", "L", "XL", "XXL")
            .setMinOrderQuantity(1)
            .setUnitMultiplier(1)
            .build(brand)

        val (_, packCollection) = prePackProductBuilderProvider.get()
            .fromProduct(mixedProduct)
            .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
            .build(brandUser)

        brandUser.updateOnHandInventoryForProduct(
            mixedProduct,
            mapOf("S" to 5L, "M" to 5L, "L" to 5L, "XL" to 5L, "XXL" to 5L),
        )

        with(brandUser.getSinglePrepack(mixedProduct.token!!)) {
            assertThat(state).isEqualTo(State.PUBLISHED)
        }

        // Draft the pack: XS-XL are draft-only and paused, but XXL was never part of the pack, so it is
        // unaffected and keeps the product for-sale overall.
        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(packCollection.copy(state = State.DRAFT)),
            ),
        )

        with(brandUser.getProduct(mixedProduct.token!!)) {
            assertThat(getOptionByName("S").state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(getOptionByName("M").state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(getOptionByName("L").state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(getOptionByName("XL").state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(getOptionByName("XXL").state).isEqualTo(Product.State.FOR_SALE)
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
        }
    }

    @Test
    fun `flipping enableOpenSizingForUnpublishedPrePacks recomputes sale state`() {
        brandUser.updateProduct(product.copy(minOrderQuantity = 1, unitMultiplier = 1))

        // Starve "S" below its per-pack requirement so the pack is no longer sellable.
        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 0L, "M" to 10L, "L" to 10L, "XL" to 10L))

        with(brandUser.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(options).allMatch { it.state == Product.State.SALES_PAUSED }
        }

        brandUser.upsertProductPrepackSettings(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            request = UpsertProductPrepackSettingsRequest(
                enableOpenSizingForUnpublishedPrePacks = true,
            ),
        )

        // Released to ordinary per-option MOQ evaluation: M, L, XL individually have inventory and are FOR_SALE
        // again (recovering the product overall), while S is still genuinely out of stock (0 units).
        with(brandUser.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(getOption("S").state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(getOption("M").state).isEqualTo(Product.State.FOR_SALE)
            assertThat(getOption("L").state).isEqualTo(Product.State.FOR_SALE)
            assertThat(getOption("XL").state).isEqualTo(Product.State.FOR_SALE)
        }

        brandUser.upsertProductPrepackSettings(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            request = UpsertProductPrepackSettingsRequest(
                enableOpenSizingForUnpublishedPrePacks = false,
            ),
        )

        // Flipping back off re-excludes every option of the unsellable pack regardless of individual inventory.
        with(brandUser.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(options).allMatch { it.state == Product.State.SALES_PAUSED }
        }
    }

    @Test
    fun `draft-only exclusion preserves an existing backorder date instead of clearing it`() {
        brandUser.updateProduct(product.copy(minOrderQuantity = 1, unitMultiplier = 1))
        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 10L, "M" to 10L, "L" to 10L, "XL" to 10L))

        val backorderedUntilDate = clock.currentDateTime().plusDays(7).millis
        brandUser.updateProduct(
            product.copy(
                options = listOf(
                    product.getOption("S").copy(
                        state = Product.State.SALES_PAUSED,
                        lifecycleState = LifecycleState.PUBLISHED,
                        backorderedUntilDate = backorderedUntilDate,
                    ),
                ),
            ),
        )

        with(brandUser.getProduct(product.token!!)) {
            getOption("S").assertLifecycleState(
                LifecycleState.PUBLISHED,
                isSalesPaused = true,
                expectedBackorderDate = backorderedUntilDate,
            )
        }

        // Draft the pack: "S" gets draft-only-excluded even though it already had a brand-scheduled backorder date.
        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(collection.copy(state = State.DRAFT)),
            ),
        )

        // The exclusion must not clear the brand's backorder date.
        with(brandUser.getProduct(product.token!!)) {
            getOption("S").assertLifecycleState(
                LifecycleState.PUBLISHED,
                isSalesPaused = true,
                expectedBackorderDate = backorderedUntilDate,
            )
        }

        // Releasing the exclusion (setting flipped) must still honor the still-pending backorder date rather than
        // treat it as cleared and flip to FOR_SALE from inventory alone.
        brandUser.upsertProductPrepackSettings(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            request = UpsertProductPrepackSettingsRequest(enableOpenSizingForUnpublishedPrePacks = true),
        )

        with(brandUser.getProduct(product.token!!)) {
            getOption("S").assertLifecycleState(
                LifecycleState.PUBLISHED,
                isSalesPaused = true,
                expectedBackorderDate = backorderedUntilDate,
            )
            assertThat(getOption("M").state).isEqualTo(Product.State.FOR_SALE)
        }
    }

    @Test
    fun `emits a metric when a product is newly paused for the draft-only prepack exclusion`() {
        // Draft the pack directly - a single clean recompute, unlike the inventory-update path (which routes
        // through ProductOptionUpdater's per-option loop and can re-derive sale state more than once per call).
        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(collection.copy(state = State.DRAFT)),
            ),
        )

        with(brandUser.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(options).allMatch { it.state == Product.State.SALES_PAUSED }
        }
        assertThatMetric(PrepackDraftOnlySalesPausedMetric).hasCountOf(1)

        // An unrelated recompute (e.g. a plain rename) with nothing left to newly pause doesn't double-count, even
        // though it's a full-mask update that forces ProductManager's pre-step to transiently re-derive FOR_SALE for
        // the already-excluded options ahead of this call re-excluding them.
        brandUser.updateProduct(product.copy(name = "Renamed prepack product"))
        assertThatMetric(PrepackDraftOnlySalesPausedMetric).hasCountOf(1)

        // Releasing via the setting isn't a "newly paused" event.
        brandUser.upsertProductPrepackSettings(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            request = UpsertProductPrepackSettingsRequest(enableOpenSizingForUnpublishedPrePacks = true),
        )
        assertThatMetric(PrepackDraftOnlySalesPausedMetric).hasCountOf(1)

        // Flipping back off re-excludes every draft-only option: a second genuine newly-paused event.
        brandUser.upsertProductPrepackSettings(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            request = UpsertProductPrepackSettingsRequest(enableOpenSizingForUnpublishedPrePacks = false),
        )
        assertThatMetric(PrepackDraftOnlySalesPausedMetric).hasCountOf(2)
    }

    @Test
    fun `prepack product states updated correctly when prepack state changes`() {
        brandUser.updateProduct(
            product.copy(
                minOrderQuantity = 12, // shouldn't matter since we are selling in prepacks
            ),
        )

        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 10L, "M" to 15L, "L" to null, "XL" to 3L))

        // selling as a prepack
        with(brandUser.getSinglePrepack(product.token!!)) {
            assertThat(state).isEqualTo(State.PUBLISHED)
        }

        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(
                    collection.copy(
                        state = State.ARCHIVED,
                    ),
                ),
            ),
        )

        // M and L are above MOQ after the prepack is disabled
        with(brandUser.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(getOptionsForSale().map { it.token }).containsExactlyInAnyOrderElementsOf(
                listOf("M", "L").map { product.getOption(it).token },
            )
        }

        brandUser.createOrUpdatePrepackBatch(
            BatchUpdateProductCollectionsRequest(
                collectionsToCreateOrUpdate = listOf(
                    collection.copy(
                        state = State.PUBLISHED,
                    ),
                ),
            ),
        )

        // selling as a prepack after prepack is re-enabled
        with(brandUser.getSinglePrepack(product.token!!)) {
            assertThat(state).isEqualTo(State.PUBLISHED)
        }

        brandUser.deletePrepackCollection(collection.token!!)

        // M and L are above MOQ after the prepack is deleted
        with(brandUser.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(Product.State.FOR_SALE)
            assertThat(getOptionsForSale().map { it.token }).containsExactlyInAnyOrderElementsOf(
                listOf("M", "L").map { product.getOption(it).token },
            )
        }

        // create a new 1-2-2-1 prepack
        prePackProductBuilderProvider.get().fromProduct(product).build(brandUser)

        // selling as a prepack after prepack is created
        with(brandUser.getSinglePrepack(product.token!!)) {
            assertThat(state).isEqualTo(State.PUBLISHED)
        }
    }

    @Test
    fun `allows sales out of stock interactions`() {
        brandUser.updateProduct(
            product.copy(
                minOrderQuantity = 12,
                allowSalesWhenOutOfStock = true,
            ),
        )

        // should not disable the prepack
        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 1L, "M" to 1L, "L" to 1L, "XL" to 1L))
        assertThat(brandUser.getSinglePrepack(product.token!!).state).isEqualTo(State.PUBLISHED)

        brandUser.updateProduct(
            product.copy(
                minOrderQuantity = 12,
                allowSalesWhenOutOfStock = false,
            ),
        )
        // prepack stays published but is out of stock
        assertThat(brandUser.getSinglePrepack(product.token!!).state).isEqualTo(State.PUBLISHED)
        with(brandUser.getProduct(product.token!!)) {
            assertThat(getOptionsForSale()).isEmpty()
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
        }

        brandUser.updateProduct(
            product.copy(
                minOrderQuantity = 12,
                allowSalesWhenOutOfStock = true,
            ),
        )

        // selling as a pack
        assertThat(brandUser.getSinglePrepack(product.token!!).state).isEqualTo(State.PUBLISHED)
    }

    @Test
    fun `prepack options are paused when moq lt inventory lt prepack size`() {
        brandUser.updateProduct(
            product.copy(
                minOrderQuantity = 1,
                unitMultiplier = 1,
            ),
        )

        assertThat(brandUser.getSinglePrepack(product.token!!).state).isEqualTo(State.PUBLISHED)

        // Inventory is not enough to sell as packs, so the pack stays PUBLISHED but out of stock. With
        // enableOpenSizingForUnpublishedPrePacks defaulting to false, the options don't disassemble into
        // individually-sellable open sizing - they're excluded from sale entirely.
        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 1L, "M" to 0L, "L" to 1L, "XL" to 1L))

        assertThat(brandUser.getSinglePrepack(product.token!!).state).isEqualTo(State.PUBLISHED)
        with(brandUser.getProduct(product.token!!)) {
            assertThat(getOptionsForSale()).isEmpty()
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
        }
    }

    @Test
    fun `prepack stays published when a size sells out`() {
        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 10L, "M" to 0L, "L" to 10L, "XL" to 10L))

        transactor.callPrimaryReadOnly { session ->
            assertThat(findNonDeletedPrePacks(session, product).single().state).isEqualTo(State.PUBLISHED)
        }
    }

    @Test
    fun `out-of-stock published prepack releases its sizes and recovers them on restock`() {
        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 10L, "M" to 0L, "L" to 10L, "XL" to 10L))

        with(brandUser.getProduct(product.token!!)) {
            assertThat(options).noneMatch { it.soldInPrePacks == true }
            assertThat(options).allMatch { it.state == Product.State.SALES_PAUSED }
            assertThat(options).allMatch { it.brandAvailability == Product.BrandAvailability.OUT_OF_STOCK }
        }

        brandUser.updateOnHandInventoryForProduct(product, mapOf("M" to 10L))

        transactor.callPrimaryReadOnly { session ->
            assertThat(findNonDeletedPrePacks(session, product).single().state).isEqualTo(State.PUBLISHED)
        }
        with(brandUser.getProduct(product.token!!)) {
            assertThat(options).allMatch { it.soldInPrePacks == true }
            assertThat(options).allMatch { it.state == Product.State.FOR_SALE }
            assertThat(options).allMatch { it.brandAvailability == Product.BrandAvailability.IN_STOCK }
        }
    }

    @Test
    fun `sizes of an out-of-stock published prepack sell individually when open sizing is enabled`() {
        brandUser.updateProduct(product.copy(minOrderQuantity = 1, unitMultiplier = 1))
        brandUser.upsertProductPrepackSettings(
            brandToken = brand.token,
            productToken = product.token!!.toToken(),
            request = UpsertProductPrepackSettingsRequest(enableOpenSizingForUnpublishedPrePacks = true),
        )

        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 10L, "M" to 0L, "L" to 10L, "XL" to 10L))

        with(brandUser.getProduct(product.token!!)) {
            assertThat(getOption("S").state).isEqualTo(Product.State.FOR_SALE)
            assertThat(getOption("S").brandAvailability).isEqualTo(Product.BrandAvailability.IN_STOCK)
            assertThat(getOption("M").state).isEqualTo(Product.State.SALES_PAUSED)
        }
    }

    @Test
    fun `prepack is disabled and states are recomputed when an option is disabled`() {
        brandUser.updateProduct(
            product.copy(
                minOrderQuantity = 6,
                unitMultiplier = 1,
            ),
        )

        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 1L, "M" to 6L, "L" to 6L, "XL" to 1L))
        assertThat(brandUser.getSinglePrepack(product.token!!).state).isEqualTo(State.PUBLISHED)

        // disable "S"
        brandUser.updateProduct(
            product.copy(
                minOrderQuantity = 6,
                unitMultiplier = 1,
                options = product.options.map { productOption ->
                    productOption.copy(
                        lifecycleState = if (productOption.name == "S") {
                            LifecycleState.UNPUBLISHED
                        } else {
                            LifecycleState.PUBLISHED
                        },
                    )
                },
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(findNonDeletedPrePacks(session, product).single().state).isEqualTo(State.DRAFT)
        }

        // M and L are above MOQ individually, but the product's only prepack is now DRAFT and
        // enableOpenSizingForUnpublishedPrePacks defaults to false, so M and L are draft-only options excluded
        // from sale rather than falling back to individual MOQ - same as S (already UNPUBLISHED) and XL (below MOQ).
        with(brandUser.getProduct(product.token!!)) {
            assertThat(getOptionsForSale()).isEmpty()
            assertThat(getOption("M").state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(getOption("L").state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
        }
    }

    @Test
    fun `prepack uses available inventory to calculate state`() {
        brandUser.updateProduct(product.copy(minOrderQuantity = 6))

        // enough to sell 2 packs
        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 10L, "M" to 5L, "L" to null, "XL" to 3L))

        // Simulate placing an order for 2 prepacks
        brandUser.updateOnHandInventoryForProduct(product, mapOf("S" to 8L, "M" to 1L, "XL" to 1L))

        // The reset drops the pack below its sellable threshold; with enableOpenSizingForUnpublishedPrePacks
        // defaulting to false, every option - including S and L, which individually clear MOQ - is excluded from
        // sale rather than falling back to MOQ.
        with(brandUser.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(Product.State.SALES_PAUSED)
            assertThat(options).allMatch { it.state == Product.State.SALES_PAUSED }
        }
    }

    @Test
    fun `brand availability is recomputed when prepack is published`() {
        val prepackProduct = productBuilderProvider.get()
            .setMinOrderQuantity(10)
            .setUnitMultiplier(1)
            .setProductOptions(
                listOf(
                    ProductOption(variations = listOf(ProductVariation("Size", "XS"))),
                    ProductOption(variations = listOf(ProductVariation("Size", "M"))),
                ),
            )
            .build(brand)

        val productToken = prepackProduct.token!!.toToken<TokenType.PRODUCT>()

        // Set inventory below MOQ for both options
        brandUser.updateOnHandInventoryForProduct(prepackProduct, mapOf("XS" to 3L, "M" to 3L))

        val initialProduct = brandUser.getProduct(productToken)
        assertThat(initialProduct.state).isEqualTo(Product.State.SALES_PAUSED)
        assertThat(initialProduct.getOption("XS").state).isEqualTo(Product.State.SALES_PAUSED)
        assertThat(initialProduct.getOption("M").state).isEqualTo(Product.State.SALES_PAUSED)

        // Verify BRAND_AVAILABILITY is OUT_OF_STOCK since inventory < MOQ
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.getNonDeletedOptions().forEach { dbOption ->
                assertThat(dbOption.brandAvailability).isEqualTo(Product.BrandAvailability.OUT_OF_STOCK)
            }
        }

        val prepack = prePackProductBuilderProvider.get()
            .fromProduct(prepackProduct)
            .setSizeVariations(mapOf("XS" to 2, "M" to 2))
            .build(brandUser)
            .second

        // Verify prepack is published and has inventory
        with(brandUser.getSinglePrepack(prepackProduct.token!!)) {
            assertThat(token).isEqualTo(prepack.token)
            assertThat(state).isEqualTo(State.PUBLISHED)
            assertThat(items.map { it.quantity }).containsExactlyInAnyOrder(2, 2)
            assertAvailableUnits(listOf(3L, 3L))
        }

        val updatedProduct = brandUser.getProduct(prepackProduct.token!!.toToken())
        assertThat(updatedProduct.state).isEqualTo(Product.State.FOR_SALE)
        assertThat(updatedProduct.getOption("XS").state).isEqualTo(Product.State.FOR_SALE)
        assertThat(updatedProduct.getOption("M").state).isEqualTo(Product.State.FOR_SALE)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, prepackProduct.token!!.toToken())
            dbProduct.getNonDeletedOptions().forEach { dbOption ->
                assertThat(dbOption.brandAvailability)
                    .isEqualTo(Product.BrandAvailability.IN_STOCK)
            }
        }
    }

    @Test
    fun `brand availability remains OUT_OF_STOCK when publishing a prepack requiring more inventory than available`() {
        val prepackProduct = productBuilderProvider.get()
            .setMinOrderQuantity(10)
            .setUnitMultiplier(1)
            .setProductOptions(
                listOf(
                    ProductOption(variations = listOf(ProductVariation("Size", "XS"))),
                    ProductOption(variations = listOf(ProductVariation("Size", "M"))),
                ),
            )
            .build(brand)

        val productToken = prepackProduct.token!!.toToken<TokenType.PRODUCT>()

        brandUser.updateOnHandInventoryForProduct(prepackProduct, mapOf("XS" to 1L, "M" to 7L))

        val initialProduct = brandUser.getProduct(productToken)
        assertThat(initialProduct.state).isEqualTo(Product.State.SALES_PAUSED)
        assertThat(initialProduct.getOption("XS").state).isEqualTo(Product.State.SALES_PAUSED)
        assertThat(initialProduct.getOption("M").state).isEqualTo(Product.State.SALES_PAUSED)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.getNonDeletedOptions().forEach { dbOption ->
                assertThat(dbOption.brandAvailability).isEqualTo(Product.BrandAvailability.OUT_OF_STOCK)
            }
        }

        prePackProductBuilderProvider.get()
            .fromProduct(prepackProduct)
            .setSizeVariations(mapOf("XS" to 5, "M" to 5))
            .build(brandUser)

        assertThat(brandUser.getSinglePrepack(prepackProduct.token!!).state).isEqualTo(State.PUBLISHED)

        // XS has 1 unit and is not able to satisfy prepack requirements
        val updatedProduct = brandUser.getProduct(productToken)
        assertThat(updatedProduct.state).isEqualTo(Product.State.SALES_PAUSED)
        assertThat(updatedProduct.getOption("XS").state).isEqualTo(Product.State.SALES_PAUSED)
        assertThat(updatedProduct.getOption("M").state).isEqualTo(Product.State.SALES_PAUSED)

        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            dbProduct.getNonDeletedOptions().forEach { dbOption ->
                assertThat(dbOption.brandAvailability)
                    .isEqualTo(Product.BrandAvailability.OUT_OF_STOCK)
            }
        }
    }

    private fun findNonDeletedPrePacks(session: ReadSession, product: Product): Collection<DbCatalogProductCollection> {
        return ProductCollectionQueries.findPrePacksByProductTokens(
            session,
            listOf(product.token!!.toToken()),
            states = listOf(
                State.PUBLISHED,
                State.ARCHIVED,
                State.DRAFT,
            ),
        )
    }

    private fun Product.getOptionsForSale(): List<ProductOption> = options.filter { it.state == Product.State.FOR_SALE }

    private fun ProductCollection.assertAvailableUnits(expectedAvailableUnits: List<Long?>) {
        val productOptionTokens = items.mapToSet { it.productOption!!.inventoryKey }
        val inventoryQuantityMap = productOptionAvailableInventoryFetcher.getAvailableUnits(productOptionTokens)
        val availableUnits = items.map { item ->
            (inventoryQuantityMap[item.productOption!!.inventoryKey] as? InventoryQuantity.Quantity)?.quantity
        }
        assertThat(availableUnits).containsExactlyInAnyOrderElementsOf(expectedAvailableUnits)
    }

    private fun ProductOption.assertAvailableUnits(expectedAvailableUnit: Long?) {
        val inventoryQuantity =
            productOptionAvailableInventoryFetcher.getAvailableUnits(setOf(inventoryKey))[inventoryKey]
        val availableUnits = (inventoryQuantity as? InventoryQuantity.Quantity)?.quantity
        assertThat(availableUnits).isEqualTo(expectedAvailableUnit)
    }
}
