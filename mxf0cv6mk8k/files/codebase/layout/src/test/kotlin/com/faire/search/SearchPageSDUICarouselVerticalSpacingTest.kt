package com.faire.search

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.retailers.RetailerMilestoneDataLoader
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.testSDUITextSiblingDualWriter
import com.faire.layout.tiles.ProductTileComponentsBuilder
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_ATC_BUTTON_ON_SEARCH_RELAUNCH_260925
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.proto.data.Component
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LeanProductTile.LeanProduct
import com.faire.proto.data.Spacing
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class SearchPageSDUICarouselVerticalSpacingTest {

    private val mockNavigationLinkResolver = mockk<SDUINavigationLinkResolver>()
    private val mockStringTranslator = mockk<StringTranslator>()
    private val mockRequestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>()
    private val mockUrlFactory = mockk<UrlFactory>()
    private val mockEnv = mockk<Env>()
    private val mockSettings = mockk<Settings>(relaxed = true)
    private val mockSessionDataProvider = mockk<SessionDataProvider>()
    private val mockRetailerMilestoneDataLoader = mockk<RetailerMilestoneDataLoader>(relaxed = true)
    private val mockFindSimilarTilePostProcessor = mockk<FindSimilarTilePostProcessor>(relaxed = true)
    private val mockRenderableTileAdaptorResolver = mockk<RenderableProductTileAdaptorResolver>()

    private lateinit var helper: SearchPageSDUIComponentHelpers

    @BeforeEach
    fun setUp() {
        every { mockNavigationLinkResolver.resolveLink(any()) } returns "https://faire.com/product/test"
        every { mockRequestInformationProvider.getIfInScope() } returns null
        every { mockUrlFactory.productPage(any(), any()) } returns "https://faire.com/product/test".toHttpUrl()

        val mockSession = mockk<SessionData>()
        every { mockSession.retailerToken } returns "r_test".toToken<RETAILER>()
        every { mockSessionDataProvider.get() } returns mockSession
        every {
            mockRenderableTileAdaptorResolver.getRetailerSettingRenderableTileAdaptorOrNull(
                any(),
                ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708,
            )
        } returns null
        every {
            mockSettings.get(any<RetailerSessionData>(), ENABLE_ATC_BUTTON_ON_SEARCH_RELAUNCH_260925)
        } returns false
        every {
            mockStringTranslator.get("layout.server_driven_ui.irrelevant_products_carousel.title.v3")
        } returns "Explore beyond your search"
        mockkObject(ComponentContainerDefinitionConverter)
        every {
            ComponentContainerDefinitionConverter.getComponentContainerDefinition(any())
        } returns null

        every { mockFindSimilarTilePostProcessor.applyToSduiTiles(any(), any(), any(), any()) } answers { firstArg() }

        helper = SearchPageSDUIComponentHelpers(
            sduiNavigationLinkResolver = mockNavigationLinkResolver,
            stringTranslator = mockStringTranslator,
            requestInformationProvider = mockRequestInformationProvider,
            settings = mockSettings,
            sessionDataProvider = mockSessionDataProvider,
            headerCommunityComponentResolver = mockk(relaxed = true),
            findSimilarTilePostProcessor = mockFindSimilarTilePostProcessor,
            renderableTileAdaptorResolver = mockRenderableTileAdaptorResolver,
            productTileComponentsBuilder = ProductTileComponentsBuilder(
                sduiNavigationLinkResolver = mockNavigationLinkResolver,
                requestInformationProvider = mockRequestInformationProvider,
                env = mockEnv,
                sessionDataProvider = mockSessionDataProvider,
                retailerMilestoneDataLoader = mockRetailerMilestoneDataLoader,
                findSimilarTilePostProcessor = mockFindSimilarTilePostProcessor,
            ),
            sduiTextSiblingDualWriter = testSDUITextSiblingDualWriter(),
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `irrelevance carousel in treatment uses 12px vertical spacing with 24px below on desktop`() {
        val component = buildIrrelevanceCarousel(useTreatmentStyling = true)

        with(component.style!!) {
            assertThat(responsiveTopSpacing?.mobileAndAbove).isEqualTo(Spacing.S)
            assertThat(responsiveTopSpacing?.tabletAndAbove).isEqualTo(Spacing.S)
            assertThat(responsiveTopSpacing?.desktopAndAbove).isEqualTo(Spacing.S)
            assertThat(responsiveBottomSpacing?.mobileAndAbove).isEqualTo(Spacing.S)
            assertThat(responsiveBottomSpacing?.tabletAndAbove).isEqualTo(Spacing.S)
            assertThat(responsiveBottomSpacing?.desktopAndAbove).isEqualTo(Spacing.L)
        }
    }

    @Test
    fun `irrelevance carousel in control keeps existing vertical spacing`() {
        val component = buildIrrelevanceCarousel(useTreatmentStyling = false)

        with(component.style!!) {
            assertThat(responsiveTopSpacing?.mobileAndAbove).isEqualTo(Spacing.L)
            assertThat(responsiveTopSpacing?.tabletAndAbove).isEqualTo(Spacing.L)
            assertThat(responsiveTopSpacing?.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
            assertThat(responsiveBottomSpacing?.mobileAndAbove).isEqualTo(Spacing.L)
            assertThat(responsiveBottomSpacing?.tabletAndAbove).isEqualTo(Spacing.L)
            assertThat(responsiveBottomSpacing?.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
        }
    }

    private fun buildIrrelevanceCarousel(useTreatmentStyling: Boolean): Component {
        val brandToken = "brand_test".toToken<BRAND>()
        return helper.buildIrrelevantProductCarouselComponent(
            leanProductTiles = listOf(createLeanProductTile("product_1", brandToken)),
            brandsByToken = mapOf(brandToken to createBrand(brandToken)),
            urlFactory = mockUrlFactory,
            requestId = "request-id",
            useTreatmentStyling = useTreatmentStyling,
        )
    }

    private fun Component.assertTreatmentVerticalSpacing() {
        with(style!!) {
            assertThat(responsiveTopSpacing?.mobileAndAbove).isEqualTo(Spacing.S)
            assertThat(responsiveTopSpacing?.desktopAndAbove).isEqualTo(Spacing.S)
            assertThat(responsiveBottomSpacing?.mobileAndAbove).isEqualTo(Spacing.S)
            assertThat(responsiveBottomSpacing?.desktopAndAbove).isEqualTo(Spacing.L)
        }
    }

    private fun createLeanProductTile(productToken: String, brandToken: Token<BRAND>): LeanProductTile {
        return LeanProductTile(
            product = LeanProduct(
                token = productToken,
                name = "Test Product",
                brandToken = brandToken.id,
            ),
            bestImage = Image(
                url = "https://cdn.faire.com/test.jpg",
                width = 100,
                height = 100,
            ),
        )
    }

    private fun createBrand(brandToken: Token<BRAND>): LeanProductTile.Brand {
        return LeanProductTile.Brand(
            token = brandToken.id,
            name = "Test Brand",
        )
    }
}
