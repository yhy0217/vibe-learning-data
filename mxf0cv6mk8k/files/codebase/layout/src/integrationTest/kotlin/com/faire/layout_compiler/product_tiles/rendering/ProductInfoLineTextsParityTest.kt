package com.faire.layout_compiler.product_tiles.rendering

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductInfoLineTexts
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraph
import com.faire.layout_compiler.product_tiles.enrichment.ProductTileEnrichmentProducerGraph
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val IMPRESSION_ID = "impression-id"
private const val PREORDER_WINDOW_DAYS = 7
private const val PREORDER_SHIPS_IN_DAYS = 30
private const val LOW_INVENTORY_UNITS = 5L
private val CONTAINER_KEY = ContainerKey("Container")

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductInfoLineTextsParityTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productTileEnrichmentProducerGraph: ProductTileEnrichmentProducerGraph

    @Inject
    private lateinit var productInfoLineTextsProducer: ProductInfoLineTextsProducer

    @Inject
    private lateinit var layoutRpcProductTileDataWithBrandsProducerGraph: LayoutRpcProductTileDataWithBrandsProducerGraph

    private lateinit var brand: BrandEvent

    private data class InfoLineTexts(
        val rendered: ProductInfoLineTexts,
        val legacy: ProductInfoLineTexts,
    )

    @BeforeEach
    fun beforeEach() {
        brand = testSetupHelper.createBrand(name = "Coffee Brand", initialProductCount = 0)
        testSetupHelper.updateShopPreferencesHidePreorderableProducts(brand.token, hidePreorderableProducts = false)
    }

    @Test
    fun `in-stock product with low inventory shows its case size and low stock`() {
        val product = testSetupHelper.createProductForBrand(brand.token, createProductOption = false)
        val option = testSetupHelper.createProductOption(productToken = product.token, brandToken = brand.token)
        testSetupHelper.setProductOptionAvailableQuantity(option, InventoryQuantity.Quantity.get(LOW_INVENTORY_UNITS))

        val (rendered, legacy) = produceInfoLineTexts(product)

        assertThat(rendered).isEqualTo(legacy)
        assertThat(rendered).isEqualTo(
            ProductInfoLineTexts(
                caseSizeText = "Case of 1",
                availabilityInfo = "Only 5 left",
                expectedShippingDate = null,
            ),
        )
    }

    @Test
    fun `single-option product with customizations shows low stock`() {
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            hasActiveCustomizations = true,
            createProductOption = false,
        )
        val option = testSetupHelper.createProductOption(productToken = product.token, brandToken = brand.token)
        testSetupHelper.setProductOptionAvailableQuantity(option, InventoryQuantity.Quantity.get(LOW_INVENTORY_UNITS))

        val (rendered, legacy) = produceInfoLineTexts(product)

        assertThat(rendered).isEqualTo(legacy)
        assertThat(rendered.availabilityInfo).isEqualTo("Only 5 left")
    }

    @Test
    fun `preorder product shows the preorder availability line and its expected shipping date`() {
        val shipDate = clock.currentDateTime().plusDays(PREORDER_SHIPS_IN_DAYS)
        val product = testSetupHelper.createProductForBrand(
            brand.token,
            preorderable = true,
            expectedShipDate = shipDate,
            expectedShipWindowDays = PREORDER_WINDOW_DAYS,
            createProductOption = false,
        )
        testSetupHelper.createProductOption(
            productToken = product.token,
            brandToken = brand.token,
            orderabilityType = PREORDER,
            expectedShipDate = shipDate,
            expectedShipWindowDays = PREORDER_WINDOW_DAYS,
        )

        val (rendered, legacy) = produceInfoLineTexts(product)

        assertThat(rendered).isEqualTo(legacy)
        with(rendered) {
            assertThat(availabilityInfo).isEqualTo("Preorder")
            assertThat(expectedShippingDate).startsWith("Ships ")
        }
    }

    private fun produceInfoLineTexts(product: ProductEvent): InfoLineTexts {
        return retailerUserTesterFactory.create().inSession {
            val pageProducts = listOf(ProductForEnrichment(token = product.token, impressionId = IMPRESSION_ID))
            val enrichedTiles = productTileEnrichmentProducerGraph.produce(
                pageProducts = pageProducts,
                displayPage = ComponentDisplayPage.HOMEPAGE,
            )
            val legacyTile = layoutRpcProductTileDataWithBrandsProducerGraph.produce(
                productTokens = listOf(product.token),
                productsByRenderingConfig = mapOf(LegacyRenderingConfig.EVALUATE to listOf(product.token)),
                products = pageProducts,
                displayPage = ComponentDisplayPage.HOMEPAGE,
            ).products.values.single().single()

            InfoLineTexts(
                rendered = productInfoLineTextsProducer.produces(
                    mapOf(CONTAINER_KEY to enrichedTiles.productTilesByToken.values.toList()),
                ).getValue(CONTAINER_KEY).getValue(product.token),
                legacy = legacyTile.toInfoLineTexts(),
            )
        }
    }

    private fun ProductTileData.toInfoLineTexts(): ProductInfoLineTexts {
        return ProductInfoLineTexts(
            caseSizeText = caseSizeText,
            availabilityInfo = availabilityInfo,
            expectedShippingDate = expectedShippingDate,
        )
    }
}
