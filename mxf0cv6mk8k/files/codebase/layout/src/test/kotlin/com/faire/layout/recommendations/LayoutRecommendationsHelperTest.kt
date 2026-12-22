package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.products.testFindSimilarTilePostProcessor
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout.server_driven_ui_converters.utils.testSlateCarouselEligibilityResolver
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.CarouselStyle.LoopBehavior
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LeanProductTile.Brand
import com.faire.proto.data.LeanProductTile.LeanProduct
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_DECLUTTERED_SEEN
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PEEK_TOLERANCE = 0.001f

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class LayoutRecommendationsHelperTest {

    private val mockNavigationLinkResolver = mockk<SDUINavigationLinkResolver>()
    private val mockActionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val mockUrlFactory = mockk<UrlFactory>()
    private val settings = mockk<Settings>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val retailerSession = mockk<RetailerSessionData>(relaxed = true)
    private val renderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()

    private lateinit var helper: LayoutRecommendationsHelper

    @BeforeEach
    fun setUp() {
        every { mockNavigationLinkResolver.resolveLink(any()) } answers {
            firstArg<HttpUrl>().toString()
        }
        every { mockActionScopedRequestInformation.getIfInScope() } returns null
        every { mockUrlFactory.productPage(any(), any()) } returns "https://faire.com/product/test".toHttpUrl()
        every { sessionDataProvider.get() } returns retailerSession
        stubSlateCarouselSetting(enabled = false)
        stubRenderableTileAdaptor(adaptor = null)

        helper = createHelper(findSimilarTilePostProcessor = testFindSimilarTilePostProcessor())
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `buildDiscoveryCarousel builds one tile per product when all brands are present`() {
        val brandToken = "br_abc".toToken<BRAND>()
        val tiles = listOf(
            createLeanProductTile("p_1".toToken<PRODUCT>(), brandToken),
            createLeanProductTile("p_2".toToken<PRODUCT>(), brandToken),
        )
        val brands = mapOf(brandToken to createBrand(brandToken))

        val carousel = helper.buildDiscoveryCarousel(
            leanProductTiles = tiles,
            brandsByToken = brands,
            title = "Recently Viewed",
            urlFactory = mockUrlFactory,
        ).carouselComponent

        assertThat(carousel.tiles).hasSize(2)
    }

    @Test
    fun `buildDiscoveryCarousel skips tiles whose brand is missing from brandsByToken`() {
        val brandToken = "br_abc".toToken<BRAND>()
        val missingBrandToken = "br_xyz".toToken<BRAND>()
        val tiles = listOf(
            createLeanProductTile("p_1".toToken<PRODUCT>(), brandToken),
            createLeanProductTile("p_2".toToken<PRODUCT>(), missingBrandToken),
        )
        val brands = mapOf(brandToken to createBrand(brandToken))

        val carousel = helper.buildDiscoveryCarousel(
            leanProductTiles = tiles,
            brandsByToken = brands,
            title = "Recently Viewed",
            urlFactory = mockUrlFactory,
        ).carouselComponent

        assertThat(carousel.tiles).hasSize(1)
    }

    @Test
    fun `buildDiscoveryCarousel hides find similar when the visual overwhelm treatment hides it`() {
        val brandToken = "br_abc".toToken<BRAND>()
        val tiles = listOf("p_1", "p_2").map {
            createLeanProductTile(it.toToken<PRODUCT>(), brandToken, FindSimilarProductsMetadata())
        }
        val brands = mapOf(brandToken to createBrand(brandToken))

        val carousel = createHelper(
            findSimilarTilePostProcessor = testFindSimilarTilePostProcessor(hideFindSimilar = true),
        ).buildDiscoveryCarousel(
            leanProductTiles = tiles,
            brandsByToken = brands,
            title = "Ideas for you",
            urlFactory = mockUrlFactory,
        ).carouselComponent

        assertThat(carousel.tiles.map { it.productWithBrandInfoTile!!.product!!.findSimilarProductsMetadata })
            .containsOnly(null)
        assertThat(carousel.tiles.map { tile -> tile.onView.mapNotNull { it.recordMilestone?.milestone } })
            .containsExactly(listOf(SEARCH_FIND_SIMILAR_DECLUTTERED_SEEN), listOf())
    }

    @Test
    fun `buildDiscoveryCarousel sets the carousel title from the provided title string`() {
        val brandToken = "br_abc".toToken<BRAND>()
        val tiles = listOf(createLeanProductTile("p_1".toToken<PRODUCT>(), brandToken))
        val brands = mapOf(brandToken to createBrand(brandToken))

        val carousel = helper.buildDiscoveryCarousel(
            leanProductTiles = tiles,
            brandsByToken = brands,
            title = "Recently Viewed",
            urlFactory = mockUrlFactory,
        ).carouselComponent

        assertThat(carousel.title!!.text).isEqualTo("Recently Viewed")
        assertThat(carousel.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
    }

    @Test
    fun `buildDiscoveryCarousel style has no-loop behavior and fractional tile widths`() {
        val brandToken = "br_abc".toToken<BRAND>()
        val tiles = listOf(createLeanProductTile("p_1".toToken<PRODUCT>(), brandToken))
        val brands = mapOf(brandToken to createBrand(brandToken))

        val carousel = helper.buildDiscoveryCarousel(
            leanProductTiles = tiles,
            brandsByToken = brands,
            title = "Recently Viewed",
            urlFactory = mockUrlFactory,
        ).carouselComponent

        val style = carousel.style!!
        assertThat(style.tileSpacing).isNull()
        assertThat(style.responsiveTileSpacing).isNull()
        assertThat(style.loopBehavior).isEqualTo(LoopBehavior.NO_LOOP)
        assertThat(style.navigationControl).isEqualTo(NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)

        val responsive = style.tileWidth!!.fractional!!.responsiveTilesPerSlide!!
        assertThat(responsive.mobileAndAbove).isEqualTo(2.25f)
        assertThat(responsive.tabletAndAbove).isEqualTo(4.25f)
        assertThat(responsive.desktopAndAbove).isEqualTo(5f)
        assertThat(responsive.xLargeAndAbove).isEqualTo(6f)
    }

    @Test
    fun `buildDiscoveryCarousel stays gen-1 and returns the setting name when the setting is off`() {
        val discoveryCarousel = buildSingleTileDiscoveryCarousel()

        with(discoveryCarousel.carouselComponent) {
            assertThat(title!!.text).isEqualTo("Recently Viewed")
            assertThat(style).isNotNull()
            assertThat(header_).isNull()
            assertThat(itemsPerView).isNull()
            assertThat(peekNextPercent).isNull()
        }
        assertThat(discoveryCarousel.settingName).isEqualTo(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `buildDiscoveryCarousel emits a Slate carousel with peek when the setting is on`() {
        stubSlateCarouselSetting(enabled = true)

        val discoveryCarousel = buildSingleTileDiscoveryCarousel()

        with(discoveryCarousel.carouselComponent) {
            assertThat(header_!!.title).isEqualTo("Recently Viewed")
            assertThat(header_!!.description).isNull()
            assertThat(itemsPerView).isEqualTo(
                ResponsiveInt(mobileAndAbove = 2, tabletAndAbove = 4, desktopAndAbove = 5, xLargeAndAbove = 6),
            )
            assertThat(peekNextPercent!!).isCloseTo(0.25f, within(PEEK_TOLERANCE))
            assertThat(tiles).hasSize(1)
            assertThat(action).isNull()
            assertThat(title).isNull()
            assertThat(style).isNull()
            assertThat(ctaButton).isNull()
        }
        assertThat(discoveryCarousel.settingName).isEqualTo(SDUI_SLATE_CAROUSEL_261006.name)
    }

    @Test
    fun `buildDiscoveryCarousel stays gen-1 without a setting name for a non-retailer session`() {
        stubSlateCarouselSetting(enabled = true)
        every { sessionDataProvider.get() } returns mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns null
        }

        val discoveryCarousel = buildSingleTileDiscoveryCarousel()

        assertThat(discoveryCarousel.carouselComponent.itemsPerView).isNull()
        assertThat(discoveryCarousel.carouselComponent.title!!.text).isEqualTo("Recently Viewed")
        assertThat(discoveryCarousel.settingName).isNull()
    }

    @Test
    fun `buildDiscoveryCarousel emits legacy product tiles when the renderable tile gate is off`() {
        val tiles = buildSingleTileDiscoveryCarousel().carouselComponent.tiles

        assertThat(tiles).singleElement().satisfies({ tile ->
            assertThat(tile.productWithBrandInfoTile).isNotNull()
            assertThat(tile.renderableProductTile).isNull()
        })
    }

    @Test
    fun `buildDiscoveryCarousel emits renderable product tiles when the renderable tile gate is on`() {
        val adaptor = mockk<LoggedInRenderableProductTileAdaptor>()
        every { adaptor.adapt(any(), any()) } returns mockk(relaxed = true)
        stubRenderableTileAdaptor(adaptor = adaptor)

        val tiles = buildSingleTileDiscoveryCarousel().carouselComponent.tiles

        assertThat(tiles).singleElement().satisfies({ tile ->
            assertThat(tile.renderableProductTile).isNotNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
        })
    }

    @Test
    fun `buildDiscoveryCarousel does not resolve the renderable tile gate when there is no session`() {
        every { sessionDataProvider.get() } returns null

        val tiles = buildSingleTileDiscoveryCarousel().carouselComponent.tiles

        assertThat(tiles.single().renderableProductTile).isNull()
        verify(exactly = 0) {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        }
    }

    private fun buildSingleTileDiscoveryCarousel(): LayoutRecommendationsHelper.DiscoveryCarousel {
        val brandToken = "br_abc".toToken<BRAND>()
        return helper.buildDiscoveryCarousel(
            leanProductTiles = listOf(createLeanProductTile("p_1".toToken<PRODUCT>(), brandToken)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            title = "Recently Viewed",
            urlFactory = mockUrlFactory,
        )
    }

    private fun stubSlateCarouselSetting(enabled: Boolean) {
        every { settings.get(retailerSession, SDUI_SLATE_CAROUSEL_261006) } returns enabled
    }

    private fun stubRenderableTileAdaptor(adaptor: LoggedInRenderableProductTileAdaptor?) {
        every {
            renderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                sessionData = any(),
                setting = ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
            )
        } returns adaptor
    }

    private fun createHelper(findSimilarTilePostProcessor: FindSimilarTilePostProcessor): LayoutRecommendationsHelper {
        return LayoutRecommendationsHelper(
            sduiNavigationLinkResolver = mockNavigationLinkResolver,
            actionScopedRequestInformation = mockActionScopedRequestInformation,
            slateEligibilityResolver = testSlateCarouselEligibilityResolver(settings),
            sessionDataProvider = sessionDataProvider,
            renderableTileAdaptorResolver = renderableTileAdaptorResolver,
            findSimilarTilePostProcessor = findSimilarTilePostProcessor,
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )
    }

    private fun createLeanProductTile(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        findSimilarProductsMetadata: FindSimilarProductsMetadata? = null,
    ): LeanProductTile {
        return LeanProductTile(
            product = LeanProduct(
                token = productToken.id,
                brandToken = brandToken.id,
            ),
            findSimilarProductsMetadata = findSimilarProductsMetadata,
        )
    }

    private fun createBrand(brandToken: Token<BRAND>): Brand {
        return Brand(
            name = "Test Brand",
            token = brandToken.id,
        )
    }
}
