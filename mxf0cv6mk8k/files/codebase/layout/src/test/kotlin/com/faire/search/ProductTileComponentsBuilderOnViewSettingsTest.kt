package com.faire.search

import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptor
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.retailers.RetailerMilestoneDataLoader
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.tiles.ProductTileComponentsBuilder
import com.faire.product_tiles.ProductTileSetting.PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915
import com.faire.proto.data.Component
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LeanProductTile.LeanProduct
import com.faire.proto.data.Tile.ProductTileVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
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
internal class ProductTileComponentsBuilderOnViewSettingsTest {
    private val brandToken = "br_test123".toToken<BRAND>()
    private val brand = LeanProductTile.Brand(token = brandToken.id, name = "Test Brand")
    private val urlFactory = mockk<UrlFactory>()
    private val requestInformationProvider = mockk<ActionScopedOptional<RequestInformation>>(relaxed = true)
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val retailerSessionData = mockk<RetailerSessionData>(relaxed = true)
    private val findSimilarTilePostProcessor = mockk<FindSimilarTilePostProcessor>(relaxed = true) {
        every { applyToSduiTiles(any(), any(), any(), any()) } answers { firstArg() }
    }

    private val builder = ProductTileComponentsBuilder(
        sduiNavigationLinkResolver = mockk<SDUINavigationLinkResolver>(relaxed = true),
        requestInformationProvider = requestInformationProvider,
        env = mockk<Env>(relaxed = true),
        sessionDataProvider = sessionDataProvider,
        retailerMilestoneDataLoader = mockk<RetailerMilestoneDataLoader>(relaxed = true),
        findSimilarTilePostProcessor = findSimilarTilePostProcessor,
    )

    @BeforeEach
    fun setUp() {
        mockkObject(ComponentContainerDefinitionConverter)
        every { ComponentContainerDefinitionConverter.getComponentContainerDefinition(any()) } returns null
        every { urlFactory.productPage(any(), any()) } returns "https://faire.com/product/test".toHttpUrl()
        every { requestInformationProvider.getIfInScope() } returns null
        every { sessionDataProvider.get() } returns retailerSessionData
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `renderable discovery tiles assign discovery tile settings on view through the adaptor`() {
        val renderableAdaptor = mockk<LoggedInRenderableProductTileAdaptor> {
            every { adapt(any(), any()) } returns RenderableProductTile(
                metadata = RenderableProductTileMetadata(
                    settingsToAssignOnView = listOf(PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915.name),
                ),
            )
        }

        val components = buildComponents(
            leanProductTiles = listOf(productTile("p_product1")),
            variant = ProductTileVariant.DISCOVERY_TILE,
            tileRendering = ProductTileRenderingSpec(renderableTileAdaptor = renderableAdaptor),
        )

        assertThat(components.single().tileWrapperComponent!!.tile!!.onView.mapNotNull { it.assignSetting?.settingName })
            .containsOnlyOnce(PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915.name)
    }

    private fun buildComponents(
        leanProductTiles: List<LeanProductTile>,
        variant: ProductTileVariant,
        tileRendering: ProductTileRenderingSpec = ProductTileRenderingSpec(renderableTileAdaptor = null),
    ): List<Component> {
        return builder.buildProductTileComponents(
            tileRendering = tileRendering,
            leanProductTiles = leanProductTiles,
            brandsByToken = mapOf(brandToken to brand),
            numTilesRequiredForInteractivity = 0,
            settingsToAssignOnFirstProductView = setOf(),
            requestId = "req",
            urlFactory = urlFactory,
            container = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
            startIndex = 0,
            isFirstPage = true,
            isImageCarouselEnabled = false,
            variant = variant,
            productBatchViewEventName = "search-product_batch-view",
        )
    }

    private fun productTile(productToken: String): LeanProductTile {
        return LeanProductTile(
            product = LeanProduct(
                token = productToken,
                name = "Test Product",
                brandToken = brandToken.id,
            ),
            bestImage = Image(url = "https://cdn.faire.com/test.jpg", width = 100, height = 100),
        )
    }
}
