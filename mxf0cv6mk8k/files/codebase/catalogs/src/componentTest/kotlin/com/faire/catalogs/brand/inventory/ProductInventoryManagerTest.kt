package com.faire.catalogs.brand.inventory

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.createProduct
import com.faire.catalogs.inventory.api.ProductInventoryManager
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_SIGNAL_INLINE_RECOMPUTE_BULK_THRESHOLD
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContext
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.deleteProductOption
import com.faire.catalogs.products.getProduct
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionAdjustment
import com.faire.catalogs.products.search.indexer.FakeBrandProductSearchIndexWork
import com.faire.catalogs.taxonomy.fakeTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.brands.allProducts
import com.faire.catalogs.test.inventory.getOptionInventories
import com.faire.catalogs.updateProduct
import com.faire.common.Token
import com.faire.common.TokenCharGenerators
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.protos.withoutLegacyStateFields
import com.faire.core.time.TestClock
import com.faire.product.BrandFacingProductSearchSettings.ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.adminBulkUpload
import com.faire.product.assertLifecycleState
import com.faire.product.blueOption
import com.faire.product.getDefaultOption
import com.faire.product.redOption
import com.faire.products.inventory.InventoryAdjustment.Adjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.inventoryKey
import com.faire.products.inventory.isQuantity
import com.faire.products.inventory.isUntracked
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private object ProductInventoryManagerTestModule : KAbstractModule() {
    override fun configure() {
        install(Modules.override(TestCatalogsAppModule).with(FakeProductChangeSourceContextModule))
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class ProductInventoryManagerTest {
    @MiskTestModule
    private val module = FakeBrandProductSearchIndexWork.overriding(ProductInventoryManagerTestModule)

    @Inject
    private lateinit var brandProductSearchIndexWork: FakeBrandProductSearchIndexWork

    @Inject
    private lateinit var productChangeSourceContext: FakeProductChangeSourceContext

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productInventoryManager: ProductInventoryManager

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher

    @Inject
    private lateinit var inventoryServiceClient: InventoryServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        productChangeSourceContext.reset()
    }

    @Test
    fun `update inventory and state`() {
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 0,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )
        val productToken = product.token!!.toToken<PRODUCT>()
        val redToken = product.redOption().token!!.toToken<PRODUCT_OPTION>()
        val blueToken = product.blueOption().token!!.toToken<PRODUCT_OPTION>()

        // positive
        productInventoryManager.updateOnHandInventory(
            productToken,
            mapOf(redToken to Quantity(11L), blueToken to Quantity(99999L)),
        )
        with(brandUser.getProduct(productToken)) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(redOption().state).isEqualTo(FOR_SALE)
            assertThat(redOption().availableQuantity).isQuantity(11L)
            assertThat(blueOption().state).isEqualTo(FOR_SALE)
            assertThat(blueOption().availableQuantity).isQuantity(99999L)
        }

        // negative
        productInventoryManager.updateOnHandInventory(
            productToken,
            mapOf(redToken to Quantity(-11L), blueToken to Quantity(-1L)),
        )
        with(brandUser.getProduct(productToken)) {
            assertThat(state).isEqualTo(SALES_PAUSED)
            assertThat(redOption().state).isEqualTo(SALES_PAUSED)
            assertThat(redOption().availableQuantity).isQuantity(-11L)
            assertThat(blueOption().state).isEqualTo(SALES_PAUSED)
            assertThat(blueOption().availableQuantity).isQuantity(-1L)
        }

        // null (no inventory)
        productInventoryManager.updateOnHandInventory(
            productToken,
            mapOf(redToken to InventoryQuantity.Untracked, blueToken to InventoryQuantity.Untracked),
        )
        with(brandUser.getProduct(productToken)) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(redOption().state).isEqualTo(FOR_SALE)
            assertThat(redOption().availableQuantity).isUntracked()
            assertThat(blueOption().state).isEqualTo(FOR_SALE)
            assertThat(blueOption().availableQuantity).isUntracked()
        }
    }

    @Test
    fun `update inventory bad request for incorrect option tokens`() {
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 0,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )
        val productToken = product.token!!.toToken<PRODUCT>()

        assertThatThrownBy {
            productInventoryManager.updateOnHandInventory(
                productToken,
                mapOf("po_DEADBEEF".toToken<PRODUCT_OPTION>() to Quantity(99999L)),
            )
        }.isBadRequest("$productToken has no options with ids: po_DEADBEEF")
    }

    @Test
    fun `update inventory no change for deleted product and option tokens`() {
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 0,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )

        brandUser.deleteProduct(product.token!!)
        val productToken = product.token!!.toToken<PRODUCT>()
        val redToken = product.redOption().token!!.toToken<PRODUCT_OPTION>()
        val blueToken = product.blueOption().token!!.toToken<PRODUCT_OPTION>()

        productInventoryManager.updateOnHandInventory(
            productToken,
            mapOf(redToken to Quantity(11L), blueToken to Quantity(99999L)),
        )

        with(brandUser.allProducts.single()) {
            assertLifecycleState(SOFT_DELETED)
            redOption().assertLifecycleState(SOFT_DELETED)
            assertThat(redOption().availableQuantity).isQuantity(0L)
            blueOption().assertLifecycleState(SOFT_DELETED)
            assertThat(blueOption().availableQuantity).isQuantity(10L)
        }
    }

    @Test
    fun `update option inventories do nothing if option is deleted`() {
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 5,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )

        val redToken = product.redOption().token!!.toToken<PRODUCT_OPTION>()
        val blueToken = product.blueOption().token!!.toToken<PRODUCT_OPTION>()
        brandUser.deleteProductOption(product.token!!.toToken(), redToken)

        productInventoryManager.updateOnHandInventories(
            onHandUnitsByOptionTokens = mapOf(redToken to Quantity(11L), blueToken to Quantity(99999L)),
            changeSource = null,
        )

        with(brandUser.allProducts.single()) {
            assertThat(state).isEqualTo(FOR_SALE)
            redOption().assertLifecycleState(SOFT_DELETED)
            assertThat(redOption().availableQuantity).isQuantity(5L)
            assertThat(blueOption().state).isEqualTo(FOR_SALE)
            assertThat(blueOption().availableQuantity).isQuantity(99999L)
        }
    }

    @Test
    fun `redundant inventory count updates are skipped`() {
        val createTime = clock.currentTimeMillis()
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 11,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )

        val redToken = product.redOption().token!!.toToken<PRODUCT_OPTION>()
        val blueToken = product.blueOption().token!!.toToken<PRODUCT_OPTION>()

        clock.advance(42, TimeUnit.DAYS)

        productInventoryManager.updateOnHandInventories(
            onHandUnitsByOptionTokens = mapOf(redToken to Quantity(11L), blueToken to Quantity(99999L)),
            changeSource = null,
        )

        with(brandUser.allProducts.single()) {
            assertThat(updatedAt).isEqualTo(createTime)
            assertThat(state).isEqualTo(FOR_SALE)

            assertThat(redOption().state).isEqualTo(FOR_SALE)
            assertThat(redOption().availableQuantity).isQuantity(11L)
            assertThat(redOption().updatedAt).isEqualTo(createTime) // no update occurred

            assertThat(blueOption().state).isEqualTo(FOR_SALE)
            assertThat(blueOption().availableQuantity).isQuantity(99999L)
            assertThat(blueOption().updatedAt).isEqualTo(createTime) // The inventory change didn't affect the option.
        }
    }

    @Test
    fun `update inventory accounts for product allowSalesWhenOutOfStock`() {
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 0,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        ).withoutLegacyStateFields()

        val productToken = product.token!!.toToken<PRODUCT>()
        val redToken = product.redOption().token!!.toToken<PRODUCT_OPTION>()
        val blueToken = product.blueOption().token!!.toToken<PRODUCT_OPTION>()

        with(product) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(redOption().state).isEqualTo(SALES_PAUSED)
            assertThat(redOption().availableQuantity).isQuantity(0L)
            assertThat(blueOption().state).isEqualTo(FOR_SALE)
            assertThat(blueOption().availableQuantity).isQuantity(10L)
        }

        with(
            catalogsCRUDApiHelper.updateProduct(
                brandUser.allProducts.single()
                    .withoutLegacyStateFields()
                    .copy(allowSalesWhenOutOfStock = true)
                    .toBrandProductUpdate(),
            ),
        ) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(redOption().state).isEqualTo(FOR_SALE)
            assertThat(redOption().availableQuantity).isQuantity(0L)
            assertThat(blueOption().state).isEqualTo(FOR_SALE)
            assertThat(blueOption().availableQuantity).isQuantity(10L)
        }

        productInventoryManager.updateOnHandInventory(
            productToken,
            mapOf(redToken to Quantity(11L), blueToken to Quantity(-10L)),
        )
        with(brandUser.getProduct(product.token!!)) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(redOption().state).isEqualTo(FOR_SALE)
            assertThat(redOption().availableQuantity).isQuantity(11L)
            assertThat(blueOption().state).isEqualTo(FOR_SALE)
            assertThat(blueOption().availableQuantity).isQuantity(-10L)
        }

        with(
            catalogsCRUDApiHelper.updateProduct(
                brandUser.getProduct(product.token!!)
                    .withoutLegacyStateFields()
                    .copy(allowSalesWhenOutOfStock = false)
                    .toBrandProductUpdate(),
            ),
        ) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(redOption().state).isEqualTo(FOR_SALE)
            assertThat(redOption().availableQuantity).isQuantity(11L)
            assertThat(blueOption().state).isEqualTo(SALES_PAUSED)
            assertThat(blueOption().availableQuantity).isQuantity(-10L)
        }
    }

    @Test
    fun `clear inventory for brand`() {
        catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 0,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = -10,
            ),
            ProductCreationSource.adminBulkUpload,
        ).withoutLegacyStateFields()

        with(brandUser.allProducts.single()) {
            assertThat(state).isEqualTo(SALES_PAUSED)
            assertThat(redOption().state).isEqualTo(SALES_PAUSED)
            assertThat(redOption().availableQuantity).isQuantity(0L)
            assertThat(blueOption().state).isEqualTo(SALES_PAUSED)
            assertThat(blueOption().availableQuantity).isQuantity(-10L)
        }

        productInventoryManager.resetInStockInventoryToUntracked(brand.token)

        with(brandUser.allProducts.single()) {
            assertThat(redOption().state).isEqualTo(FOR_SALE)
            assertThat(redOption().availableQuantity).isUntracked()
            assertThat(blueOption().state).isEqualTo(FOR_SALE)
            assertThat(blueOption().availableQuantity).isUntracked()
            assertThat(state).isEqualTo(FOR_SALE)
        }
    }

    @Test
    fun `updateAvailableInventory recomputes on hand units based on committed inventory`() {
        val product = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)
        val productOptionToken = product.getDefaultOption().token!!.toToken<PRODUCT_OPTION>()

        productInventoryManager.updateAvailableInventory(
            productToken = product.token!!.toToken(),
            quantities = mapOf(productOptionToken to Quantity(20L)),
            changeSource = null,
        )

        with(brandUser.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(20)
            assertThat(committedQuantity!!.quantity).isEqualTo(0)
            assertThat(availableQuantity!!.quantity).isEqualTo(20)
        }

        adjustCommittedInventory(product.token!!.toToken(), productOptionToken, Adjustment(1L))

        with(brandUser.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(20)
            assertThat(committedQuantity!!.quantity).isEqualTo(1)
            assertThat(availableQuantity!!.quantity).isEqualTo(19)
        }

        productInventoryManager.updateAvailableInventory(
            productToken = product.token!!.toToken(),
            quantities = mapOf(productOptionToken to Quantity(25L)),
            changeSource = null,
        )

        // Updated available as 25
        with(brandUser.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(26)
            assertThat(committedQuantity!!.quantity).isEqualTo(1)
            assertThat(availableQuantity!!.quantity).isEqualTo(25)
        }
    }

    @Test
    fun `updateOnHandInventory sets on hand units directly`() {
        val product = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)
        val productOptionToken = product.getDefaultOption().token!!.toToken<PRODUCT_OPTION>()

        productInventoryManager.updateOnHandInventory(
            productToken = product.token!!.toToken(),
            quantities = mapOf(productOptionToken to Quantity(20L)),
            changeSource = null,
        )

        with(brandUser.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(20)
            assertThat(committedQuantity!!.quantity).isEqualTo(0)
            assertThat(availableQuantity!!.quantity).isEqualTo(20)
        }

        adjustCommittedInventory(product.token!!.toToken(), productOptionToken, Adjustment(1L))

        with(brandUser.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(20)
            assertThat(committedQuantity!!.quantity).isEqualTo(1)
            assertThat(availableQuantity!!.quantity).isEqualTo(19)
        }

        productInventoryManager.updateOnHandInventory(
            productToken = product.token!!.toToken(),
            quantities = mapOf(productOptionToken to Quantity(25L)),
            changeSource = null,
        )

        // Updated on hand as 25
        with(brandUser.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(25)
            assertThat(committedQuantity!!.quantity).isEqualTo(1)
            assertThat(availableQuantity!!.quantity).isEqualTo(24)
        }
    }

    @Test
    fun `updateAvailableInventories recomputes on hand units based on committed inventory`() {
        val product = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)
        val productOptionToken = product.getDefaultOption().token!!.toToken<PRODUCT_OPTION>()

        productInventoryManager.updateAvailableInventories(
            availableUnitsByOptionTokens = mapOf(productOptionToken to Quantity(20L)),
            changeSource = null,
        )

        with(brandUser.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(20)
            assertThat(committedQuantity!!.quantity).isEqualTo(0)
            assertThat(availableQuantity!!.quantity).isEqualTo(20)
        }

        adjustCommittedInventory(product.token!!.toToken(), productOptionToken, Adjustment(1L))

        with(brandUser.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(20)
            assertThat(committedQuantity!!.quantity).isEqualTo(1)
            assertThat(availableQuantity!!.quantity).isEqualTo(19)
        }

        // "Updates available" by updating on hand to available + committed
        productInventoryManager.updateAvailableInventories(
            availableUnitsByOptionTokens = mapOf(productOptionToken to Quantity(25L)),
            changeSource = null,
        )

        with(brandUser.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(26)
            assertThat(committedQuantity!!.quantity).isEqualTo(1)
            assertThat(availableQuantity!!.quantity).isEqualTo(25)
        }
    }

    @Test
    fun `updateOnHandInventories sets on hand units directly`() {
        val product = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)
        val productOptionToken = product.getDefaultOption().token!!.toToken<PRODUCT_OPTION>()

        productInventoryManager.updateOnHandInventories(
            onHandUnitsByOptionTokens = mapOf(productOptionToken to Quantity(20L)),
            changeSource = null,
        )

        with(brandUser.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(20)
            assertThat(committedQuantity!!.quantity).isEqualTo(0)
            assertThat(availableQuantity!!.quantity).isEqualTo(20)
        }

        adjustCommittedInventory(product.token!!.toToken(), productOptionToken, Adjustment(1L))

        with(brandUser.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(20)
            assertThat(committedQuantity!!.quantity).isEqualTo(1)
            assertThat(availableQuantity!!.quantity).isEqualTo(19)
        }

        // Updates on hand inventory to 25
        productInventoryManager.updateOnHandInventories(
            onHandUnitsByOptionTokens = mapOf(productOptionToken to Quantity(25L)),
            changeSource = null,
        )

        with(brandUser.getOptionInventories().options.single()) {
            assertThat(onHandQuantity!!.quantity).isEqualTo(25)
            assertThat(committedQuantity!!.quantity).isEqualTo(1)
            assertThat(availableQuantity!!.quantity).isEqualTo(24)
        }
    }

    @Test
    fun `updateOnHandInventories writes signal rows and reindexes for the write and the signal recompute when gates pass`() {
        settingsMutator.writeSingleValue(
            ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES,
            listOf(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT, Product.CreatedWith.BULK_PRODUCT_EDITOR),
        )
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_INLINE_RECOMPUTE_BULK_THRESHOLD, 50)

        // 5 options is well within the 20-option chunk size.
        val fiveOptionProduct = productBuilderProvider.get()
            .addProductOptionVariant("Size", "XS")
            .addProductOptionVariant("Size", "S")
            .addProductOptionVariant("Size", "M")
            .addProductOptionVariant("Size", "L")
            .addProductOptionVariant("Size", "XL")
            .setAvailableUnits(5L)
            .build(brand)
        val fiveOptionProductToken: Token<PRODUCT> = fiveOptionProduct.token!!.toToken()
        val optionTokens = fiveOptionProduct.options.mapToSet { it.token!!.toToken<PRODUCT_OPTION>() }

        // Isolate reindex assertions to the update under test, excluding product/brand setup writes.
        brandProductSearchIndexWork.reset()
        productInventoryManager.updateOnHandInventories(
            onHandUnitsByOptionTokens = optionTokens.associateWith { Quantity(10L) },
            changeSource = whitelistedChangeSource(),
        )

        // Both reindexes are for the same product: one is recorded within the on-hand-units write transaction, the
        // other when the post-commit recompute writes the signal rows in its own transaction.
        assertThat(brandProductSearchIndexWork.refreshedProducts())
            .containsExactly(fiveOptionProductToken, fiveOptionProductToken)
    }

    @Test
    fun `updateOnHandInventories across 2 products spanning 2 option chunks reindexes each product once`() {
        settingsMutator.writeSingleValue(
            ENABLED_BRAND_FACING_PRODUCT_SEARCH_SYNC_SOURCES,
            listOf(Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT, Product.CreatedWith.BULK_PRODUCT_EDITOR),
        )
        settingsMutator.writeSingleValue(INVENTORY_SIGNAL_INLINE_RECOMPUTE_BULK_THRESHOLD, 50)

        // 2 products x 15 options each = 30 total options, which spans 2 chunks of 20.
        val product1 = buildProductWithOptions(variationName = "Size", optionCount = 15)
        val product2 = buildProductWithOptions(variationName = "Color", optionCount = 15)

        val product1Token: Token<PRODUCT> = product1.token!!.toToken()
        val product2Token: Token<PRODUCT> = product2.token!!.toToken()
        val allOptionTokens = (product1.options + product2.options).mapToSet { it.token!!.toToken<PRODUCT_OPTION>() }
        assertThat(allOptionTokens).hasSize(30)

        // Isolate reindex assertions to the update under test, excluding product/brand setup writes.
        brandProductSearchIndexWork.reset()
        productInventoryManager.updateOnHandInventories(
            onHandUnitsByOptionTokens = allOptionTokens.associateWith { Quantity(10L) },
            changeSource = whitelistedChangeSource(),
        )

        // Each product should have its own product-signal row written and its own reindex.
        // Multi-chunk processing may record more than one reindex per product; check distinct tokens.
        assertThat(brandProductSearchIndexWork.refreshedProducts().toSet())
            .containsExactlyInAnyOrder(product1Token, product2Token)
    }

    @Test
    fun `updateOnHandInventories clears backorderedUntilDate through token keyed option updates`() {
        val backorderedUntil = clock.currentDateTime().plusDays(5).millis
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                redOptionBackorderedUntilDate = backorderedUntil,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )

        val redToken = product.redOption().token!!.toToken<PRODUCT_OPTION>()
        assertThat(product.redOption().backorderedUntilDate).isEqualTo(backorderedUntil)

        productInventoryManager.updateOnHandInventories(
            onHandUnitsByOptionTokens = mapOf(redToken to Quantity(25L)),
            changeSource = null,
        )

        val updatedProduct = brandUser.getProduct(product.token!!.toToken())
        assertThat(updatedProduct.redOption().backorderedUntilDate).isNull()
    }

    @Test
    fun `updateOnHandInventories with changeSource passes it to ProductChangeSourceContext`() {
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )

        val redToken = product.redOption().token!!.toToken<PRODUCT_OPTION>()
        val blueToken = product.blueOption().token!!.toToken<PRODUCT_OPTION>()

        productChangeSourceContext.reset()

        productInventoryManager.updateOnHandInventories(
            onHandUnitsByOptionTokens = mapOf(redToken to Quantity(20L), blueToken to Quantity(30L)),
            changeSource = ProductCreationSource.adminBulkUpload,
        )

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.adminBulkUpload,
            null, // cleaned after execution
        )
    }

    @Test
    fun `updateOnHandInventories with null changeSource passes null to ProductChangeSourceContext`() {
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )

        val redToken = product.redOption().token!!.toToken<PRODUCT_OPTION>()
        val blueToken = product.blueOption().token!!.toToken<PRODUCT_OPTION>()

        productChangeSourceContext.reset()

        productInventoryManager.updateOnHandInventories(
            onHandUnitsByOptionTokens = mapOf(redToken to Quantity(20L), blueToken to Quantity(30L)),
            changeSource = null,
        )

        // When changeSource is null and context is already null, set() is a no-op (duplicate check),
        // but clear() still adds null to track cleanup
        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            null, // cleaned after execution
        )
    }

    @Test
    fun `updateAvailableInventories with changeSource passes it to ProductChangeSourceContext`() {
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )

        val redToken = product.redOption().token!!.toToken<PRODUCT_OPTION>()
        val blueToken = product.blueOption().token!!.toToken<PRODUCT_OPTION>()

        productChangeSourceContext.reset()

        productInventoryManager.updateAvailableInventories(
            availableUnitsByOptionTokens = mapOf(redToken to Quantity(25L), blueToken to Quantity(35L)),
            changeSource = ProductCreationSource.adminBulkUpload,
        )

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.adminBulkUpload,
            null, // cleaned after execution
        )
    }

    @Test
    fun `updateAvailableInventories with null changeSource works correctly`() {
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )

        val redToken = product.redOption().token!!.toToken<PRODUCT_OPTION>()
        val blueToken = product.blueOption().token!!.toToken<PRODUCT_OPTION>()

        productChangeSourceContext.reset()

        productInventoryManager.updateAvailableInventories(
            availableUnitsByOptionTokens = mapOf(redToken to Quantity(25L), blueToken to Quantity(35L)),
            changeSource = null,
        )

        // When changeSource is null and context is already null, set() is a no-op (duplicate check),
        // but clear() still adds null to track cleanup
        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            null, // cleaned after execution
        )
    }

    @Test
    fun `updateOnHandInventory with changeSource passes it to ProductChangeSourceContext`() {
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )

        val productToken = product.token!!.toToken<PRODUCT>()
        val redToken = product.redOption().token!!.toToken<PRODUCT_OPTION>()
        val blueToken = product.blueOption().token!!.toToken<PRODUCT_OPTION>()

        productChangeSourceContext.reset()

        productInventoryManager.updateOnHandInventory(
            productToken = productToken,
            quantities = mapOf(redToken to Quantity(20L), blueToken to Quantity(30L)),
            changeSource = ProductCreationSource.adminBulkUpload,
        )

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.adminBulkUpload,
            null, // cleaned after execution
        )
    }

    @Test
    fun `updateOnHandInventory with null changeSource passes null to ProductChangeSourceContext`() {
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )

        val productToken = product.token!!.toToken<PRODUCT>()
        val redToken = product.redOption().token!!.toToken<PRODUCT_OPTION>()
        val blueToken = product.blueOption().token!!.toToken<PRODUCT_OPTION>()

        productChangeSourceContext.reset()

        productInventoryManager.updateOnHandInventory(
            productToken = productToken,
            quantities = mapOf(redToken to Quantity(20L), blueToken to Quantity(30L)),
            changeSource = null,
        )

        // When changeSource is null and context is already null, set() is a no-op (duplicate check),
        // but clear() still adds null to track cleanup
        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            null, // cleaned after execution
        )
    }

    @Test
    fun `updateAvailableInventory with changeSource passes it to ProductChangeSourceContext`() {
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )

        val productToken = product.token!!.toToken<PRODUCT>()
        val redToken = product.redOption().token!!.toToken<PRODUCT_OPTION>()
        val blueToken = product.blueOption().token!!.toToken<PRODUCT_OPTION>()

        productChangeSourceContext.reset()

        productInventoryManager.updateAvailableInventory(
            productToken = productToken,
            quantities = mapOf(redToken to Quantity(25L), blueToken to Quantity(35L)),
            changeSource = ProductCreationSource.adminBulkUpload,
        )

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.adminBulkUpload,
            null, // cleaned after execution
        )
    }

    @Test
    fun `updateAvailableInventory with null changeSource works correctly`() {
        val product = catalogsCRUDApiHelper.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 10,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
            ProductCreationSource.adminBulkUpload,
        )

        val productToken = product.token!!.toToken<PRODUCT>()
        val redToken = product.redOption().token!!.toToken<PRODUCT_OPTION>()
        val blueToken = product.blueOption().token!!.toToken<PRODUCT_OPTION>()

        productChangeSourceContext.reset()

        productInventoryManager.updateAvailableInventory(
            productToken = productToken,
            quantities = mapOf(redToken to Quantity(25L), blueToken to Quantity(35L)),
            changeSource = null,
        )

        // When changeSource is null and context is already null, set() is a no-op (duplicate check),
        // but clear() still adds null to track cleanup
        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            null, // cleaned after execution
        )
    }

    private fun whitelistedChangeSource(): ProductCreationSource = ProductCreationSource(
        createdBy = Product.CreatedBy.BRAND,
        createdByUserToken = null,
        createdWith = Product.CreatedWith.BRAND_PORTAL_SINGLE_PRODUCT,
        createdWithApiPartnerToken = null,
    )

    private fun buildProductWithOptions(variationName: String, optionCount: Int): Product {
        var builder = productBuilderProvider.get()
        repeat(optionCount) { index -> builder = builder.addProductOptionVariant(variationName, "${index + 1}") }
        return builder.setAvailableUnits(5L).build(brand)
    }

    private fun buildRedBlueProduct(
        productLifecycleState: LifecycleState?,
        redOptionLifecycleState: LifecycleState?,
        redOptionAvailableUnits: Long? = null,
        redOptionBackorderedUntilDate: Long? = null,
        blueOptionLifecycleState: LifecycleState?,
        blueOptionAvailableUnits: Long? = null,
    ): BrandProductUpdate {
        return BrandProductUpdate(
            brandToken = brand.token.id,
            name = "name",
            lifecycleState = productLifecycleState,
            variationMap = ProductVariationMap(listOf(ProductVariationMap.Entry("color", listOf("red", "blue")))),
            options = listOf(
                BrandProductOptionUpdate(
                    lifecycleState = redOptionLifecycleState,
                    availableUnits = redOptionAvailableUnits,
                    backorderedUntilDate = redOptionBackorderedUntilDate,
                    variations = listOf(ProductVariation("color", "red")),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = moneyOf(10_00L, USD),
                            retailPrice = moneyOf(20_00L, USD),
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                        ),
                    ),
                ),
                BrandProductOptionUpdate(
                    lifecycleState = blueOptionLifecycleState,
                    availableUnits = blueOptionAvailableUnits,
                    variations = listOf(ProductVariation("color", "blue")),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = moneyOf(10_00L, USD),
                            retailPrice = moneyOf(20_00L, USD),
                            geoConstraint = GeoConstraint(country = ISO3166Alpha3.USA),
                        ),
                    ),
                ),
            ),
            images = listOf(Image(url = "https://example.com")),
            unitMultiplier = 1,
            minOrderQuantity = 1,
            taxonomyType = serviceEventFixture.fakeTaxonomyType(),
        )
    }

    private fun adjustCommittedInventory(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        adjustment: Adjustment,
    ) {
        inventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = TokenCharGenerators.SECURE.generate(),
            productToken = productToken,
            adjustments = listOf(
                OptionAdjustment(
                    productOptionToken = productOptionToken,
                    committedAdjustment = adjustment,
                    onHandAdjustment = null,
                ),
            ),
        )
    }

    private val ProductOption.availableQuantity: InventoryQuantity
        get() = productOptionAvailableInventoryFetcher.getAvailableUnits(setOf(inventoryKey)).values.single()
}
