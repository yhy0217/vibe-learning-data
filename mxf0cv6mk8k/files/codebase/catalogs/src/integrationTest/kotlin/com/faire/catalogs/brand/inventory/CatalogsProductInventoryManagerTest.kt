package com.faire.catalogs.brand.inventory

import com.faire.api.NotFoundException
import com.faire.api.SessionException
import com.faire.api.isInstanceOf
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.createProduct
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.products
import com.faire.catalogs.taxonomy.fakeTaxonomyType
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.updateOptionInventories
import com.faire.catalogs.test.inventory.updateProductInventory
import com.faire.catalogs.test.users.MakerEditorUserTester
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.adminBulkUpload
import com.faire.product.blueOption
import com.faire.product.redOption
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.inventoryKey
import com.faire.products.inventory.isQuantity
import com.faire.products.inventory.isUntracked
import com.faire.proto.data.Image
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.UpdateInventoryRequest
import com.faire.proto.data.UpdateInventoryRequest.InventoryUpdate
import com.faire.proto.data.UpdateOptionInventoriesRequest
import com.faire.proto.data.UpdateOptionInventoriesRequest.OptionUpdate
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class CatalogsProductInventoryManagerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var makerEditorUserTesterFactory: MakerEditorUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `update inventory api`() {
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
        val redToken = product.redOption().token.toString()
        val blueToken = product.blueOption().token.toString()

        val request = UpdateInventoryRequest(
            onHandUpdatesByToken = mapOf(redToken to InventoryUpdate(11L), blueToken to InventoryUpdate(99999L)),
        )
        with(brandUser.updateProductInventory(product, request).product!!) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(redOption().state).isEqualTo(FOR_SALE)
            assertThat(redOption().availableQuantity).isQuantity(11L)
            assertThat(blueOption().state).isEqualTo(FOR_SALE)
            assertThat(blueOption().availableQuantity).isQuantity(99999L)
        }

        val request2 = UpdateInventoryRequest(
            onHandUpdatesByToken = mapOf(
                redToken to InventoryUpdate(22L),
                blueToken to InventoryUpdate(null),
            ),
        )
        with(brandUser.updateProductInventory(product, request2).product!!) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(redOption().state).isEqualTo(FOR_SALE)
            assertThat(redOption().availableQuantity).isQuantity(22L)
            assertThat(blueOption().state).isEqualTo(FOR_SALE)
            assertThat(blueOption().availableQuantity).isUntracked()
        }

        val makerEditorUserTester = makerEditorUserTesterFactory.create()

        val request3 = UpdateInventoryRequest(
            onHandUpdatesByToken = mapOf(
                redToken to InventoryUpdate(44L),
                blueToken to InventoryUpdate(null),
            ),
        )
        with(makerEditorUserTester.updateProductInventory(product, request3).product!!) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(redOption().state).isEqualTo(FOR_SALE)
            assertThat(redOption().availableQuantity).isQuantity(44L)
            assertThat(blueOption().state).isEqualTo(FOR_SALE)
            assertThat(blueOption().availableQuantity).isUntracked()
        }
    }

    @Test
    fun `update option inventories api`() {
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

        val redToken = product.redOption().token.toString()
        val blueToken = product.blueOption().token.toString()

        val request = UpdateOptionInventoriesRequest(
            onHandUpdatesByToken = mapOf(
                redToken to OptionUpdate(11L),
                blueToken to OptionUpdate(99999L),
            ),
        )

        brandUser.updateOptionInventories(request)
        with(brandUser.products.single()) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(redOption().state).isEqualTo(FOR_SALE)
            assertThat(redOption().availableQuantity).isQuantity(11L)
            assertThat(blueOption().state).isEqualTo(FOR_SALE)
            assertThat(blueOption().availableQuantity).isQuantity(99999L)
        }
    }

    @Test
    fun `update option inventory api do nothing if not product owner`() {
        val brand1User = brandUser
        val brand2User = brandUserTesterFactory.signUp(brandBuilderProvider.get().build())

        val brand1Product = brand1User.createProduct(
            buildRedBlueProduct(
                productLifecycleState = PUBLISHED,
                redOptionLifecycleState = PUBLISHED,
                redOptionAvailableUnits = 5,
                blueOptionLifecycleState = PUBLISHED,
                blueOptionAvailableUnits = 10,
            ),
        ).product!!

        val redToken = brand1Product.redOption().token.toString()
        val blueToken = brand1Product.blueOption().token.toString()

        val request = UpdateOptionInventoriesRequest(
            onHandUpdatesByToken = mapOf(
                redToken to OptionUpdate(11L),
                blueToken to OptionUpdate(99999L),
            ),
        )

        // brand2User tries to update brand1User's product, assert that nothing changes for product after the request
        assertThatThrownBy {
            brand2User.updateOptionInventories(request)
        }.isInstanceOf<NotFoundException>()

        with(brand1User.products.single()) {
            assertThat(state).isEqualTo(FOR_SALE)
            assertThat(redOption().state).isEqualTo(FOR_SALE)
            assertThat(redOption().availableQuantity).isQuantity(5L)
            assertThat(blueOption().state).isEqualTo(FOR_SALE)
            assertThat(blueOption().availableQuantity).isQuantity(10L)
        }
    }

    @Test
    fun `update inventory api errors if not product owner`() {
        val brand1User = brandUser
        val brand2 = brandBuilderProvider.get().build()

        val product1 = productBuilderProvider.get().build(brand)
        val product2 = productBuilderProvider.get().build(brand2)

        assertThatThrownBy {
            brand1User.updateProductInventory(product2, UpdateInventoryRequest())
        }.isInstanceOf<SessionException>()

        // no throw
        brand1User.updateProductInventory(product1, UpdateInventoryRequest())
    }

    private fun buildRedBlueProduct(
        productLifecycleState: LifecycleState?,
        redOptionLifecycleState: LifecycleState?,
        redOptionAvailableUnits: Long? = null,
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

    private val ProductOption.availableQuantity: InventoryQuantity
        get() = productOptionAvailableInventoryFetcher.getAvailableUnits(setOf(inventoryKey)).values.single()
}
