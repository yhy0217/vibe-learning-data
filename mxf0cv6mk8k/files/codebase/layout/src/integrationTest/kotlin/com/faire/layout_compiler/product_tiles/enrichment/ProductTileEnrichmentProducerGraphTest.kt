package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.address.RetailerRegions
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.common.TokenType.SAVED
import com.faire.core.cache.SeededWireCache
import com.faire.core.cache.WireCache
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.product_tiles.presentation.BrandLocation
import com.faire.layout.product_tiles.presentation.EnrichedProductTiles
import com.faire.layout.product_tiles.presentation.ProductTileBrandData
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout.product_tiles.presentation.ProductTileData.PreorderStatus
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcProductTileDataWithBrandsProducerGraph
import com.faire.proto.data.Brand
import com.faire.proto.data.EventSubscriptionType
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.layout.LayoutBrand
import com.faire.retailers.EventSubscriptionEvent
import com.faire.retailers.boards.RetailerSavedItemEvent
import com.faire.scope.LegacyRenderingConfig
import com.faire.test.Requirement
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.inject.ReusableTestModule
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.SoftAssertions
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private const val BRAND_NAME = "Coffee Brand"
private const val FIRST_ORDER_MINIMUM_CENTS = 150_00L
private const val REORDER_MINIMUM_CENTS = 75_00L
private const val FIRST_PRODUCT_NAME = "Blue Mug"
private const val SECOND_PRODUCT_NAME = "Red Mug"
private const val FIRST_IMPRESSION_ID = "impression-id-1"
private const val SECOND_IMPRESSION_ID = "impression-id-2"
private const val THIRD_IMPRESSION_ID = "impression-id-3"
private const val FOURTH_IMPRESSION_ID = "impression-id-4"
private const val FIFTH_IMPRESSION_ID = "impression-id-5"
private const val UNIT_MULTIPLIER = 4L
private const val MIN_ORDER_QUANTITY = 2L
private const val COLOR_VARIATION_NAME = "Color"
private const val IMMEDIATE_COLOR = "Brown"
private val PREORDER_COLORS = listOf("Black", "Champagne")

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileEnrichmentProducerGraphTest {
    @MiskTestModule
    private val module = TestModule()

    private class TestModule : ReusableTestModule() {
        override fun configure() {
            install(
                Modules.override(TestLayoutAppModule()).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            bind<WireCache>().to<SeededWireCache>()
                        }
                    },
                ),
            )
        }
    }

    @Inject
    private lateinit var productTileEnrichmentProducerGraph: ProductTileEnrichmentProducerGraph

    @Inject
    private lateinit var legacyTileGraph: LayoutRpcProductTileDataWithBrandsProducerGraph

    @Inject
    private lateinit var wireCache: SeededWireCache

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var clock: Clock

    private val brandToken = Token.generate<BRAND>()
    private val firstProductToken = Token.generate<PRODUCT>()
    private val secondProductToken = Token.generate<PRODUCT>()
    private val missingProductToken = Token.generate<PRODUCT>()
    private val firstOptionToken = Token.generate<PRODUCT_OPTION>()
    private val secondOptionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    @Requirement("TILEENRICH-1", "TILEENRICH-2", "TILEENRICH-3", "TILEENRICH-5")
    fun `returns one tile per product token when page products repeat`() {
        seedBrand()
        seedProduct(firstProductToken, FIRST_PRODUCT_NAME, firstOptionToken)
        seedProduct(secondProductToken, SECOND_PRODUCT_NAME, secondOptionToken)

        val result = retailerUserTesterFactory.create().inSession {
            productTileEnrichmentProducerGraph.produce(
                pageProducts = listOf(
                    ProductForEnrichment(token = firstProductToken, impressionId = FIRST_IMPRESSION_ID),
                    ProductForEnrichment(
                        token = firstProductToken,
                        promotedBy = listOf(Product.PromotedType.ADS),
                        isPromoted = true,
                        impressionId = SECOND_IMPRESSION_ID,
                    ),
                    ProductForEnrichment(
                        token = secondProductToken,
                        promotedBy = listOf(Product.PromotedType.ADS),
                        isPromoted = true,
                        impressionId = THIRD_IMPRESSION_ID,
                    ),
                    ProductForEnrichment(token = secondProductToken, impressionId = FOURTH_IMPRESSION_ID),
                    ProductForEnrichment(token = missingProductToken, impressionId = FIFTH_IMPRESSION_ID),
                ),
                displayPage = ComponentDisplayPage.HOMEPAGE,
            )
        }

        with(result) {
            assertThat(productTilesByToken).isEqualTo(
                mapOf(
                    firstProductToken to ProductTileData(
                        product = ProductTileData.Product(
                            token = firstProductToken.id,
                            name = FIRST_PRODUCT_NAME,
                            brandToken = brandToken.id,
                            state = Product.State.FOR_SALE,
                            perStyleMinOrderQuantity = 0L,
                            preorderable = false,
                            lifecycleState = Product.LifecycleState.PUBLISHED,
                            caseSizeUnitMultiplier = UNIT_MULTIPLIER,
                            singleOptionUnitMultiplier = UNIT_MULTIPLIER,
                            singleOptionToken = firstOptionToken.id,
                            singleOptionMinOrderQuantity = MIN_ORDER_QUANTITY,
                            hasPrepacksAvailable = false,
                            allowSalesWhenOutOfStock = true,
                            hasAts = true,
                            hasMixedShipDates = false,
                            canViewPreorderable = false,
                            preorderStatus = PreorderStatus.NOT_PREORDERABLE,
                            isSaved = false,
                        ),
                        isHighlightedProductForPromotionalEvent = false,
                        hasAutoGeneratedSwatches = false,
                        optionImages = listOf(ProductTileData.OptionImage(firstOptionToken.id, image = null)),
                    ),
                    secondProductToken to ProductTileData(
                        product = ProductTileData.Product(
                            token = secondProductToken.id,
                            name = SECOND_PRODUCT_NAME,
                            brandToken = brandToken.id,
                            state = Product.State.FOR_SALE,
                            perStyleMinOrderQuantity = 0L,
                            preorderable = false,
                            lifecycleState = Product.LifecycleState.PUBLISHED,
                            caseSizeUnitMultiplier = UNIT_MULTIPLIER,
                            singleOptionUnitMultiplier = UNIT_MULTIPLIER,
                            singleOptionToken = secondOptionToken.id,
                            singleOptionMinOrderQuantity = MIN_ORDER_QUANTITY,
                            hasPrepacksAvailable = false,
                            allowSalesWhenOutOfStock = true,
                            hasAts = true,
                            hasMixedShipDates = false,
                            canViewPreorderable = false,
                            preorderStatus = PreorderStatus.NOT_PREORDERABLE,
                            isSaved = false,
                        ),
                        isHighlightedProductForPromotionalEvent = false,
                        hasAutoGeneratedSwatches = false,
                        optionImages = listOf(ProductTileData.OptionImage(secondOptionToken.id, image = null)),
                    ),
                ),
            )
            assertThat(brandsByToken).isEqualTo(
                mapOf(
                    brandToken to ProductTileBrandData(
                        token = brandToken,
                        name = BRAND_NAME,
                        location = BrandLocation(city = null, state = null, country = null),
                        minimumOrderAmount = moneyOf(FIRST_ORDER_MINIMUM_CENTS, USD),
                    ),
                ),
            )
        }
    }

    @Test
    fun `carries board tokens and the saved flag for a retailer`() {
        seedBrand()
        val boardProductToken = Token.generate<PRODUCT>()
        val savedOnlyProductToken = Token.generate<PRODUCT>()
        val unsavedProductToken = Token.generate<PRODUCT>()
        for (productToken in listOf(boardProductToken, savedOnlyProductToken, unsavedProductToken)) {
            seedProduct(productToken, FIRST_PRODUCT_NAME, Token.generate<PRODUCT_OPTION>())
        }
        val retailerUser = retailerUserTesterFactory.create()
        val boardToken = Token.generate<RETAILER_BOARD>()
        retailerUser.addProductsToBoard(setOf(boardProductToken), boardToken)
        for (productToken in listOf(boardProductToken, savedOnlyProductToken)) {
            eventBus.simulatePublish(
                RetailerSavedItemEvent(
                    version = 0L,
                    token = Token.generate<SAVED>(),
                    retailerToken = retailerUser.token,
                    productToken = productToken,
                    deleted = false,
                ),
            )
        }

        val tiles = retailerUser.inSession {
            enrich(listOf(boardProductToken, savedOnlyProductToken, unsavedProductToken))
        }.productTilesByToken

        assertThat(tiles.getValue(boardProductToken).product!!.boardTokens).containsExactly(boardToken.id)
        assertThat(tiles.getValue(boardProductToken).product!!.isSaved).isTrue()
        assertThat(tiles.getValue(savedOnlyProductToken).product!!.boardTokens).isEmpty()
        assertThat(tiles.getValue(savedOnlyProductToken).product!!.isSaved).isTrue()
        assertThat(tiles.getValue(unsavedProductToken).product!!.boardTokens).isEmpty()
        assertThat(tiles.getValue(unsavedProductToken).product!!.isSaved).isFalse()
    }

    @Test
    @Requirement("TILEENRICH-17")
    fun `carries no board tokens and an unsaved flag for a logged-out shopper`() {
        seedBrand()
        seedProduct(firstProductToken, FIRST_PRODUCT_NAME, firstOptionToken)

        val tile = anonymousUserTesterFactory.create().inSession {
            enrich(listOf(firstProductToken))
        }.productTilesByToken.getValue(firstProductToken)

        assertThat(tile.product!!.boardTokens).isEmpty()
        assertThat(tile.product!!.isSaved).isFalse()
    }

    @Test
    @Requirement("TILEENRICH-9")
    fun `carries the back in stock subscription of sold out single option products for a retailer`() {
        seedBrand()
        seedProduct(firstProductToken, FIRST_PRODUCT_NAME, firstOptionToken, Product.State.SALES_PAUSED)
        seedProduct(secondProductToken, SECOND_PRODUCT_NAME, secondOptionToken, Product.State.SALES_PAUSED)
        val inStockProductToken = Token.generate<PRODUCT>()
        seedProduct(inStockProductToken, FIRST_PRODUCT_NAME, Token.generate<PRODUCT_OPTION>())
        val retailerUser = retailerUserTesterFactory.create()
        eventBus.simulatePublish(
            EventSubscriptionEvent(
                version = 1,
                eventType = EventSubscriptionType.BACK_IN_STOCK,
                eventIdentifier = firstOptionToken.id,
                recipientIdentifier = retailerUser.userToken.id,
                completedAt = null,
                deletedByRecipient = false,
                createdAt = clock.currentDateTime(),
            ),
        )

        val tiles = retailerUser.inSession {
            enrich(listOf(firstProductToken, secondProductToken, inStockProductToken))
        }.productTilesByToken

        assertThat(tiles.getValue(firstProductToken).product!!.isSubscribedToBackInStockNotification).isTrue()
        assertThat(tiles.getValue(secondProductToken).product!!.isSubscribedToBackInStockNotification).isFalse()
        assertThat(tiles.getValue(inStockProductToken).product!!.isSubscribedToBackInStockNotification).isNull()
    }

    @Test
    @Requirement("TILEENRICH-9")
    fun `carries no back in stock subscription for a logged-out shopper`() {
        seedBrand()
        seedProduct(firstProductToken, FIRST_PRODUCT_NAME, firstOptionToken, Product.State.SALES_PAUSED)

        val tile = anonymousUserTesterFactory.create().inSession {
            enrich(listOf(firstProductToken))
        }.productTilesByToken.getValue(firstProductToken)

        assertThat(tile.product!!.isSubscribedToBackInStockNotification).isNull()
    }

    @Test
    fun `hides the preorder options of a mixed product from a retailer who cannot view the brand's preorders`() {
        val immediateOptionToken = seedMixedOrderabilityProduct()

        val tile = retailerWhoCannotViewPreorders().inSession {
            enrich(listOf(firstProductToken))
        }.productTilesByToken.getValue(firstProductToken)

        with(tile) {
            SoftAssertions.assertSoftly { softly ->
                softly.assertThat(product!!.canViewPreorderable).isFalse()
                softly.assertThat(optionImages.map { it.optionToken }).containsExactly(immediateOptionToken.id)
                softly.assertThat(swatchOptionImages).isEmpty()
                softly.assertThat(optionsDetails).isNull()
            }
        }
    }

    @Test
    fun `legacy tile graph hides the preorder options of a mixed product from a retailer who cannot view them`() {
        seedMixedOrderabilityProduct()

        val tile = retailerWhoCannotViewPreorders().inSession {
            val tokens = listOf(firstProductToken)
            legacyTileGraph.produce(
                productTokens = tokens,
                productsByRenderingConfig = mapOf(LegacyRenderingConfig.DISCOVER to tokens),
                products = tokens.map { ProductForEnrichment(token = it) },
                displayPage = ComponentDisplayPage.BRAND_PAGE,
            )
        }.products.values.single().single()

        assertThat(tile.optionsDetails).isNull()
    }

    @Test
    fun `keeps all mixed product swatches and images for an identity confirmed retailer`() {
        val immediateOptionToken = seedMixedOrderabilityProduct()
        val retailer = retailerUserTesterFactory.create(identityConfirmed = true)
        wireCache.seed(cacheKey = retailer.token.id, message = retailer.getRetailer())

        val tile = retailer.inSession {
            enrich(listOf(firstProductToken))
        }.productTilesByToken.getValue(firstProductToken)

        with(tile) {
            assertThat(product!!.canViewPreorderable).isTrue()
            assertThat(optionImages.map { it.optionToken }).contains(immediateOptionToken.id).hasSize(3)
            assertThat(swatchOptionImages).hasSize(3)
            assertThat((optionsDetails as ProductTileData.OptionsDetails.Swatches).totalSwatchCount).isEqualTo(3L)
            assertThat(optionImages.map { it.image!!.url }).containsExactlyInAnyOrderElementsOf(
                (listOf(IMMEDIATE_COLOR) + PREORDER_COLORS).map { swatchImage("option-$it").url },
            )
        }
    }

    private fun retailerWhoCannotViewPreorders(): RetailerUserTester {
        val retailer = retailerUserTesterFactory.create(identityConfirmed = false)
        wireCache.seed(cacheKey = retailer.token.id, message = retailer.getRetailer())
        return retailer
    }

    private fun seedMixedOrderabilityProduct(): Token<PRODUCT_OPTION> {
        seedBrand()
        val immediateOptionToken = Token.generate<PRODUCT_OPTION>()
        val colors = listOf(IMMEDIATE_COLOR) + PREORDER_COLORS
        val immediateOption = colorOption(immediateOptionToken, IMMEDIATE_COLOR, ProductOption.OrderabilityType.IMMEDIATE)
        val preorderOptions = PREORDER_COLORS.map { color ->
            colorOption(Token.generate(), color, ProductOption.OrderabilityType.PREORDER)
        }
        val options = listOf(immediateOption) + preorderOptions
        wireCache.seed(
            cacheKey = firstProductToken.id,
            message = LayoutProduct(
                token = firstProductToken.id,
                brandToken = brandToken.id,
                name = FIRST_PRODUCT_NAME,
                state = Product.State.FOR_SALE,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                unitMultiplier = UNIT_MULTIPLIER,
                minOrderQuantity = MIN_ORDER_QUANTITY,
                perStyleMinOrderQuantity = 0L,
                allowSalesWhenOutOfStock = true,
                preorderable = true,
                variationMap = ProductVariationMap(
                    entries = listOf(
                        ProductVariationMap.Entry(
                            name = COLOR_VARIATION_NAME,
                            type = ProductVariationType.COLOR,
                            variationDisplayType = ProductVariationMap.Entry.VariationDisplayType.SWATCH,
                            entryValues = colors.map { color ->
                                ProductVariationMap.Entry.Value(value_ = color, image = swatchImage(color))
                            },
                        ),
                    ),
                ),
                options = options,
            ),
        )
        return immediateOptionToken
    }

    private fun colorOption(
        optionToken: Token<PRODUCT_OPTION>,
        color: String,
        orderabilityType: ProductOption.OrderabilityType,
    ): LayoutProductOption {
        return LayoutProductOption(
            token = optionToken.id,
            productToken = firstProductToken.id,
            state = Product.State.FOR_SALE,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            orderabilityType = orderabilityType,
            variations = listOf(
                ProductVariation(name = COLOR_VARIATION_NAME, value_ = color, type = ProductVariationType.COLOR),
            ),
            images = listOf(swatchImage("option-$color")),
        )
    }

    private fun swatchImage(name: String): Image {
        return Image(url = "https://cdn.faire.com/$name.jpg", width = 100L, height = 100L)
    }

    private fun enrich(productTokens: List<Token<PRODUCT>>): EnrichedProductTiles {
        return productTileEnrichmentProducerGraph.produce(
            pageProducts = productTokens.map { ProductForEnrichment(token = it) },
            displayPage = ComponentDisplayPage.HOMEPAGE,
        )
    }

    private fun seedBrand() {
        wireCache.seed(
            cacheKey = brandToken.id,
            message = LayoutBrand(
                token = brandToken.id,
                name = BRAND_NAME,
                minimums = listOf(
                    Brand.Minimum(
                        country = "USA",
                        retailerRegion = RetailerRegions.USA_RETAILER_REGION,
                        firstOrderMinimum = moneyOf(FIRST_ORDER_MINIMUM_CENTS, USD),
                        reorderMinimum = moneyOf(REORDER_MINIMUM_CENTS, USD),
                    ),
                ),
            ),
        )
    }

    private fun seedProduct(
        productToken: Token<PRODUCT>,
        name: String,
        optionToken: Token<PRODUCT_OPTION>,
        state: Product.State = Product.State.FOR_SALE,
    ) {
        wireCache.seed(
            cacheKey = productToken.id,
            message = LayoutProduct(
                token = productToken.id,
                brandToken = brandToken.id,
                name = name,
                state = state,
                lifecycleState = Product.LifecycleState.PUBLISHED,
                unitMultiplier = UNIT_MULTIPLIER,
                minOrderQuantity = MIN_ORDER_QUANTITY,
                perStyleMinOrderQuantity = 0L,
                allowSalesWhenOutOfStock = true,
                options = listOf(
                    LayoutProductOption(
                        token = optionToken.id,
                        productToken = productToken.id,
                        state = state,
                        lifecycleState = Product.LifecycleState.PUBLISHED,
                    ),
                ),
            ),
        )
    }
}
