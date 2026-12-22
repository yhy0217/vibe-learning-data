package com.faire.layout.brand_page

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.CoreLayoutSetting.BRAND_PAGE_GRID_SDUI_ENABLED_260706
import com.faire.layout.LayoutBrandPageSettings.BRAND_PAGE_GRID_INFINITE_SCROLL_260827
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.BrandFilter
import com.faire.proto.data.BrandFilterPurpose
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.ALL_CAROUSELS
import com.faire.proto.data.Component
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchFaireSourceProductsRequest
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.data.SearchFaireSourceProductsResponse
import com.faire.proto.data.Tile
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.tiles.presentation.RenderableProductTileTagsSection.ProductTileTag
import com.faire.retailers.insider.MembershipEligibility
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val COMPONENT_NAME_SUFFIX = "_brand_page_faire_source_product_grid"
private const val MAX_FAIRE_SOURCE_RESULTS = 36
private const val CATALOG_SIZE = 6
private const val FEED_PAGE_SIZE = 4
private const val FEED_LAST_PAGE = 2
private const val REQUEST_ID = "brand-page-faire-source-request"

/**
 * Covers the three presentations [BrandPageFaireSourceMiniShopProductGridSduiRecommender.convert] can emit —
 * the feed carousel, the app expandable grid, and the web clip-truncated grid — with
 * [ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929] on and off, since each builder call carries its own
 * tile rendering spec.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class BrandPageFaireSourceMiniShopProductGridRenderableTileTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var brandPageFeedLayoutCompiler: BrandPageFeedLayoutCompiler

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var pageBrand: BrandEvent
    private lateinit var faireSourceProducts: List<ProductEvent>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)

        retailerUser = retailerUserTesterFactory.create()
        membershipTestUtils.enrollInInsider(retailerUser.token, MembershipEligibility.NAM_V4_LOW)
        pageBrand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        val catalog = List(CATALOG_SIZE) { testSetupHelper.createProductForBrand(pageBrand.token) }
        searchServiceClient.overrideProductsByBrand(
            brand = pageBrand.token,
            productTokens = catalog.map { it.token },
        )

        val faireSourceBrand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        faireSourceProducts = List(3) { testSetupHelper.createProductForBrand(faireSourceBrand.token) }
        stubFaireSourceRecommendations(pageBrand.token)

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `web grid swaps to renderable tiles with the same program labels when the evaluate experiment is on`() {
        val legacyTiles = actionScopedRequestInformationProvider.asWebBrowser { faireSourceGridOnBrandPage() }
            .gridComponent!!.tiles
        assertThat(legacyTiles).isNotEmpty()
        assertThat(legacyTiles).allSatisfy { assertThat(it.renderableProductTile).isNull() }

        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)
        val renderableTiles = actionScopedRequestInformationProvider.asWebBrowser { faireSourceGridOnBrandPage() }
            .gridComponent!!.tiles

        assertRenderableTiles(renderableTiles)
        val legacyLabels = legacyTiles.map { it.legacyProgramLabels() }
        assertThat(legacyLabels).allSatisfy { assertThat(it.hasAnyLabel()).isTrue() }
        assertThat(renderableTiles.map { it.renderableProgramLabels() }).isEqualTo(legacyLabels)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `app expandable grid emits legacy tiles when the evaluate experiment is off`() {
        val grid = actionScopedRequestInformationProvider.asRetailerMobileApp { faireSourceGridOnBrandPage() }

        assertThat(grid.gridComponent!!.truncationBehaviour?.expand).isNotNull()
        assertThat(grid.gridComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `app expandable grid emits renderable tiles when the evaluate experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)

        val grid = actionScopedRequestInformationProvider.asRetailerMobileApp { faireSourceGridOnBrandPage() }

        assertThat(grid.gridComponent!!.truncationBehaviour?.expand).isNotNull()
        assertRenderableTiles(grid.gridComponent!!.tiles)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `feed carousel emits legacy tiles when the evaluate experiment is off`() {
        val carousel = faireSourceCarouselOnFeedPage()

        assertThat(carousel.carouselComponent!!.tiles).isNotEmpty()
        assertThat(carousel.carouselComponent!!.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `feed carousel emits renderable tiles when the evaluate experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)

        val carousel = faireSourceCarouselOnFeedPage()

        assertRenderableTiles(carousel.carouselComponent!!.tiles)
    }

    private fun assertRenderableTiles(tiles: List<Tile>) {
        assertThat(tiles).isNotEmpty()
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
        }
        assertThat(tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyInAnyOrderElementsOf(faireSourceProducts.map { it.token.id })
    }

    private data class ProgramLabels(
        val tags: List<ProductTileTag>,
        val faireSourceLabel: InformationMessage?,
        val insiderLabel: InsiderLabel?,
    ) {
        fun hasAnyLabel(): Boolean = tags.isNotEmpty() || faireSourceLabel != null || insiderLabel != null
    }

    private fun Tile.legacyProgramLabels(): ProgramLabels {
        val product = productWithBrandInfoTile?.product ?: productTile?.product
        val brand = productWithBrandInfoTile?.brand ?: productTile?.brandInfo
        return ProgramLabels(
            tags = product?.tags.orEmpty(),
            faireSourceLabel = brand?.faireSourceLabel,
            insiderLabel = brand?.insiderLabel,
        )
    }

    private fun Tile.renderableProgramLabels(): ProgramLabels {
        val tags = renderableProductTile?.tags
        return ProgramLabels(
            tags = tags?.tags.orEmpty(),
            faireSourceLabel = tags?.legacyProgramLabels?.faireSourceLabel,
            insiderLabel = tags?.legacyProgramLabels?.insiderLabel,
        )
    }

    private fun faireSourceGridOnBrandPage(): Component {
        val components = retailerUser.getBrandPageSDUIComponents(
            brandToken = pageBrand.token,
            carouselsToReturn = ALL_CAROUSELS,
        ).getComponents()
        return components.singleOrNull { it.loggingData?.componentName?.endsWith(COMPONENT_NAME_SUFFIX) == true }
            ?: error("No Faire Source grid in ${components.map { it.loggingData?.componentName }}")
    }

    private fun faireSourceCarouselOnFeedPage(): Component {
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_SDUI_ENABLED_260706, true)
        settingsMutator.writeSingleValue(BRAND_PAGE_GRID_INFINITE_SCROLL_260827, true)
        val response = retailerUser.inSession {
            brandPageFeedLayoutCompiler.getBrandPageFilteredComponents(
                request = GetBrandPageSDUIFilteredComponentsRequest(brandToken = pageBrand.token.id),
                pageNumber = FEED_LAST_PAGE,
                pageSize = FEED_PAGE_SIZE,
                requestId = REQUEST_ID,
            )
        }
        return response.layoutComponents!!.components
            .single { it.loggingData?.componentName?.endsWith(COMPONENT_NAME_SUFFIX) == true }
    }

    private fun stubFaireSourceRecommendations(excludedBrandToken: Token<BRAND>) {
        searchServiceClient.setFaireSourceProductSearchResponseForRequest(
            request = SearchFaireSourceProductsRequest(
                retailerToken = retailerUser.token.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_BRAND_PAGE_MINI_SHOP,
                maxNumResults = MAX_FAIRE_SOURCE_RESULTS,
                brandFilter = BrandFilter(
                    brandToken = excludedBrandToken.id,
                    purpose = BrandFilterPurpose.BRAND_FILTER_EXCLUDE,
                ),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_FAIRE_SOURCE_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
            response = SearchFaireSourceProductsResponse(
                rpcProducts = faireSourceProducts.map { RpcProduct(token = it.token.id) },
            ),
        )
    }
}
