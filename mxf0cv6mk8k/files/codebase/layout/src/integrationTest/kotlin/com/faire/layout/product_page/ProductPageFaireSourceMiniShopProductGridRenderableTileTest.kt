package com.faire.layout.product_page

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.MembershipTestUtils
import com.faire.layout.OnClickEventNames.PDP_FAIRE_SOURCE_MINI_SHOP_PRODUCT_GRID
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.BrandFilter
import com.faire.proto.data.BrandFilterPurpose
import com.faire.proto.data.Component
import com.faire.proto.data.FindSimilarProductsMetadata
import com.faire.proto.data.FulfilledByFaireStatusType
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

private const val MAX_FAIRE_SOURCE_RESULTS = 36
private const val FAIRE_SOURCE_PRODUCT_COUNT = 3

/**
 * Covers [ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender] with
 * [ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929] on and off, on web and app.
 *
 * Beyond the tile swap, this asserts the two things the renderable path could silently regress on this
 * surface: the program labels the grid carries, which must survive adaptation unchanged, and the
 * suppressed Find Similar CTA, which `showFindSimilarCta = false` strips before adaptation.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class ProductPageFaireSourceMiniShopProductGridRenderableTileTest {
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
    private lateinit var membershipTestUtils: MembershipTestUtils

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var pageBrand: BrandEvent
    private lateinit var anchorProduct: ProductEvent
    private lateinit var faireSourceProducts: List<ProductEvent>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)

        retailerUser = retailerUserTesterFactory.create()
        membershipTestUtils.enrollInInsider(retailerUser.token, MembershipEligibility.NAM_V4_LOW)

        pageBrand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        anchorProduct = testSetupHelper.createProductForBrand(pageBrand.token)

        val faireSourceBrand = testSetupHelper.createBrand(
            fulfilledByFaireStatus = FulfilledByFaireStatusType.ENROLLED_WITH_BENEFITS_US,
        )
        faireSourceProducts = List(FAIRE_SOURCE_PRODUCT_COUNT) {
            testSetupHelper.createProductForBrand(faireSourceBrand.token)
        }
        stubFaireSourceRecommendations(pageBrand.token)

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `web grid swaps to renderable tiles with the same program labels when the evaluate experiment is on`() {
        val legacyTiles = actionScopedRequestInformationProvider.asWebBrowser { faireSourceGridOnProductPage() }
            .gridComponent!!.tiles
        assertLegacyTiles(legacyTiles)

        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)
        val renderableTiles = actionScopedRequestInformationProvider.asWebBrowser { faireSourceGridOnProductPage() }
            .gridComponent!!.tiles

        assertRenderableTiles(renderableTiles)
        val legacyLabels = legacyTiles.map { it.legacyProgramLabels() }
        assertThat(legacyLabels).allSatisfy { assertThat(it.hasAnyLabel()).isTrue() }
        assertThat(renderableTiles.map { it.renderableProgramLabels() }).isEqualTo(legacyLabels)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `app grid emits legacy tiles when the evaluate experiment is off`() {
        val tiles = actionScopedRequestInformationProvider.asRetailerMobileApp { faireSourceGridOnProductPage() }
            .gridComponent!!.tiles

        assertLegacyTiles(tiles)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `app grid emits renderable tiles when the evaluate experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)

        val tiles = actionScopedRequestInformationProvider.asRetailerMobileApp { faireSourceGridOnProductPage() }
            .gridComponent!!.tiles

        assertRenderableTiles(tiles)
    }

    private fun assertLegacyTiles(tiles: List<Tile>) {
        assertThat(tiles).hasSize(FAIRE_SOURCE_PRODUCT_COUNT)
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            assertThat(tile.legacyFindSimilar()).isNull()
        }
    }

    private fun assertRenderableTiles(tiles: List<Tile>) {
        assertThat(tiles).hasSize(FAIRE_SOURCE_PRODUCT_COUNT)
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.actions?.mediaOverlayBottomStart).isNull()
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

    private fun Tile.legacyFindSimilar(): FindSimilarProductsMetadata? =
        (productWithBrandInfoTile?.product ?: productTile?.product)?.findSimilarProductsMetadata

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

    private fun faireSourceGridOnProductPage(): Component {
        val components = retailerUser.getProductPageSDUIComponents(productToken = anchorProduct.token)
            .getComponents()
        return components.singleOrNull {
            it.loggingData?.componentName?.endsWith(PDP_FAIRE_SOURCE_MINI_SHOP_PRODUCT_GRID) == true
        } ?: error("No Faire Source grid in ${components.map { it.loggingData?.componentName }}")
    }

    private fun stubFaireSourceRecommendations(excludedBrandToken: Token<BRAND>) {
        searchServiceClient.setFaireSourceProductSearchResponseForRequest(
            request = SearchFaireSourceProductsRequest(
                retailerToken = retailerUser.token.id,
                surface = FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP,
                anchorProductTokens = listOf(anchorProduct.token.id),
                maxNumResults = MAX_FAIRE_SOURCE_RESULTS,
                brandFilter = BrandFilter(
                    brandToken = excludedBrandToken.id,
                    purpose = BrandFilterPurpose.BRAND_FILTER_EXCLUDE,
                ),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_PAGE_FAIRE_SOURCE_PRODUCT_GRID,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
            response = SearchFaireSourceProductsResponse(
                rpcProducts = faireSourceProducts.map { RpcProduct(token = it.token.id) },
            ),
        )
    }
}
