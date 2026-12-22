package com.faire.layout_compiler.events

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.events.ComponentContainerData
import com.faire.events.TileImpressionMetadataCalculator
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeStyle
import com.faire.proto.badges.ResponsiveBadgeText
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_OPENING_ORDER_DISCOUNT
import com.faire.proto.data.BrandHighlightTile
import com.faire.proto.data.BrandTile
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.OpeningOrderDiscountImpressionType
import com.faire.proto.data.ProductWithBrandInfoTile
import com.faire.proto.data.Tile
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.products.PromotedType
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.retailers.free_shipping.ImpressionSetting.LOG_IMPRESSION_RECORDING_SKIPS_ENABLED
import com.faire.settings.Settings
import com.google.gson.Gson
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

private const val COMPONENT_NAME = "homepage_home_feed"
private const val COMPLETE_YOUR_CART_COMPONENT_NAME = "complete_your_cart_highlight_tile"
private const val ENGAGED_BRANDS_COMPONENT_NAME = "engaged_brands_highlight_tile"
private const val DEFAULT_COMPONENT_IMPRESSION_PATH = "/retailer-homepage/homepage_home_feed"
private const val COMPLETE_YOUR_CART_IMPRESSION_PATH = "/retailer-homepage/complete_your_cart_highlight_tile"
private const val ENGAGED_BRANDS_IMPRESSION_PATH = "/retailer-homepage/engaged_brands_highlight_tile"
private const val OVERRIDE_COMPONENT_IMPRESSION_PATH = "/api/test/override"
private const val PRODUCT_TOKEN = "product-token-1"
private const val BRAND_TOKEN = "brand-token-1"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutImpressionsRecorderTest {

    private val mockActionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>(relaxed = true)
    private val mockClock = mockk<Clock>()
    private val testImpressionsRecorder = TestImpressionsRecorder()
    private val mockSessionDataProvider = mockk<SessionDataProvider>()
    private val mockSettings = mockk<Settings>()
    private val mockGson = mockk<Gson>(relaxed = true)

    private val testRequestId = "test-request-id"
    private val mockRequest = mockk<Message<*, *>>()
    private val testCreatedAt = Instant.parse("2023-01-01T00:00:00Z")

    private val layoutImpressionsRecorder = LayoutImpressionsRecorder(
        actionScopedRequestInformation = mockActionScopedRequestInformation,
        clock = mockClock,
        impressionsRecorder = testImpressionsRecorder,
        sessionDataProvider = mockSessionDataProvider,
        settings = mockSettings,
        gson = mockGson,
    )

    @BeforeEach
    fun setUp() {
        // Clear captured calls between tests
        testImpressionsRecorder.productTilesCalls.clear()
        testImpressionsRecorder.storeImpressionRequestCalls.clear()
        testImpressionsRecorder.storedComponentContainerData.clear()
        testImpressionsRecorder.storedCachedRequestIds.clear()
        testImpressionsRecorder.layoutImpressionCalls.clear()
        testImpressionsRecorder.brandImpressions.clear()

        every { mockActionScopedRequestInformation.getIfInScope() } returns null
        every { mockClock.currentTimeMillis() } returns testCreatedAt.toEpochMilli()
        every { mockSettings.get(LOG_IMPRESSION_RECORDING_SKIPS_ENABLED) } returns true

        val mockSessionData = mockk<SessionData>()
        every { mockSessionData.visitId } returns "visit-123"
        every { mockSessionData.retailerTokenString } returns "retailer-token"
        every { mockSessionDataProvider.get() } returns mockSessionData
    }

    @Test
    fun `recordTileImpression falls back to ComponentContainerDefinitionConverter when loggingData componentContainerDefinition is null on LayoutElement`() {
        val productTile = LeanProductTile(
            product = LeanProductTile.LeanProduct(
                token = "product-token-1",
                name = "Test Product",
                brandToken = "brand-token-1",
            ),
        )

        val layoutElement = LayoutElement(
            type = LayoutElement.Type.LARGE_PRODUCT_GRID,
            onClickEventName = "homepage_home_feed",
            impressionId = "layout-impression-1",
            layoutElementData = listOf(LayoutElementData(leanProductTile = productTile)),
        )

        layoutImpressionsRecorder.recordTileImpression(
            displayPage = LayoutElement.DisplayPage.HOMEPAGE,
            layoutElements = listOf(layoutElement),
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.productTilesCalls).hasSize(1)
        assertThat(testImpressionsRecorder.productTilesCalls[0].productSurfaceContainer)
            .isEqualTo(ProductSurfaceContainer.HOME_FEED)
    }

    @Test
    fun `recordTileImpression uses loggingData componentContainerDefinition over converter when both are available on LayoutElement`() {
        val productTile = LeanProductTile(
            product = LeanProductTile.LeanProduct(
                token = "product-token-1",
                name = "Test Product",
                brandToken = "brand-token-1",
            ),
        )

        // onClickEventName maps to HOME_FEED via the converter, but loggingData overrides it
        val layoutElement = LayoutElement(
            type = LayoutElement.Type.LARGE_PRODUCT_GRID,
            onClickEventName = "homepage_home_feed",
            impressionId = "layout-impression-1",
            layoutElementData = listOf(LayoutElementData(leanProductTile = productTile)),
            loggingData = ComponentLoggingData(
                componentContainerDefinition = ComponentContainerDefinition(
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = ProductSurfaceContainer.HOME_PRODUCTS_YOU_MAY_LIKE,
                    ),
                ),
            ),
        )

        layoutImpressionsRecorder.recordTileImpression(
            displayPage = LayoutElement.DisplayPage.HOMEPAGE,
            layoutElements = listOf(layoutElement),
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.productTilesCalls).hasSize(1)
        assertThat(testImpressionsRecorder.productTilesCalls[0].productSurfaceContainer)
            .isEqualTo(ProductSurfaceContainer.HOME_PRODUCTS_YOU_MAY_LIKE)
    }

    @Test
    fun `recordImpression falls back to ComponentContainerDefinitionConverter when loggingData componentContainerDefinition is null on Component`() {
        val leanProductTile = LeanProductTile(
            product = LeanProductTile.LeanProduct(
                token = "product-token-1",
                name = "Test Product",
                brandToken = "brand-token-1",
            ),
        )
        val brandTile = BrandTile(token = "brand-token-1", name = "Test Brand")

        val component = Component(
            loggingData = ComponentLoggingData(
                componentType = "CAROUSEL",
                componentName = "homepage_home_feed",
                // componentContainerDefinition intentionally omitted to trigger fallback
            ),
            carouselComponent = CarouselComponent(
                tiles = listOf(
                    Tile(
                        productWithBrandInfoTile = ProductWithBrandInfoTile(
                            product = leanProductTile,
                            brand = brandTile,
                        ),
                    ),
                ),
            ),
        )

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.productTilesCalls).hasSize(1)
        assertThat(testImpressionsRecorder.productTilesCalls[0].productSurfaceContainer)
            .isEqualTo(ProductSurfaceContainer.HOME_FEED)
    }

    @Test
    fun `recordImpression uses loggingData componentContainerDefinition over converter when both are available on Component`() {
        val leanProductTile = LeanProductTile(
            product = LeanProductTile.LeanProduct(
                token = "product-token-1",
                name = "Test Product",
                brandToken = "brand-token-1",
            ),
        )
        val brandTile = BrandTile(token = "brand-token-1", name = "Test Brand")

        // componentName maps to HOME_FEED via the converter, but loggingData overrides it
        val component = Component(
            loggingData = ComponentLoggingData(
                componentType = "CAROUSEL",
                componentName = "homepage_home_feed",
                componentContainerDefinition = ComponentContainerDefinition(
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = ProductSurfaceContainer.HOME_PRODUCTS_YOU_MAY_LIKE,
                    ),
                ),
            ),
            carouselComponent = CarouselComponent(
                tiles = listOf(
                    Tile(
                        productWithBrandInfoTile = ProductWithBrandInfoTile(
                            product = leanProductTile,
                            brand = brandTile,
                        ),
                    ),
                ),
            ),
        )

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.productTilesCalls).hasSize(1)
        assertThat(testImpressionsRecorder.productTilesCalls[0].productSurfaceContainer)
            .isEqualTo(ProductSurfaceContainer.HOME_PRODUCTS_YOU_MAY_LIKE)
    }

    @Test
    fun `recordImpression records brand highlight product images and no brand impression`() {
        val productImages = brandHighlightProductImages(brandToken = BRAND_TOKEN, count = 4)
        val renderedBadges = listOf(insiderBadge("Free shipping $250+"))
        val component = brandHighlightComponent(
            productImages = productImages,
            badges = renderedBadges,
            insiderBenefits = ApplicableMembershipBenefits(
                discountPercentage = 10,
                minimumOrderAmount = FaireMoney(50),
            ),
        )

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.brandImpressions).isEmpty()
        assertThat(testImpressionsRecorder.storedComponentContainerData).containsExactly(
            ComponentContainerData.forProduct(
                productSurfaceContainer = ProductSurfaceContainer.HOME_COMPLETE_YOUR_CART_PRODUCTS,
                productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
            ),
        )
        val productTilesCall = testImpressionsRecorder.productTilesCalls.single()
        with(productTilesCall) {
            assertThat(productSurfaceContainer)
                .isEqualTo(ProductSurfaceContainer.HOME_COMPLETE_YOUR_CART_PRODUCTS)
            assertThat(productContainerVariant)
                .isEqualTo(ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY)
            assertThat(recordedImpressionRequest?.path).isEqualTo(DEFAULT_COMPONENT_IMPRESSION_PATH)
            assertThat(tiles.map { it.productToken }).containsExactlyElementsOf(
                productImages.map { it.productToken!! },
            )
            assertThat(tiles.map { it.brandToken }).containsOnly(BRAND_TOKEN)
            assertThat(tiles.map { it.impressionId }).containsExactlyElementsOf(
                productImages.map { it.impressionId!! },
            )
            assertThat(tiles.map { it.imageToken }).containsExactlyElementsOf(
                productImages.map { it.productImage?.token },
            )
            assertThat(overridePositionsByImpressionId.toList()).containsExactlyElementsOf(
                productImages.mapIndexed { index, image -> image.impressionId!! to index + 1 },
            )
            assertThat(tiles.map { it.brandBadges.badges }).containsOnly(renderedBadges)
        }
    }

    @Test
    fun `recordImpression skips brand highlight product images missing a token or impression id`() {
        val recordedProductToken = "p-recorded"
        val recordedImpressionId = "imp-recorded"
        val component = brandHighlightComponent(
            productImages = listOf(
                BrandHighlightTile.ProductTileImage(
                    productToken = recordedProductToken,
                    productImage = Image(url = "https://img/recorded.jpg"),
                    impressionId = recordedImpressionId,
                ),
                BrandHighlightTile.ProductTileImage(
                    productImage = Image(url = "https://img/missing-token.jpg"),
                    impressionId = "imp-missing-token",
                ),
                BrandHighlightTile.ProductTileImage(
                    productToken = "p-missing-impression",
                    productImage = Image(url = "https://img/missing-impression.jpg"),
                ),
            ),
        )

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        val recordedProduct = testImpressionsRecorder.productTilesCalls.single().tiles.single()
        with(recordedProduct) {
            assertThat(productToken).isEqualTo(recordedProductToken)
            assertThat(impressionId).isEqualTo(recordedImpressionId)
        }
    }

    @Test
    fun `recordImpression assigns brand highlight product positions across tiles of the same carousel`() {
        val firstTileImages = brandHighlightProductImages(brandToken = "brand-a", count = 2)
        val secondTileImages = brandHighlightProductImages(brandToken = "brand-b", count = 2)

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(
                brandHighlightComponent(brandToken = "brand-a", productImages = firstTileImages),
                brandHighlightComponent(brandToken = "brand-b", productImages = secondTileImages),
            ),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.positionsForPath(DEFAULT_COMPONENT_IMPRESSION_PATH)).containsExactly(
            "imp_brand-a_p_1" to 1,
            "imp_brand-a_p_2" to 2,
            "imp_brand-b_p_1" to 3,
            "imp_brand-b_p_2" to 4,
        )
    }

    @Test
    fun `recordImpression keeps repeated brand highlight impressions and numbers each of them`() {
        val images = brandHighlightProductImages(brandToken = "brand-a", count = 2)

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(
                brandHighlightComponent(brandToken = "brand-a", productImages = images),
                brandHighlightComponent(brandToken = "brand-a", productImages = images),
            ),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.positionsForPath(DEFAULT_COMPONENT_IMPRESSION_PATH)).containsExactly(
            "imp_brand-a_p_1" to 1,
            "imp_brand-a_p_2" to 2,
            "imp_brand-a_p_1" to 3,
            "imp_brand-a_p_2" to 4,
        )
    }

    @Test
    fun `recordImpression keeps independent brand highlight position sequences per carousel`() {
        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(
                brandHighlightComponent(
                    componentName = COMPLETE_YOUR_CART_COMPONENT_NAME,
                    productSurfaceContainer = ProductSurfaceContainer.HOME_COMPLETE_YOUR_CART_PRODUCTS,
                    brandToken = "cyc-1",
                    productImages = brandHighlightProductImages(brandToken = "cyc-1", count = 2),
                ),
                brandHighlightComponent(
                    componentName = ENGAGED_BRANDS_COMPONENT_NAME,
                    productSurfaceContainer = ProductSurfaceContainer.HOME_NEW_PRODUCTS_FROM_BRANDS_YOU_LIKE_PRODUCTS,
                    brandToken = "engaged-1",
                    productImages = brandHighlightProductImages(brandToken = "engaged-1", count = 2),
                ),
                brandHighlightComponent(
                    componentName = COMPLETE_YOUR_CART_COMPONENT_NAME,
                    productSurfaceContainer = ProductSurfaceContainer.HOME_COMPLETE_YOUR_CART_PRODUCTS,
                    brandToken = "cyc-2",
                    productImages = brandHighlightProductImages(brandToken = "cyc-2", count = 2),
                ),
            ),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        val completeYourCartPositions = testImpressionsRecorder.positionsForPath(COMPLETE_YOUR_CART_IMPRESSION_PATH)
        val engagedBrandsPositions = testImpressionsRecorder.positionsForPath(ENGAGED_BRANDS_IMPRESSION_PATH)
        assertThat(completeYourCartPositions).containsExactly(
            "imp_cyc-1_p_1" to 1,
            "imp_cyc-1_p_2" to 2,
            "imp_cyc-2_p_1" to 3,
            "imp_cyc-2_p_2" to 4,
        )
        assertThat(engagedBrandsPositions).containsExactly(
            "imp_engaged-1_p_1" to 1,
            "imp_engaged-1_p_2" to 2,
        )
        assertThat(testImpressionsRecorder.productTilesCalls.map { it.productSurfaceContainer })
            .containsExactly(
                ProductSurfaceContainer.HOME_COMPLETE_YOUR_CART_PRODUCTS,
                ProductSurfaceContainer.HOME_NEW_PRODUCTS_FROM_BRANDS_YOU_LIKE_PRODUCTS,
                ProductSurfaceContainer.HOME_COMPLETE_YOUR_CART_PRODUCTS,
            )
        assertThat(testImpressionsRecorder.productTilesCalls.map { it.tiles.size }).containsExactly(2, 2, 2)
    }

    @Test
    fun `same product images in different brand highlight containers record separate unique impressions`() {
        val sharedProductImages = brandHighlightProductImages(brandToken = "shared", count = 2)
        val completeYourCartImages = sharedProductImages.mapIndexed { index, productImage ->
            productImage.copy(impressionId = "imp_cyc_${index + 1}")
        }
        val engagedBrandsImages = sharedProductImages.mapIndexed { index, productImage ->
            productImage.copy(impressionId = "imp_engaged_${index + 1}")
        }

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(
                brandHighlightComponent(
                    componentName = COMPLETE_YOUR_CART_COMPONENT_NAME,
                    productSurfaceContainer = ProductSurfaceContainer.HOME_COMPLETE_YOUR_CART_PRODUCTS,
                    productImages = completeYourCartImages,
                ),
                brandHighlightComponent(
                    componentName = ENGAGED_BRANDS_COMPONENT_NAME,
                    productSurfaceContainer = ProductSurfaceContainer.HOME_NEW_PRODUCTS_FROM_BRANDS_YOU_LIKE_PRODUCTS,
                    productImages = engagedBrandsImages,
                ),
            ),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.productTilesCalls).hasSize(2)
        val callsByContainer = testImpressionsRecorder.productTilesCalls.associateBy { it.productSurfaceContainer }
        assertThat(callsByContainer.keys).containsExactlyInAnyOrder(
            ProductSurfaceContainer.HOME_COMPLETE_YOUR_CART_PRODUCTS,
            ProductSurfaceContainer.HOME_NEW_PRODUCTS_FROM_BRANDS_YOU_LIKE_PRODUCTS,
        )
        with(callsByContainer.getValue(ProductSurfaceContainer.HOME_COMPLETE_YOUR_CART_PRODUCTS)) {
            assertThat(tiles.map { it.productToken })
                .containsExactlyElementsOf(sharedProductImages.map { it.productToken })
            assertThat(tiles.map { it.imageToken })
                .containsExactlyElementsOf(sharedProductImages.map { it.productImage?.token })
            assertThat(tiles.map { it.impressionId })
                .containsExactlyElementsOf(completeYourCartImages.map { it.impressionId })
        }
        with(callsByContainer.getValue(ProductSurfaceContainer.HOME_NEW_PRODUCTS_FROM_BRANDS_YOU_LIKE_PRODUCTS)) {
            assertThat(tiles.map { it.productToken })
                .containsExactlyElementsOf(sharedProductImages.map { it.productToken })
            assertThat(tiles.map { it.imageToken })
                .containsExactlyElementsOf(sharedProductImages.map { it.productImage?.token })
            assertThat(tiles.map { it.impressionId })
                .containsExactlyElementsOf(engagedBrandsImages.map { it.impressionId })
        }
        assertThat(
            testImpressionsRecorder.productTilesCalls.flatMap { call ->
                call.tiles.map { it.impressionId }
            },
        ).doesNotHaveDuplicates()
    }

    @Test
    fun `recordImpression logs BrandInfo badges when insiderBenefits is absent`() {
        val renderedBadges = listOf(insiderBadge("Free shipping"))
        val component = brandHighlightComponent(
            productImages = brandHighlightProductImages(brandToken = BRAND_TOKEN, count = 1),
            badges = renderedBadges,
        )

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        val loggedBadges = testImpressionsRecorder.productTilesCalls.single().tiles.single().brandBadges
        assertThat(loggedBadges.insiderFreeShipping).isFalse()
        assertThat(loggedBadges.badges).isEqualTo(renderedBadges)
    }

    @Test
    fun `recordImpression logs BrandInfo badges alongside insiderBenefits`() {
        val renderedBadges = listOf(insiderBadge("Free shipping"))
        val component = brandHighlightComponent(
            productImages = brandHighlightProductImages(brandToken = BRAND_TOKEN, count = 1),
            badges = renderedBadges,
            insiderBenefits = ApplicableMembershipBenefits(
                benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_OPENING_ORDER_DISCOUNT),
                openingOrderDiscountBps = 500,
            ),
        )

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        val loggedBadges = testImpressionsRecorder.productTilesCalls.single().tiles.single().brandBadges
        assertThat(loggedBadges.insiderFreeShipping).isTrue()
        assertThat(loggedBadges.openingOrderDiscountImpressionType)
            .isEqualTo(OpeningOrderDiscountImpressionType.OPENING_ORDER_DISCOUNT_IMPRESSION_TYPE_MAOO)
        assertThat(loggedBadges.badges).isEqualTo(renderedBadges)
    }

    @Test
    fun `brand highlight products do not consume paginated feed positions`() {
        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(
                tileWrapperComponent("grid-1"),
                brandHighlightComponent(
                    componentName = COMPLETE_YOUR_CART_COMPONENT_NAME,
                    productImages = brandHighlightProductImages(brandToken = "cyc", count = 4),
                ),
                tileWrapperComponent("grid-2"),
            ),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
            impressionPagination = LayoutImpressionsRecorder.ImpressionPagination(pageNumber = 2, pageSize = 30),
        )

        val gridPositions = testImpressionsRecorder.positionsForPath(DEFAULT_COMPONENT_IMPRESSION_PATH)
        val brandHighlightPositions = testImpressionsRecorder.positionsForPath(COMPLETE_YOUR_CART_IMPRESSION_PATH)
        assertThat(gridPositions).containsExactly("grid-1" to 31, "grid-2" to 32)
        assertThat(brandHighlightPositions).containsExactly(
            "imp_cyc_p_1" to 1,
            "imp_cyc_p_2" to 2,
            "imp_cyc_p_3" to 3,
            "imp_cyc_p_4" to 4,
        )
    }

    @Test
    fun `recordImpression uses default component impression path when loggingData impressionPath is null`() {
        val component = buildComponent(impressionPath = null)

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.productTilesCalls).hasSize(1)
        assertThat(testImpressionsRecorder.productTilesCalls[0].recordedImpressionRequest?.path)
            .isEqualTo(DEFAULT_COMPONENT_IMPRESSION_PATH)
    }

    @Test
    fun `recordImpression uses component loggingData impressionPath when present`() {
        val component = buildComponent(impressionPath = OVERRIDE_COMPONENT_IMPRESSION_PATH)

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.productTilesCalls).hasSize(1)
        assertThat(testImpressionsRecorder.productTilesCalls[0].recordedImpressionRequest?.path)
            .isEqualTo(OVERRIDE_COMPONENT_IMPRESSION_PATH)
    }

    @Test
    fun `recordImpression with mixed items preserves original feed order for logged positions`() {
        val layoutElement1 = LayoutElement(
            type = LayoutElement.Type.LARGE_PRODUCT_GRID,
            onClickEventName = "le_first",
        )
        val component = Component(
            loggingData = ComponentLoggingData(
                componentType = "PRODUCT_TILE_CAROUSEL",
                componentName = "comp_second",
            ),
        )
        val layoutElement2 = LayoutElement(
            type = LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL,
            onClickEventName = "le_third",
        )

        layoutImpressionsRecorder.recordImpression(
            displayPage = LayoutElement.DisplayPage.HOMEPAGE,
            items = listOf(
                LayoutElementOrSduiComponent(layoutElement = layoutElement1),
                LayoutElementOrSduiComponent(sduiComponent = component),
                LayoutElementOrSduiComponent(layoutElement = layoutElement2),
            ),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        // All three items should be logged in original order with sequential positions.
        assertThat(testImpressionsRecorder.layoutImpressionCalls).hasSize(3)
        assertThat(testImpressionsRecorder.layoutImpressionCalls.map { it.name })
            .containsExactly("le_first", "comp_second", "le_third")
        assertThat(testImpressionsRecorder.layoutImpressionCalls.map { it.position })
            .containsExactly(1, 2, 3)

        // Only one impression request should be stored for the entire fetch.
        assertThat(testImpressionsRecorder.storeImpressionRequestCalls).hasSize(1)
    }

    @Test
    fun `impressionPagination records feed-absolute tile positions across single-tile components`() {
        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(
                tileWrapperComponent("imp-1"),
                tileWrapperComponent("imp-2"),
                tileWrapperComponent("imp-3"),
            ),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
            impressionPagination = LayoutImpressionsRecorder.ImpressionPagination(pageNumber = 2, pageSize = 30),
        )

        assertThat(testImpressionsRecorder.storeImpressionRequestCalls)
            .containsExactly("/retailer-homepage" to testRequestId)
        assertThat(testImpressionsRecorder.layoutImpressionCalls).hasSize(3)
        assertThat(testImpressionsRecorder.layoutImpressionCalls.map { it.position }).containsExactly(1, 2, 3)

        assertThat(testImpressionsRecorder.productTilesCalls).hasSize(3)
        assertThat(testImpressionsRecorder.productTilesCalls.map { it.recordedImpressionRequest?.path })
            .containsOnly(DEFAULT_COMPONENT_IMPRESSION_PATH)
        val positionsByImpressionId = testImpressionsRecorder.productTilesCalls
            .flatMap { it.overridePositionsByImpressionId.toList() }
        assertThat(positionsByImpressionId)
            .containsExactly("imp-1" to 31, "imp-2" to 32, "imp-3" to 33)
    }

    @Test
    fun `postSlottingCandidateSetIdByImpressionId is forwarded to product tile recording`() {
        val postSlottingCandidateSetIdByImpressionId = mapOf(
            "imp-1" to "layoutcandset2345672",
            "imp-2" to "layoutcandset2345672",
        )

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(tileWrapperComponent("imp-1"), tileWrapperComponent("imp-2")),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
            postSlottingCandidateSetIdByImpressionId = postSlottingCandidateSetIdByImpressionId,
        )

        assertThat(testImpressionsRecorder.productTilesCalls).hasSize(2).allSatisfy { call ->
            assertThat(call.postSlottingCandidateSetIdByImpressionId).isEqualTo(postSlottingCandidateSetIdByImpressionId)
        }
    }

    @Test
    fun `cachedRequestId is recorded on the impression request and only on tiles served by the cached search`() {
        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(tileWrapperComponent("imp-1"), tileWrapperComponent("imp-2")),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
            cachedRequestId = "cached-request-id",
            cachedRequestIdByImpressionId = mapOf("imp-1" to "cached-request-id"),
        )

        assertThat(testImpressionsRecorder.storedCachedRequestIds).containsExactly("cached-request-id")
        assertThat(testImpressionsRecorder.productTilesCalls.map { it.recordedImpressionRequest?.cachedRequestId })
            .containsExactly("cached-request-id", null)
    }

    @Test
    fun `without cachedRequestId the impression request and product tiles record no cached request id`() {
        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(tileWrapperComponent("imp-1")),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.storedCachedRequestIds).containsExactly(null)
        assertThat(testImpressionsRecorder.productTilesCalls.map { it.recordedImpressionRequest?.cachedRequestId })
            .containsExactly(null)
    }

    @Test
    fun `impressionPagination on the first page starts tile positions at 1`() {
        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(tileWrapperComponent("imp-1"), tileWrapperComponent("imp-2")),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
            impressionPagination = LayoutImpressionsRecorder.ImpressionPagination(pageNumber = 1, pageSize = 30),
        )

        val positionsByImpressionId = testImpressionsRecorder.productTilesCalls
            .flatMap { it.overridePositionsByImpressionId.toList() }
        assertThat(positionsByImpressionId).containsExactly("imp-1" to 1, "imp-2" to 2)
    }

    @Test
    fun `paginated compiles off the home feed restart positions per page and count each container separately`() {
        val carouselTiles = listOf("car-1", "car-2").map { impressionId ->
            tileWrapperComponent(impressionId).tileWrapperComponent!!.tile!!
        }
        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.CATEGORY_PAGE,
            components = listOf(
                tileWrapperComponent("imp-1"),
                tileWrapperComponent("imp-2"),
                Component(
                    loggingData = ComponentLoggingData(componentType = "CAROUSEL_COMPONENT", componentName = "carousel"),
                    carouselComponent = CarouselComponent(tiles = carouselTiles),
                ),
                tileWrapperComponent("imp-3"),
            ),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
            impressionPagination = LayoutImpressionsRecorder.ImpressionPagination(pageNumber = 2, pageSize = 30),
        )

        val positionsByImpressionId = testImpressionsRecorder.productTilesCalls
            .flatMap { it.overridePositionsByImpressionId.toList() }
        assertThat(positionsByImpressionId).containsExactly(
            "imp-1" to 1,
            "imp-2" to 2,
            "car-1" to 1,
            "car-2" to 2,
            "imp-3" to 3,
        )
    }

    @Test
    fun `without impressionPagination tile wrapper components record layout impressions and no position overrides`() {
        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(tileWrapperComponent("imp-1"), tileWrapperComponent("imp-2")),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.layoutImpressionCalls).hasSize(2)
        assertThat(testImpressionsRecorder.productTilesCalls).hasSize(2)
        assertThat(testImpressionsRecorder.productTilesCalls.flatMap { it.overridePositionsByImpressionId.toList() })
            .isEmpty()
    }

    @Test
    fun `a tile carrying no product is dropped before feed positions are assigned`() {
        val component = Component(
            loggingData = ComponentLoggingData(
                componentType = LayoutElement.Type.LARGE_PRODUCT_GRID.name,
                componentName = COMPONENT_NAME,
            ),
            carouselComponent = CarouselComponent(
                tiles = listOf(
                    Tile(productTile = Tile.SduiProductTile(product = LeanProductTile())),
                    Tile(
                        productTile = Tile.SduiProductTile(
                            product = LeanProductTile(
                                product = LeanProductTile.LeanProduct(
                                    token = PRODUCT_TOKEN,
                                    impressionId = "imp-2",
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
            impressionPagination = LayoutImpressionsRecorder.ImpressionPagination(pageNumber = 1, pageSize = 10),
        )

        val productTilesCall = testImpressionsRecorder.productTilesCalls.single()
        assertThat(productTilesCall.tiles.map { it.productToken }).containsExactly(PRODUCT_TOKEN)
        assertThat(productTilesCall.overridePositionsByImpressionId).isEqualTo(mapOf("imp-2" to 1))
    }

    @Test
    fun `renderable product tiles record product impressions from tile metadata and hero image`() {
        val heroImage = Image(token = "i_hero", url = "https://example.com/hero.png")
        val component = renderableProductTileComponent(heroImage = heroImage)

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        val recordedTile = testImpressionsRecorder.productTilesCalls.single().tiles.single()
        with(recordedTile) {
            assertThat(imageToken).isEqualTo(heroImage.token)
            assertThat(productToken).isEqualTo(PRODUCT_TOKEN)
            assertThat(brandToken).isEqualTo(BRAND_TOKEN)
            assertThat(impressionId).isEqualTo("imp-1")
            assertThat(promotedBy).containsExactly(PromotedType.ADS)
            assertThat(badges).isEmpty()
        }
    }

    @Test
    fun `renderable product tiles record the badges and brand badges given for their impression id`() {
        val productImpressionBadges = ProductImpressionBadges(
            badges = listOf(
                insiderBadge("Free shipping"),
                Badge(type = Badge.BadgeType.FAIRE_BESTSELLER, displayToUser = false),
            ),
            brandBadges = TileImpressionMetadataCalculator.getForProduct(
                benefits = ApplicableMembershipBenefits(
                    benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_OPENING_ORDER_DISCOUNT),
                    openingOrderDiscountBps = 500,
                ),
            ),
        )

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(renderableProductTileComponent()),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
            productImpressionBadgesByImpressionId = mapOf("imp-1" to productImpressionBadges),
        )

        val recordedTile = testImpressionsRecorder.productTilesCalls.single().tiles.single()
        assertThat(recordedTile.badges).isEqualTo(productImpressionBadges.badges)
        assertThat(recordedTile.brandBadges).isEqualTo(productImpressionBadges.brandBadges)
    }

    @Test
    fun `renderable product tiles without badges for their impression id record the no-benefits brand badges`() {
        val component = renderableProductTileComponent()

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        val loggedBadges = testImpressionsRecorder.productTilesCalls.single().tiles.single().brandBadges
        assertThat(loggedBadges.insiderFreeShipping).isFalse()
        assertThat(loggedBadges.insiderOpeningOrderDiscountBps).isNull()
    }

    @Test
    fun `renderable product tiles without a product token record no product impressions`() {
        val component = Component(
            loggingData = ComponentLoggingData(
                componentType = "TILE_WRAPPER_COMPONENT",
                componentName = COMPONENT_NAME,
            ),
            tileWrapperComponent = TileWrapperComponent(
                tile = Tile(renderableProductTile = RenderableProductTile()),
            ),
        )

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.productTilesCalls.single().tiles).isEmpty()
    }

    @Test
    fun `recordImpression skips recording when session data is unavailable`() {
        every { mockSessionDataProvider.get() } returns null
        val component = buildComponent(impressionPath = null)

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.storeImpressionRequestCalls).isEmpty()
        assertThat(testImpressionsRecorder.productTilesCalls).isEmpty()
        assertThat(testImpressionsRecorder.layoutImpressionCalls).isEmpty()
    }

    private fun renderableProductTileComponent(heroImage: Image = Image(token = "i_hero")): Component {
        return Component(
            loggingData = ComponentLoggingData(
                componentType = "TILE_WRAPPER_COMPONENT",
                componentName = COMPONENT_NAME,
            ),
            tileWrapperComponent = TileWrapperComponent(
                tile = Tile(
                    renderableProductTile = RenderableProductTile(
                        media = RenderableProductTileMediaSection(
                            content = RenderableProductTileMediaSection.Content(
                                items = listOf(RenderableProductTileMediaSection.MediaItem(image = heroImage)),
                            ),
                        ),
                        metadata = RenderableProductTileMetadata(
                            productToken = PRODUCT_TOKEN,
                            brandToken = BRAND_TOKEN,
                            loggingMetadata = RenderableProductTileMetadata.LoggingMetadata(
                                impressionId = "imp-1",
                                promotedBy = listOf(PromotedType.ADS),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    private fun tileWrapperComponent(impressionId: String): Component {
        return Component(
            loggingData = ComponentLoggingData(
                componentType = "TILE_WRAPPER_COMPONENT",
                componentName = COMPONENT_NAME,
            ),
            tileWrapperComponent = TileWrapperComponent(
                tile = Tile(
                    productTile = Tile.SduiProductTile(
                        product = LeanProductTile(
                            product = LeanProductTile.LeanProduct(
                                token = "p-$impressionId",
                                impressionId = impressionId,
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    private fun brandHighlightComponent(
        componentName: String = COMPONENT_NAME,
        productSurfaceContainer: ProductSurfaceContainer = ProductSurfaceContainer.HOME_COMPLETE_YOUR_CART_PRODUCTS,
        brandToken: String = BRAND_TOKEN,
        productImages: List<BrandHighlightTile.ProductTileImage>,
        insiderBenefits: ApplicableMembershipBenefits? = null,
        badges: List<Badge> = listOf(),
    ): Component {
        return Component(
            loggingData = ComponentLoggingData(
                componentType = "TILE_WRAPPER_COMPONENT",
                componentName = componentName,
                componentContainerDefinition = ComponentContainerDefinition(
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = productSurfaceContainer,
                        productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                    ),
                ),
            ),
            tileWrapperComponent = TileWrapperComponent(
                tile = Tile(
                    brandHighlightTile = BrandHighlightTile(
                        brandInfo = BrandHighlightTile.BrandInfo(
                            brandToken = brandToken,
                            impressionId = "brand-impression-$brandToken",
                            insiderBenefits = insiderBenefits,
                            badges = badges,
                        ),
                        productImages = productImages,
                    ),
                ),
            ),
        )
    }

    private fun insiderBadge(text: String): Badge {
        return Badge(
            type = Badge.BadgeType.FREE_SHIPPING,
            style = BadgeStyle(
                responsiveBadgeMessage = ResponsiveBadgeText(
                    mobileAndAbove = text,
                ),
                altText = text,
            ),
        )
    }

    private fun brandHighlightProductImages(
        brandToken: String,
        count: Int,
    ): List<BrandHighlightTile.ProductTileImage> {
        return List(count) { index ->
            BrandHighlightTile.ProductTileImage(
                productToken = "${brandToken}_p_${index + 1}",
                productImage = Image(
                    token = "i_${brandToken}_${index + 1}",
                    url = "https://img/$brandToken/${index + 1}.jpg",
                ),
                impressionId = "imp_${brandToken}_p_${index + 1}",
            )
        }
    }

    private fun buildComponent(impressionPath: String?): Component {
        val leanProductTile = LeanProductTile(
            product = LeanProductTile.LeanProduct(
                token = PRODUCT_TOKEN,
                brandToken = BRAND_TOKEN,
            ),
        )
        val brandTile = BrandTile(token = BRAND_TOKEN)
        return Component(
            loggingData = ComponentLoggingData(
                componentType = LayoutElement.Type.LARGE_PRODUCT_GRID.name,
                componentName = COMPONENT_NAME,
                impressionPath = impressionPath,
            ),
            carouselComponent = CarouselComponent(
                tiles = listOf(
                    Tile(
                        productWithBrandInfoTile = ProductWithBrandInfoTile(
                            product = leanProductTile,
                            brand = brandTile,
                        ),
                    ),
                ),
            ),
        )
    }
}
