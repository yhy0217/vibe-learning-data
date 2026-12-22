package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.createProductVariationMap
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProducer
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.LayoutEnrichmentExecutor
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraph
import com.faire.layout_compiler.product_tiles.ProvidedLayoutEntities
import com.faire.layout_compiler.product_tiles.adapters.ProductPreorderabilityInfoProducer
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.InitialProducts
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.ProductsAlreadyEnhanced
import com.faire.layout_compiler.product_tiles.producers.LayoutBackInStockNotificationProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutBrandProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutBrandTokenProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutEnhancedProductsProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutLocalizedProductDataProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutPrepackDataProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutPrepackOptionAvailableInventoryProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutPrepackOptionAvailableInventoryProducer.ForPrePack
import com.faire.layout_compiler.product_tiles.producers.LayoutProductAutoCapitalizationValuesProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutQuickAddOptionAvailableInventoryProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutQuickAddOptionAvailableInventoryProducer.ForQuickAdd
import com.faire.layout_compiler.product_tiles.producers.LayoutQuickAddProductProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutRetailerProducer
import com.faire.layout_compiler.product_tiles.producers.LayoutWireProductProducer
import com.faire.layout_compiler.product_tiles.producers.RetailerProductBoardTokensProducer
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product.State
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductVariationType
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val IMPRESSION_ID = "impression-id"

/**
 * This test should be replaced with a rendering test once the rendering graph is created.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileEnrichmentQuickAddParityTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productCatalogDataTestProducerGraph: ProductCatalogDataTestProducerGraphImplementation

    @Inject
    private lateinit var layoutRpcProductTileDataWithBrandsProducerGraph: LayoutRpcProductTileDataWithBrandsProducerGraph

    private lateinit var brand: BrandEvent

    private data class ProductData(
        val catalogData: ProductCatalogData,
        val legacyTile: ProductTileData,
    )

    @BeforeEach
    fun beforeEach() {
        brand = testSetupHelper.createBrand(name = "Coffee Brand", initialProductCount = 0)
    }

    @Test
    fun `single-option product gets its option, case size and minimum order quantity`() {
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            unitMultiplier = 6L,
            minOrderQuantity = 2L,
            createProductOption = false,
        )
        val option = createOption(product)

        val (catalogData, legacyTile) = produceProductData(product)

        assertThat(catalogData.toQuickAddOption()).isEqualTo(legacyTile.quickAdd?.quickAddOption)
        with(catalogData) {
            assertThat(singleOptionToken).isEqualTo(option.token.id)
            assertThat(singleOptionUnitMultiplier).isEqualTo(6L)
            assertThat(singleOptionMinOrderQuantity).isEqualTo(2L)
            assertThat(singleOptionItemsPerPrepack).isNull()
        }
    }

    @Test
    fun `single-option product gets the option's available inventory`() {
        val product = testSetupHelper.createProductForBrand(brand.token, createProductOption = false)
        val option = createOption(product)
        testSetupHelper.setProductOptionAvailableQuantity(option, InventoryQuantity.Quantity.get(7L))

        val (catalogData, legacyTile) = produceProductData(product)

        assertThat(catalogData.toQuickAddOption()).isEqualTo(legacyTile.quickAdd?.quickAddOption)
        assertThat(catalogData.singleOptionAvailableUnits).isEqualTo(7L)
    }

    @Test
    fun `prepack product gets the prepack with a case size of one and its items per prepack`() {
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            unitMultiplier = 6L,
            minOrderQuantity = 2L,
            createProductOption = false,
        )
        createPrepack(product, quantities = listOf(1L, 2L, 2L, 1L))

        val (catalogData, legacyTile) = produceProductData(product)

        assertThat(catalogData.toQuickAddOption()).isEqualTo(legacyTile.quickAdd?.quickAddOption)
        with(catalogData) {
            assertThat(singleOptionUnitMultiplier).isEqualTo(1L)
            assertThat(singleOptionMinOrderQuantity).isEqualTo(1L)
            assertThat(singleOptionItemsPerPrepack).isEqualTo(6L)
        }
    }

    @Test
    fun `sold-out product falls back to its only sold-out option`() {
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            state = SALES_PAUSED,
            unitMultiplier = 6L,
            createProductOption = false,
        )
        val option = createOption(product, state = SALES_PAUSED)

        val (catalogData, legacyTile) = produceProductData(product)

        assertThat(catalogData.toQuickAddOption()).isEqualTo(legacyTile.quickAdd?.quickAddOption)
        with(catalogData) {
            assertThat(singleOptionToken).isEqualTo(option.token.id)
            assertThat(singleOptionUnitMultiplier).isEqualTo(6L)
        }
    }

    private fun produceProductData(product: ProductEvent): ProductData {
        return retailerUserTesterFactory.create().inSession {
            val pageProducts = listOf(ProductForEnrichment(token = product.token, impressionId = IMPRESSION_ID))
            ProductData(
                catalogData = productCatalogDataTestProducerGraph.produce(pageProducts = pageProducts)
                    .getValue(product.token),
                legacyTile = layoutRpcProductTileDataWithBrandsProducerGraph.produce(
                    productTokens = listOf(product.token),
                    productsByRenderingConfig = mapOf(LegacyRenderingConfig.DISCOVER to listOf(product.token)),
                    products = pageProducts,
                    displayPage = ComponentDisplayPage.HOMEPAGE,
                ).products.values.single().single(),
            )
        }
    }

    private fun ProductCatalogData.toQuickAddOption(): ProductTileData.QuickAddOption {
        return ProductTileData.QuickAddOption(
            optionToken = singleOptionToken,
            optionUnitMultiplier = singleOptionUnitMultiplier,
            optionMinOrderQuantity = singleOptionMinOrderQuantity,
            optionAvailableUnits = singleOptionAvailableUnits,
            optionItemsPerPrepack = singleOptionItemsPerPrepack,
        )
    }

    private fun createOption(product: ProductEvent, state: State = FOR_SALE): ProductOptionEvent {
        return testSetupHelper.createProductOption(productToken = product.token, brandToken = brand.token, state = state)
    }

    private fun createPrepack(product: ProductEvent, quantities: List<Long>) {
        serviceEventFixture.createProductVariationMap(
            productToken = product.token,
            brandToken = brand.token,
            ProductVariationMapEvent.Entry(
                name = "size",
                type = ProductVariationType.SIZE,
                values = listOf(
                    ProductVariationMapEvent.Value(value = "S", orderIndex = 0, images = listOf()),
                    ProductVariationMapEvent.Value(value = "M", orderIndex = 1, images = listOf()),
                ),
            ),
        )
        testSetupHelper.createPrepack(productToken = product.token, brandToken = brand.token, quantities = quantities)
    }
}

@ProducerGraph
@TagProductArea(ProductArea.PRODUCT_TILE)
@LayoutEnrichmentExecutor
@Dependency(LayoutBackInStockNotificationProducer::class)
@Dependency(LayoutBrandProducer::class)
@Dependency(LayoutBrandTokenProducer::class)
@Dependency(LayoutEnhancedProductsProducer::class)
@Dependency(LayoutLocalizedProductDataProducer::class)
@Dependency(LayoutPrepackDataProducer::class)
@Dependency(LayoutPrepackOptionAvailableInventoryProducer::class, ForPrePack::class)
@Dependency(LayoutProductAutoCapitalizationValuesProducer::class)
@Dependency(LayoutQuickAddOptionAvailableInventoryProducer::class, ForQuickAdd::class)
@Dependency(LayoutQuickAddProductProducer::class)
@Dependency(LayoutRetailerProducer::class)
@Dependency(LayoutWireProductProducer::class, InitialProducts::class)
@Dependency(ProductCatalogDataProducer::class)
@Dependency(ProductPreorderabilityInfoProducer::class)
@Dependency(RetailerProductBoardTokensProducer::class)
@Dependency(SessionDataProducer::class)
@Dependency(UniqueProductTokensProducer::class)
internal interface ProductCatalogDataTestProducerGraph : Producer {
    @Produces
    fun produce(
        pageProducts: List<ProductForEnrichment>,
        @ProductsAlreadyEnhanced productsAlreadyEnhanced: Boolean = false,
        providedLayoutEntities: ProvidedLayoutEntities? = null,
    ): Map<Token<PRODUCT>, ProductCatalogData>
}
