package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.enrichment.products.ProductPreorderabilityInfo
import com.faire.enrichment.products.QuickAddGenerator
import com.faire.enrichment.products.QuickAddProduct
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus
import com.faire.layout.product_tiles.presentation.ProductTileData.PreorderStatus
import com.faire.layout.retailers.ProductBoardMembership
import com.faire.product.AutoCapitalization
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.QuickAdd
import com.faire.test.Requirement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val FIRST_PURCHASABLE_AT = 1_700_000_000_000L
private const val TAXONOMY_TYPE_TOKEN = "tt_mugs"
private const val CAPITALIZED_NAME = "Capitalized Name"
private const val PER_STYLE_MIN_ORDER_QUANTITY = 3L
private const val UNCAPITALIZED_PRODUCT_COUNT = 12
private const val LOGGED_PRODUCT_TOKEN_SAMPLE_SIZE = 10
private const val OPTION_TOKEN = "po_option"
private const val UNIT_MULTIPLIER = 6L
private const val PRODUCT_UNIT_MULTIPLIER = 4L
private const val MIN_ORDER_QUANTITY = 2L
private const val AVAILABLE_UNITS = 24L
private const val ITEMS_PER_PREPACK = 12L
private const val EXPECTED_SHIP_DATE = 1_700_000_000_000L
private const val EXPECTED_SHIP_WINDOW_DAYS = 7L

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductCatalogDataProducerTest {
    private val quickAddGenerator = mockk<QuickAddGenerator>()
    private val producer = ProductCatalogDataProducer(quickAddGenerator)

    private val productToken = Token.generate<PRODUCT>()
    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        Logger.setInstances(FakeEnv(Env.TEST), Clock(), null, setOf(TestErrorAppender.getFactory()), null)
    }

    @AfterEach
    fun tearDown() {
        TestErrorAppender.reset()
    }

    @Test
    fun `maps each loaded product to its catalog data by product token`() {
        val otherProductToken = Token.generate<PRODUCT>()

        val catalogData = producer.produces(
            layoutProducts = listOf(
                LayoutProduct(
                    token = productToken.id,
                    brandToken = brandToken.id,
                    state = Product.State.SALES_PAUSED,
                    perStyleMinOrderQuantity = PER_STYLE_MIN_ORDER_QUANTITY,
                ),
                LayoutProduct(token = otherProductToken.id, brandToken = brandToken.id),
            ),
            autoCapitalizationValuesByProductToken = mapOf(
                productToken to capitalization(CAPITALIZED_NAME),
                otherProductToken to capitalization(CAPITALIZED_NAME),
            ),
            quickAddProducts = listOf(),
            productPreorderabilityInfo = listOf(),
            productTokensToBoardMembership = mapOf(),
            backInStockNotificationMap = mapOf(),
        )

        assertThat(catalogData).isEqualTo(
            mapOf(
                productToken to ProductCatalogData(
                    name = CAPITALIZED_NAME,
                    brandToken = brandToken,
                    state = Product.State.SALES_PAUSED,
                    perStyleMinOrderQuantity = PER_STYLE_MIN_ORDER_QUANTITY,
                    preorderStatus = null,
                ),
                otherProductToken to ProductCatalogData(
                    name = CAPITALIZED_NAME,
                    brandToken = brandToken,
                    state = null,
                    perStyleMinOrderQuantity = null,
                    preorderStatus = null,
                ),
            ),
        )
    }

    @Test
    @Requirement("TILEENRICH-8")
    fun `sets the preorder status of each product from its preorderability`() {
        val mixedProductToken = Token.generate<PRODUCT>()
        val preorderOnlyProductToken = Token.generate<PRODUCT>()
        val productTokens = listOf(productToken, mixedProductToken, preorderOnlyProductToken)

        val catalogData = producer.produces(
            layoutProducts = productTokens.map { layoutProduct(it) },
            autoCapitalizationValuesByProductToken = productTokens.associateWith { capitalization(CAPITALIZED_NAME) },
            productPreorderabilityInfo = listOf(
                preorderability(productToken, preorderable = false, hasReadyToShip = true),
                preorderability(mixedProductToken, preorderable = true, hasReadyToShip = true),
                preorderability(preorderOnlyProductToken, preorderable = true, hasReadyToShip = false),
            ),
            quickAddProducts = listOf(),
            productTokensToBoardMembership = mapOf(),
            backInStockNotificationMap = mapOf(),
        )

        assertThat(catalogData.mapValues { (_, productCatalogData) -> productCatalogData.preorderStatus }).isEqualTo(
            mapOf(
                productToken to PreorderStatus.NOT_PREORDERABLE,
                mixedProductToken to PreorderStatus.MIXED,
                preorderOnlyProductToken to PreorderStatus.PREORDER_ONLY,
            ),
        )
    }

    @Test
    @Requirement("TILEENRICH-5")
    fun `leaves out products whose capitalization data is missing and logs their count with a capped token sample`() {
        val uncapitalizedProductTokens = List(UNCAPITALIZED_PRODUCT_COUNT) { Token.generate<PRODUCT>() }
        val allProductTokens = listOf(productToken) + uncapitalizedProductTokens

        val catalogData = producer.produces(
            layoutProducts = allProductTokens.map { layoutProduct(it) },
            autoCapitalizationValuesByProductToken = mapOf(productToken to capitalization(CAPITALIZED_NAME)),
            quickAddProducts = listOf(),
            productPreorderabilityInfo = listOf(),
            productTokensToBoardMembership = mapOf(),
            backInStockNotificationMap = mapOf(),
        )

        assertThat(catalogData.keys).containsExactly(productToken)
        val errorLog = TestErrorAppender.takeLastEntry()!!
        assertThat(errorLog.message).isEqualTo("Wasn't able to get auto capitalization values for product tiles")
        assertThat(errorLog.metadata).containsAllEntriesOf(
            CustomLogDetails.metadata(
                "missingCount" to UNCAPITALIZED_PRODUCT_COUNT,
                "sampleProductTokens" to uncapitalizedProductTokens.take(LOGGED_PRODUCT_TOKEN_SAMPLE_SIZE).map { it.id },
            ),
        )
    }

    @Test
    @Requirement("TILEENRICH-5")
    fun `logs nothing when every product has capitalization data`() {
        producer.produces(
            layoutProducts = listOf(layoutProduct(productToken)),
            autoCapitalizationValuesByProductToken = mapOf(productToken to capitalization(CAPITALIZED_NAME)),
            quickAddProducts = listOf(),
            productPreorderabilityInfo = listOf(),
            productTokensToBoardMembership = mapOf(),
            backInStockNotificationMap = mapOf(),
        )

        assertThat(TestErrorAppender.takeMessages()).isEmpty()
    }

    @Test
    @Requirement("TILEENRICH-8")
    fun `sets the quick add option fields from the product's quick add option`() {
        val quickAddProduct = quickAddProduct()
        every { quickAddGenerator.generateQuickAddOption(quickAddProduct) } returns QuickAdd.QuickAddOption(
            optionToken = OPTION_TOKEN,
            optionUnitMultiplier = UNIT_MULTIPLIER,
            optionMinOrderQuantity = MIN_ORDER_QUANTITY,
            optionAvailableUnits = AVAILABLE_UNITS,
            optionItemsPerPrepack = ITEMS_PER_PREPACK,
        )

        val catalogData = producer.produces(
            layoutProducts = listOf(layoutProduct(productToken)),
            autoCapitalizationValuesByProductToken = mapOf(productToken to capitalization(CAPITALIZED_NAME)),
            quickAddProducts = listOf(quickAddProduct),
            productPreorderabilityInfo = listOf(),
            productTokensToBoardMembership = mapOf(),
            backInStockNotificationMap = mapOf(),
        )

        with(catalogData.getValue(productToken)) {
            assertThat(singleOptionToken).isEqualTo(OPTION_TOKEN)
            assertThat(singleOptionUnitMultiplier).isEqualTo(UNIT_MULTIPLIER)
            assertThat(singleOptionMinOrderQuantity).isEqualTo(MIN_ORDER_QUANTITY)
            assertThat(singleOptionAvailableUnits).isEqualTo(AVAILABLE_UNITS)
            assertThat(singleOptionItemsPerPrepack).isEqualTo(ITEMS_PER_PREPACK)
        }
    }

    @Test
    @Requirement("TILEENRICH-8")
    fun `keeps the single option's available units and unit multiplier when the product has no quick add option`() {
        val quickAddProduct = quickAddProduct()
        every { quickAddGenerator.generateQuickAddOption(quickAddProduct) } returns null

        val catalogData = producer.produces(
            layoutProducts = listOf(layoutProduct(productToken)),
            autoCapitalizationValuesByProductToken = mapOf(productToken to capitalization(CAPITALIZED_NAME)),
            quickAddProducts = listOf(quickAddProduct),
            productPreorderabilityInfo = listOf(),
            productTokensToBoardMembership = mapOf(),
            backInStockNotificationMap = mapOf(),
        )

        with(catalogData.getValue(productToken)) {
            assertThat(singleOptionToken).isNull()
            assertThat(singleOptionMinOrderQuantity).isNull()
            assertThat(singleOptionItemsPerPrepack).isNull()
            assertThat(singleOptionUnitMultiplier).isEqualTo(UNIT_MULTIPLIER)
            assertThat(singleOptionAvailableUnits).isEqualTo(AVAILABLE_UNITS)
        }
    }

    @Test
    @Requirement("TILEENRICH-8")
    fun `falls back to the product's unit multiplier when the single option has none`() {
        val quickAddProduct = quickAddProduct().copy(
            unitMultiplier = PRODUCT_UNIT_MULTIPLIER,
            onlyProductOptionUnitMultiplier = null,
        )
        every { quickAddGenerator.generateQuickAddOption(quickAddProduct) } returns null

        val catalogData = producer.produces(
            layoutProducts = listOf(layoutProduct(productToken)),
            autoCapitalizationValuesByProductToken = mapOf(productToken to capitalization(CAPITALIZED_NAME)),
            quickAddProducts = listOf(quickAddProduct),
            productPreorderabilityInfo = listOf(),
            productTokensToBoardMembership = mapOf(),
            backInStockNotificationMap = mapOf(),
        )

        assertThat(catalogData.getValue(productToken).singleOptionUnitMultiplier).isEqualTo(PRODUCT_UNIT_MULTIPLIER)
    }

    @Test
    @Requirement("TILEENRICH-9")
    fun `leaves the single option unit multiplier empty when the product has several options`() {
        val quickAddProduct = quickAddProduct().copy(
            optionCount = 2,
            onlyProductOptionToken = null,
            onlyProductOptionAvailableUnits = null,
            onlyProductOptionUnitMultiplier = null,
        )
        every { quickAddGenerator.generateQuickAddOption(quickAddProduct) } returns null

        val catalogData = producer.produces(
            layoutProducts = listOf(layoutProduct(productToken)),
            autoCapitalizationValuesByProductToken = mapOf(productToken to capitalization(CAPITALIZED_NAME)),
            quickAddProducts = listOf(quickAddProduct),
            productPreorderabilityInfo = listOf(),
            productTokensToBoardMembership = mapOf(),
            backInStockNotificationMap = mapOf(),
        )

        assertThat(catalogData.getValue(productToken).singleOptionUnitMultiplier).isNull()
    }

    @Test
    @Requirement("TILEENRICH-7")
    fun `sets the product info line inputs from the product and its preorderability`() {
        val catalogData = producer.produces(
            layoutProducts = listOf(
                layoutProduct(productToken).copy(
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    unitMultiplier = UNIT_MULTIPLIER,
                    hasPrePacksAvailable = true,
                    allowSalesWhenOutOfStock = true,
                    expectedShipDate = EXPECTED_SHIP_DATE,
                    expectedShipWindowDays = EXPECTED_SHIP_WINDOW_DAYS,
                ),
            ),
            autoCapitalizationValuesByProductToken = mapOf(productToken to capitalization(CAPITALIZED_NAME)),
            quickAddProducts = listOf(),
            productPreorderabilityInfo = listOf(
                ProductPreorderabilityInfo(
                    token = productToken,
                    brandToken = brandToken,
                    preorderable = true,
                    isOnlyPreorderable = false,
                    hasAts = true,
                    hasMixedShipDates = true,
                ),
            ),
            productTokensToBoardMembership = mapOf(),
            backInStockNotificationMap = mapOf(),
        )

        with(catalogData.getValue(productToken)) {
            assertThat(lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
            assertThat(caseSizeUnitMultiplier).isEqualTo(UNIT_MULTIPLIER)
            assertThat(hasPrepacksAvailable).isTrue()
            assertThat(allowSalesWhenOutOfStock).isTrue()
            assertThat(preorderable).isTrue()
            assertThat(hasAts).isTrue()
            assertThat(hasMixedShipDates).isTrue()
            assertThat(expectedShipDate).isEqualTo(EXPECTED_SHIP_DATE)
            assertThat(expectedShipWindowDays).isEqualTo(EXPECTED_SHIP_WINDOW_DAYS)
        }
    }

    @Test
    @Requirement("TILEENRICH-17")
    fun `sets the board tokens and saved flag from the product's board membership`() {
        val boardToken = Token.generate<RETAILER_BOARD>()
        val savedOnlyProductToken = Token.generate<PRODUCT>()
        val unsavedProductToken = Token.generate<PRODUCT>()
        val productTokens = listOf(productToken, savedOnlyProductToken, unsavedProductToken)

        val catalogData = producer.produces(
            layoutProducts = productTokens.map { layoutProduct(it) },
            autoCapitalizationValuesByProductToken = productTokens.associateWith { capitalization(CAPITALIZED_NAME) },
            quickAddProducts = listOf(),
            productPreorderabilityInfo = listOf(),
            productTokensToBoardMembership = mapOf(
                productToken to ProductBoardMembership(boardTokens = listOf(boardToken), isSaved = true),
                savedOnlyProductToken to ProductBoardMembership(isSaved = true),
            ),
            backInStockNotificationMap = mapOf(),
        )

        assertThat(catalogData.getValue(productToken).boardTokens).containsExactly(boardToken)
        assertThat(catalogData.getValue(productToken).isSaved).isTrue()
        assertThat(catalogData.getValue(savedOnlyProductToken).boardTokens).isEmpty()
        assertThat(catalogData.getValue(savedOnlyProductToken).isSaved).isTrue()
        assertThat(catalogData.getValue(unsavedProductToken).boardTokens).isEmpty()
        assertThat(catalogData.getValue(unsavedProductToken).isSaved).isFalse()
    }

    @Test
    @Requirement("TILEENRICH-9")
    fun `maps the back in stock subscription status to a nullable flag`() {
        val subscribedProductToken = Token.generate<PRODUCT>()
        val canSubscribeProductToken = Token.generate<PRODUCT>()
        val ineligibleProductToken = Token.generate<PRODUCT>()
        val productTokens = listOf(subscribedProductToken, canSubscribeProductToken, ineligibleProductToken, productToken)

        val catalogData = producer.produces(
            layoutProducts = productTokens.map { layoutProduct(it) },
            autoCapitalizationValuesByProductToken = productTokens.associateWith { capitalization(CAPITALIZED_NAME) },
            quickAddProducts = listOf(),
            productPreorderabilityInfo = listOf(),
            productTokensToBoardMembership = mapOf(),
            backInStockNotificationMap = mapOf(
                subscribedProductToken to BackInStockUserSubscriptionTileStatus.SUBSCRIBED,
                canSubscribeProductToken to BackInStockUserSubscriptionTileStatus.CAN_SUBSCRIBE_ON_TILE,
                ineligibleProductToken to BackInStockUserSubscriptionTileStatus.INELIGIBLE,
            ),
        )

        assertThat(catalogData.mapValues { (_, data) -> data.isSubscribedToBackInStockNotification }).isEqualTo(
            mapOf(
                subscribedProductToken to true,
                canSubscribeProductToken to false,
                ineligibleProductToken to null,
                productToken to null,
            ),
        )
    }

    @Test
    fun `sets the badge inputs from the product`() {
        val catalogData = producer.produces(
            layoutProducts = listOf(
                layoutProduct(productToken).copy(
                    firstPurchasableAt = FIRST_PURCHASABLE_AT,
                    taxonomyTypeToken = TAXONOMY_TYPE_TOKEN,
                ),
            ),
            autoCapitalizationValuesByProductToken = mapOf(productToken to capitalization(CAPITALIZED_NAME)),
            quickAddProducts = listOf(),
            productPreorderabilityInfo = listOf(),
            productTokensToBoardMembership = mapOf(),
            backInStockNotificationMap = mapOf(),
        )

        with(catalogData.getValue(productToken)) {
            assertThat(firstPurchasableAt).isEqualTo(FIRST_PURCHASABLE_AT)
            assertThat(taxonomyTypeToken).isEqualTo(TAXONOMY_TYPE_TOKEN)
        }
    }

    private fun quickAddProduct(): QuickAddProduct {
        return QuickAddProduct(
            productToken = productToken,
            state = Product.State.FOR_SALE,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            unitMultiplier = UNIT_MULTIPLIER,
            minOrderQuantity = MIN_ORDER_QUANTITY,
            perStyleMinOrderQuantity = 0L,
            allowSalesWhenOutOfStock = false,
            hasActiveCustomizations = false,
            hasPrepacksAvailable = false,
            optionCount = 1,
            onlyProductOptionToken = OPTION_TOKEN,
            onlyProductOptionAvailableUnits = AVAILABLE_UNITS,
            onlyProductOptionUnitMultiplier = UNIT_MULTIPLIER,
        )
    }

    private fun layoutProduct(token: Token<PRODUCT>): LayoutProduct {
        return LayoutProduct(token = token.id, brandToken = brandToken.id)
    }

    private fun preorderability(
        token: Token<PRODUCT>,
        preorderable: Boolean,
        hasReadyToShip: Boolean,
    ): ProductPreorderabilityInfo {
        return ProductPreorderabilityInfo(
            token = token,
            brandToken = brandToken,
            preorderable = preorderable,
            isOnlyPreorderable = preorderable && !hasReadyToShip,
            hasAts = hasReadyToShip,
            hasMixedShipDates = false,
        )
    }

    private fun capitalization(name: String): AutoCapitalization.Values {
        return object : AutoCapitalization.Values {
            override val name: String = name
            override val description: String? = null
        }
    }
}
