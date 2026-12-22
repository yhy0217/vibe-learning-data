package com.faire.layout_compiler.product_tiles.rendering

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.ProductAvailabilityInfoProvider
import com.faire.enrichment.products.ProductAvailabilityInfoProvider.StockStatus
import com.faire.enrichment.products.QuickAddGenerator
import com.faire.enrichment.products.producers.ProductTileExpectedShippingDateResolver
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductInfoLineTexts
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.proto.data.Product
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CASE_SIZE_TEXT = "Case of 6"
private val CONTAINER_KEY = ContainerKey("Container")
private val OTHER_CONTAINER_KEY = ContainerKey("OtherContainer")
private const val AVAILABILITY_INFO = "Only 5 left"
private const val PREORDER_AVAILABILITY_INFO = "Preorder"
private const val EXPECTED_SHIPPING_DATE = "Ships Mar 3 - Mar 10"
private const val UNIT_MULTIPLIER = 6L
private const val SINGLE_OPTION_UNIT_MULTIPLIER = 1L
private const val PER_STYLE_MIN_ORDER_QUANTITY = 3L
private const val AVAILABLE_UNITS = 5L
private const val EXPECTED_SHIP_DATE = 1_700_000_000_000L
private const val EXPECTED_SHIP_WINDOW_DAYS = 7L

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductInfoLineTextsProducerTest {
    private val quickAddGenerator = mockk<QuickAddGenerator>()
    private val productAvailabilityInfoProvider = mockk<ProductAvailabilityInfoProvider>()
    private val productTileExpectedShippingDateResolver = mockk<ProductTileExpectedShippingDateResolver>()
    private val producer = ProductInfoLineTextsProducer(
        quickAddGenerator = quickAddGenerator,
        productAvailabilityInfoProvider = productAvailabilityInfoProvider,
        productTileExpectedShippingDateResolver = productTileExpectedShippingDateResolver,
    )

    private val productToken = Token.generate<PRODUCT>()

    @Test
    fun `builds the three texts from the tile's info line inputs`() {
        every {
            quickAddGenerator.getCaseSizeText(
                hasPrepacksAvailable = true,
                perStyleMinOrderQuantity = PER_STYLE_MIN_ORDER_QUANTITY,
                unitMultiplier = UNIT_MULTIPLIER,
            )
        } returns CASE_SIZE_TEXT
        every {
            productAvailabilityInfoProvider.getAvailabilityInfoText(
                hasMixedShipDates = true,
                isPreorderable = true,
                stockStatus = StockStatus(
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    state = Product.State.FOR_SALE,
                    allowSalesWhenOutOfStock = true,
                    onlyProductOptionAvailableUnits = AVAILABLE_UNITS,
                    caseSize = SINGLE_OPTION_UNIT_MULTIPLIER,
                ),
            )
        } returns AVAILABILITY_INFO
        every {
            productTileExpectedShippingDateResolver.resolve(
                expectedShipDate = EXPECTED_SHIP_DATE,
                expectedShipWindowDays = EXPECTED_SHIP_WINDOW_DAYS,
                preorderable = true,
                hasAts = true,
                hasMixedShipDates = true,
                canViewPreorderable = true,
                inStockLeadTimeText = null,
            )
        } returns EXPECTED_SHIPPING_DATE

        val texts = producer.produces(containerTiles(tile()))

        assertThat(texts.getValue(CONTAINER_KEY)).isEqualTo(
            mapOf(
                productToken to ProductInfoLineTexts(
                    caseSizeText = CASE_SIZE_TEXT,
                    availabilityInfo = AVAILABILITY_INFO,
                    expectedShippingDate = EXPECTED_SHIPPING_DATE,
                ),
            ),
        )
    }

    @Test
    fun `uses the product's unit multiplier as the case size when the product has no single option`() {
        every {
            productAvailabilityInfoProvider.getAvailabilityInfoText(
                hasMixedShipDates = true,
                isPreorderable = true,
                stockStatus = StockStatus(
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    state = Product.State.FOR_SALE,
                    allowSalesWhenOutOfStock = true,
                    onlyProductOptionAvailableUnits = null,
                    caseSize = UNIT_MULTIPLIER,
                ),
            )
        } returns null
        every { quickAddGenerator.getCaseSizeText(any(), any(), any()) } returns CASE_SIZE_TEXT
        every { productTileExpectedShippingDateResolver.resolve(any(), any(), any(), any(), any(), any(), any()) } returns null

        val texts = producer.produces(
            containerTiles(
                tile().copy(
                    product = tile().product!!.copy(singleOptionUnitMultiplier = null, singleOptionAvailableUnits = null),
                ),
            ),
        )

        assertThat(texts.getValue(CONTAINER_KEY).getValue(productToken).availabilityInfo).isNull()
    }

    @Test
    fun `keeps the preorder availability text and leaves the case size empty when the tile has no stock inputs`() {
        every {
            productAvailabilityInfoProvider.getAvailabilityInfoText(
                hasMixedShipDates = false,
                isPreorderable = true,
                stockStatus = null,
            )
        } returns PREORDER_AVAILABILITY_INFO
        every { productTileExpectedShippingDateResolver.resolve(any(), any(), any(), any(), any(), any(), any()) } returns null

        val texts = producer.produces(
            containerTiles(ProductTileData(product = ProductTileData.Product(token = productToken.id, preorderable = true))),
        )

        assertThat(texts.getValue(CONTAINER_KEY)).isEqualTo(
            mapOf(
                productToken to ProductInfoLineTexts(
                    caseSizeText = null,
                    availabilityInfo = PREORDER_AVAILABILITY_INFO,
                    expectedShippingDate = null,
                ),
            ),
        )
    }

    @Test
    fun `produces each container's texts and skips tiles without a product token`() {
        every { productAvailabilityInfoProvider.getAvailabilityInfoText(any(), any(), any<StockStatus>()) } returns null
        every { productTileExpectedShippingDateResolver.resolve(any(), any(), any(), any(), any(), any(), any()) } returns null
        val tile = ProductTileData(product = ProductTileData.Product(token = productToken.id))

        val texts = producer.produces(
            mapOf(
                CONTAINER_KEY to listOf(tile, ProductTileData(product = ProductTileData.Product(token = null))),
                OTHER_CONTAINER_KEY to listOf(tile, ProductTileData(product = null)),
            ),
        )

        assertThat(texts.keys).containsExactlyInAnyOrder(CONTAINER_KEY, OTHER_CONTAINER_KEY)
        assertThat(texts.values).allSatisfy { assertThat(it).containsOnlyKeys(productToken) }
    }

    private fun containerTiles(vararg tiles: ProductTileData): Map<ContainerKey, List<ProductTileData>> {
        return mapOf(CONTAINER_KEY to tiles.toList())
    }

    private fun tile(): ProductTileData {
        return ProductTileData(
            product = ProductTileData.Product(
                token = productToken.id,
                state = Product.State.FOR_SALE,
                perStyleMinOrderQuantity = PER_STYLE_MIN_ORDER_QUANTITY,
                expectedShipDate = EXPECTED_SHIP_DATE,
                expectedShipWindowDays = EXPECTED_SHIP_WINDOW_DAYS,
                preorderable = true,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                caseSizeUnitMultiplier = UNIT_MULTIPLIER,
                singleOptionUnitMultiplier = SINGLE_OPTION_UNIT_MULTIPLIER,
                singleOptionAvailableUnits = AVAILABLE_UNITS,
                hasPrepacksAvailable = true,
                allowSalesWhenOutOfStock = true,
                hasAts = true,
                hasMixedShipDates = true,
                canViewPreorderable = true,
            ),
        )
    }
}
