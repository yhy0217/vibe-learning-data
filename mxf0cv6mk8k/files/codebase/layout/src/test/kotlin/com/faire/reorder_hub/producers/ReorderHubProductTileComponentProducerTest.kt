package com.faire.reorder_hub.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.RequestInformation
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.product_tiles.presentation.LoggedInRenderableProductTileAdaptorTestFactory
import com.faire.layout.product_tiles.presentation.RenderableProductTileAdaptorResolver
import com.faire.layout.products.FindSimilarEducationEnricher
import com.faire.layout.products.FindSimilarTilePostProcessor
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.fromLeanProductTileBrandForProductTile
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.BrandTile
import com.faire.proto.data.Component
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.LeanProductTile.Brand
import com.faire.proto.data.LeanProductTile.ContainerStyle
import com.faire.proto.data.LeanProductTile.LeanProduct
import com.faire.proto.data.Tile
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.tiles.presentation.RenderableProductTileLayout.ContentLayout
import com.faire.scope.LegacyRenderingConfig
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private const val FAKE_PRODUCT_PAGE_LINK = "fake-pdp-link"

@TagProductArea(ProductArea.REORDER_HUB)
internal class ReorderHubProductTileComponentProducerTest {
    private val sduiNavigationLinkResolverStub = mockk<SDUINavigationLinkResolver>()

    private val urlFactoryBuilderProviderStub = mockk<UrlFactory.Builder.Provider>()
    private val urlFactoryBuilderStub = mockk<UrlFactory.Builder>()
    private val urlFactoryStub = mockk<UrlFactory>()

    private val requestInformationProviderStub = mockk<ActionScopedOptional<RequestInformation>>()
    private val requestInformationStub = mockk<RequestInformation>()
    private val findSimilarTilePostProcessorStub = mockk<FindSimilarTilePostProcessor>(relaxed = true)
    private val productTileContainerStyleApplierStub = mockk<ProductTileContainerStyleApplier>()
    private val renderableTileAdaptorResolverStub = mockk<RenderableProductTileAdaptorResolver>()

    private val retailerSessionData = FakeRetailerSessionData(retailerToken = Token.generate<RETAILER>())
    private val brand = Brand(token = Token.generate<BRAND>().id)

    private lateinit var producer: ReorderHubProductTileComponentsProducer

    @BeforeEach
    fun setup() {
        every { requestInformationProviderStub.getIfInScope() } returns requestInformationStub
        every { findSimilarTilePostProcessorStub.applyToSduiTiles(any(), any(), any(), any()) } answers { firstArg() }
        every { productTileContainerStyleApplierStub.gridContainerStyle() } returns ContainerStyle.DEFAULT
        every {
            renderableTileAdaptorResolverStub.getRetailerSettingRenderableTileAdaptorOrNull(any(), any())
        } returns null

        val fakeProductPageUrl = HttpUrl.Builder()
            .scheme("https")
            .host("faire.com")
            .addPathSegment("product-page")
            .build()
        every { urlFactoryBuilderProviderStub.get() } returns urlFactoryBuilderStub
        every { urlFactoryBuilderStub.build(viewOnTheWeb = true) } returns urlFactoryStub
        every { urlFactoryStub.productPage(any()) } returns fakeProductPageUrl
        every { urlFactoryStub.productPage(any(), any(), any()) } returns fakeProductPageUrl

        every { sduiNavigationLinkResolverStub.resolveLink(fakeProductPageUrl) } returns FAKE_PRODUCT_PAGE_LINK

        producer = ReorderHubProductTileComponentsProducer(
            sduiNavigationLinkResolver = sduiNavigationLinkResolverStub,
            urlFactoryBuilderProvider = urlFactoryBuilderProviderStub,
            requestInformationProvider = requestInformationProviderStub,
            findSimilarTilePostProcessor = findSimilarTilePostProcessorStub,
            productTileContainerStyleApplier = productTileContainerStyleApplierStub,
            renderableTileAdaptorResolver = renderableTileAdaptorResolverStub,
        )
    }

    @Test
    fun `can create product tile components`() {
        every { requestInformationStub.isMobileApp } returns false

        val productTilesWithBrands = buildLeanProductTilesWithBrands(1)
        val productTileComponent = produce(productTilesWithBrands).single()
        with(productTileComponent.loggingData!!) {
            assertThat(componentType).isEqualTo("TILE_WRAPPER_COMPONENT")
            assertThat(componentContainerDefinition!!.productContainerDefinition!!.productSurfaceContainer)
                .isEqualTo(ProductSurfaceContainer.REORDER_HUB_PRODUCT_GRID)
            assertThat(componentContainerDefinition!!.productContainerDefinition!!.productContainerVariant)
                .isEqualTo(ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY)
        }

        with(productTileComponent.tileWrapperComponent!!.tile!!.productWithBrandInfoTile!!) {
            assertThat(product).isEqualTo(
                productTilesWithBrands.products.values.single().single().copy(containerStyle = ContainerStyle.DEFAULT),
            )
            assertThat(brand).isEqualTo(
                BrandTile.fromLeanProductTileBrandForProductTile(productTilesWithBrands.brands.values.single()),
            )
        }

        assertThat(productTileComponent.tileWrapperComponent!!.tile!!.onClick).isEmpty()
        with(productTileComponent.tileWrapperComponent!!.tile!!.loggingData!!) {
            assertThat(instanceIdentifier).isEqualTo(
                productTilesWithBrands.products.values.single().single().product!!.token,
            )
            assertThat(tilePosition).isEqualTo(0)
        }
    }

    @ParameterizedTest
    @EnumSource(value = ContainerStyle::class, names = ["DEFAULT", "IMMERSIVE"])
    fun `mobile tile uses the grid container style`(gridContainerStyle: ContainerStyle) {
        every { requestInformationStub.isMobileApp } returns true
        every { productTileContainerStyleApplierStub.gridContainerStyle() } returns gridContainerStyle

        val productTileComponent = produce(buildLeanProductTilesWithBrands(1)).single()

        assertThat(productTileComponent.tileWrapperComponent!!.tile!!.productTile!!.product!!.containerStyle)
            .isEqualTo(gridContainerStyle)
    }

    @Test
    fun `mobile tile has navigate action on click`() {
        every { requestInformationStub.isMobileApp } returns true

        val productTileComponent = produce(buildLeanProductTilesWithBrands(1)).single()

        assertThat(productTileComponent.tileWrapperComponent!!.tile!!.onClick.single().navigate!!.link!!)
            .isEqualTo(FAKE_PRODUCT_PAGE_LINK)
    }

    @Test
    fun `the first five tiles are required for interactivity on web`() {
        every { requestInformationStub.isMobileApp } returns false

        val productTileComponents = produce(buildLeanProductTilesWithBrands(7))

        assertThat(productTileComponents.take(5)).allMatch { it.isRequiredForInteractivity == true }
        assertThat(productTileComponents.takeLast(2)).allMatch { it.isRequiredForInteractivity == false }
    }

    @Test
    fun `the first two tiles are required for interactivity on mobile`() {
        every { requestInformationStub.isMobileApp } returns true

        val productTileComponents = produce(buildLeanProductTilesWithBrands(7))

        assertThat(productTileComponents.take(2)).allMatch { it.isRequiredForInteractivity == true }
        assertThat(productTileComponents.takeLast(5)).allMatch { it.isRequiredForInteractivity == false }
    }

    @Test
    fun `per-tile settingsToAssignOnView are propagated to Tile onView`() {
        every { requestInformationStub.isMobileApp } returns false

        val components = produce(
            buildLeanProductTilesWithBrands(
                listOf(
                    leanProductTile(settingsToAssignOnView = listOf("SETTING_X")),
                    leanProductTile(),
                ),
            ),
        )

        val tile0Settings = components[0].tileWrapperComponent!!.tile!!.onView.mapNotNull { it.assignSetting?.settingName }
        assertThat(tile0Settings).contains("SETTING_X")

        val tile1Settings = components[1].tileWrapperComponent!!.tile!!.onView.mapNotNull { it.assignSetting?.settingName }
        assertThat(tile1Settings).isEmpty()
    }

    @Test
    fun `legacy tiles are served when the rest of sdui experiment is off`() {
        every { requestInformationStub.isMobileApp } returns false

        val tile = produce(buildLeanProductTilesWithBrands(1)).single().tileWrapperComponent!!.tile!!

        assertThat(tile.productWithBrandInfoTile).isNotNull()
        assertThat(tile.renderableProductTile).isNull()
    }

    @Test
    fun `renderable tiles replace the legacy arms when the rest of sdui experiment is on`() {
        every { requestInformationStub.isMobileApp } returns false
        enableRenderableTiles()

        val productTilesWithBrands = buildLeanProductTilesWithBrands(3)
        val tiles = produce(productTilesWithBrands).map { it.tileWrapperComponent!!.tile!! }

        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
        }
        assertThat(tiles.map { it.renderableProductTile?.metadata?.productToken })
            .containsExactlyElementsOf(productTilesWithBrands.leanProductTiles().map { it.product?.token })
    }

    @Test
    fun `find similar education survives the renderable swap`() {
        every { requestInformationStub.isMobileApp } returns true
        educateFirstEligibleTile()
        enableRenderableTiles()

        val tiles = produce(
            buildLeanProductTilesWithBrands(
                listOf(
                    leanProductTile(),
                    leanProductTile(findSimilarProductsMetadata = FindSimilarProductsMetadata()),
                    leanProductTile(findSimilarProductsMetadata = FindSimilarProductsMetadata()),
                ),
            ),
        ).map { it.tileWrapperComponent!!.tile!! }

        assertThat(tiles.map { it.renderableProductTile?.actions?.mediaOverlayBottomStart?.findSimilar?.showEducation })
            .containsExactly(null, true, null)
        val seenMilestoneOnView = FindSimilarEducationEnricher.recordEducationSeenMilestoneOnViewAction(isMobileApp = true)
        assertThat(tiles[0].onView).doesNotContain(seenMilestoneOnView)
        assertThat(tiles[1].onView).contains(seenMilestoneOnView)
        assertThat(tiles[2].onView).doesNotContain(seenMilestoneOnView)
    }

    @Test
    fun `immersive legacy tiles render with the immersive layout on mobile`() {
        every { requestInformationStub.isMobileApp } returns true
        every { productTileContainerStyleApplierStub.gridContainerStyle() } returns ContainerStyle.IMMERSIVE
        enableRenderableTiles()

        val tile = produce(buildLeanProductTilesWithBrands(1)).single().tileWrapperComponent!!.tile!!

        assertThat(tile.renderableProductTile?.layout?.contentLayout).isEqualTo(ContentLayout.IMMERSIVE_VERTICAL)
    }

    @Test
    fun `default legacy tiles render with the vertical layout on web`() {
        every { requestInformationStub.isMobileApp } returns false
        enableRenderableTiles()

        val tile = produce(buildLeanProductTilesWithBrands(1)).single().tileWrapperComponent!!.tile!!

        assertThat(tile.renderableProductTile?.layout?.contentLayout).isEqualTo(ContentLayout.VERTICAL)
    }

    @Test
    fun `web grid keeps the same impressions and container actions with the experiment on and off`() {
        assertExperimentArmsMatch(isMobileApp = false)
    }

    @Test
    fun `app grid keeps the same impressions and container actions with the experiment on and off`() {
        assertExperimentArmsMatch(isMobileApp = true)
    }

    private fun assertExperimentArmsMatch(isMobileApp: Boolean) {
        every { requestInformationStub.isMobileApp } returns isMobileApp
        educateFirstEligibleTile()
        val productTilesWithBrands = buildLeanProductTilesWithBrands(
            listOf(
                leanProductTile(
                    settingsToAssignOnView = listOf("SETTING_X"),
                    settingsToAssignOnClick = listOf("SETTING_Y"),
                ),
                leanProductTile(findSimilarProductsMetadata = FindSimilarProductsMetadata()),
                leanProductTile(settingsToAssignOnView = listOf("SETTING_X", "SETTING_Z")),
            ),
        )

        val controlComponents = produce(productTilesWithBrands)
        enableRenderableTiles()
        val treatmentComponents = produce(productTilesWithBrands)

        val controlTiles = controlComponents.map { it.tileWrapperComponent!!.tile!! }
        val treatmentTiles = treatmentComponents.map { it.tileWrapperComponent!!.tile!! }
        assertThat(controlTiles).allSatisfy { assertThat(it.renderableProductTile).isNull() }
        assertThat(treatmentTiles).allSatisfy { assertThat(it.renderableProductTile).isNotNull() }

        assertThat(treatmentTiles.map { it.loggingData }).isEqualTo(controlTiles.map { it.loggingData })
        assertThat(treatmentTiles.map { it.renderableProductTile?.metadata?.loggingMetadata?.impressionId })
            .containsExactlyElementsOf(productTilesWithBrands.leanProductTiles().map { it.product?.impressionId })
        assertThat(treatmentTiles.map { it.onView }).isEqualTo(controlTiles.map { it.onView })
        assertThat(treatmentTiles.map { it.onClick }).isEqualTo(controlTiles.map { it.onClick })

        assertThat(treatmentComponents.map { it.loggingData }).isEqualTo(controlComponents.map { it.loggingData })
        assertThat(treatmentComponents.map { it.onView }).isEqualTo(controlComponents.map { it.onView })
        assertThat(treatmentComponents.map { it.isRequiredForInteractivity })
            .isEqualTo(controlComponents.map { it.isRequiredForInteractivity })
    }

    private fun produce(leanProductTilesWithBrands: LeanProductTilesWithBrands): List<Component> {
        return producer.produce(
            requestId = "requestId",
            leanProductTilesWithBrands = leanProductTilesWithBrands,
            sessionData = retailerSessionData,
        )
    }

    private fun enableRenderableTiles() {
        every {
            renderableTileAdaptorResolverStub.getRetailerSettingRenderableTileAdaptorOrNull(
                retailerSessionData,
                ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014,
            )
        } returns LoggedInRenderableProductTileAdaptorTestFactory.withoutSession()
    }

    private fun educateFirstEligibleTile() {
        every { findSimilarTilePostProcessorStub.applyToSduiTiles(any(), any(), any(), any()) } answers {
            FindSimilarEducationEnricher.applyToSduiTiles(
                tiles = firstArg<List<Tile>>(),
                isFirstPage = secondArg<Boolean>(),
                educationSeenCount = 0,
                isDismissed = false,
                isMobileApp = thirdArg<Boolean>(),
            )
        }
    }

    private fun leanProductTile(
        settingsToAssignOnView: List<String> = listOf(),
        settingsToAssignOnClick: List<String> = listOf(),
        findSimilarProductsMetadata: FindSimilarProductsMetadata? = null,
    ): LeanProductTile {
        return LeanProductTile(
            product = LeanProduct(
                token = Token.generate<PRODUCT>().id,
                brandToken = brand.token,
                impressionId = Token.generate<PRODUCT>().id,
            ),
            settingsToAssignOnView = settingsToAssignOnView,
            settingsToAssignOnClick = settingsToAssignOnClick,
            findSimilarProductsMetadata = findSimilarProductsMetadata,
        )
    }

    private fun buildLeanProductTilesWithBrands(numProducts: Int): LeanProductTilesWithBrands {
        return buildLeanProductTilesWithBrands(List(numProducts) { leanProductTile() })
    }

    private fun buildLeanProductTilesWithBrands(productTiles: List<LeanProductTile>): LeanProductTilesWithBrands {
        return LeanProductTilesWithBrands(
            products = mapOf(LegacyRenderingConfig.DISCOVER_PREVIOUS_ORDERED_FOCUS to productTiles),
            brands = mapOf(brand.token!! to brand),
        )
    }

    private fun LeanProductTilesWithBrands.leanProductTiles(): List<LeanProductTile> {
        return products[LegacyRenderingConfig.DISCOVER_PREVIOUS_ORDERED_FOCUS].orEmpty()
    }
}
