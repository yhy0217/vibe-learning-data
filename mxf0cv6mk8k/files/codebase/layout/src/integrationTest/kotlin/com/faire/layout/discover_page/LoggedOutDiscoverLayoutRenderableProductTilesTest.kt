package com.faire.layout.discover_page

import com.faire.brand.reviews.BrandReviewSummaryEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.layout.OnClickEventNames
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.DiscoverPageLayoutResponse
import com.faire.proto.data.LayoutElement
import com.faire.proto.settings.ThreeVariantXP
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.search.TestSearchServiceClient
import com.faire.search.filters.SearchFilterKeys.BRAND_KEY_PREFIX
import com.faire.seo.support.CoreSeoSettings.DISCOVER_PAGE_TOP_REVIEWED_BRAND_052526
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val QUERY = "candle"
private const val BRAND_PRODUCT_COUNT = 3
private const val TOP_REVIEWED_QUERY = "lamp"
private const val TOP_REVIEWED_PRODUCT_COUNT = 3

@MiskTest(startService = true)
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutDiscoverLayoutRenderableProductTilesTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brandToken: Token<BRAND>
    private lateinit var featuredProduct: ProductEvent
    private lateinit var brandProductTokens: List<String>

    @BeforeEach
    fun setUp() {
        settingAssignmentRecorder.reset()
        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        val brand = testSetupHelper.createBrand()
        brandToken = brand.token
        val brandProducts = List(BRAND_PRODUCT_COUNT) { testSetupHelper.createProductForBrand(brandToken = brandToken) }
        featuredProduct = testSetupHelper.createProductForBrand(brandToken = brandToken)
        brandProductTokens = brandProducts.map { it.token.id }

        searchServiceClient.overrideProductsForQuery(
            query = QUERY,
            filterKeys = listOf(),
            productTokens = listOf(),
            suggestedBrandToken = brandToken,
            brandSearchProducts = brandProducts.map { product ->
                TestSearchServiceClient.TestQueryProduct(
                    token = product.token,
                    impressionId = impressionsRecorder.generateImpressionId(),
                )
            },
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `logged-out visitor in treatment gets renderable tiles in place of lean tiles and is recorded`() {
        writeExperimentConfiguration()

        val response = getAnonymousDiscoverPage(includeRenderableProductTiles = true)

        with(response.brandQueryGrid()) {
            val tiles = renderableItemTiles()
            assertThat(tiles.map { it.metadata!!.productToken }).containsExactlyInAnyOrderElementsOf(brandProductTokens)
            assertThat(tiles.map { it.brandInfo?.brandToken }).containsOnly(brandToken.id)
            assertThat(brandsByToken).containsKey(brandToken.id)
        }
        with(response.featuredCarousel()) {
            val tiles = renderableItemTiles()
            assertThat(tiles.map { it.metadata!!.productToken }).startsWith(featuredProduct.token.id)
            assertThat(tiles.first().brandInfo?.brandToken).isEqualTo(brandToken.id)
        }
        settingAssignmentRecorder.assertAssignments(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `logged-out visitor in treatment gets renderable tiles on the top-reviewed-brand grid`() {
        writeExperimentConfiguration()
        settingsMutator.writeSingleValue(DISCOVER_PAGE_TOP_REVIEWED_BRAND_052526, ThreeVariantXP.Bucket.VARIANT_2)
        val topBrand = testSetupHelper.createBrand()
        eventBus.simulatePublish(
            BrandReviewSummaryEvent(brandToken = topBrand.token, overallRating = 4.8f, totalReviews = 50, version = 0),
        )
        val products = List(TOP_REVIEWED_PRODUCT_COUNT) {
            testSetupHelper.createProductForBrand(brandToken = topBrand.token)
        }
        for (filterKeys in listOf(listOf(), listOf(BRAND_KEY_PREFIX + topBrand.token.id))) {
            searchServiceClient.overrideProductsForQuery(
                query = TOP_REVIEWED_QUERY,
                filterKeys = filterKeys,
                productTokens = products.map { it.token },
                productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
            )
        }

        val response = anonymousUserTesterFactory.create().getDiscoverPage(
            DiscoverPageLayoutRequest(query = TOP_REVIEWED_QUERY, includeRenderableProductTiles = true),
        )

        with(response.topReviewedBrandGrid()) {
            val tiles = renderableItemTiles()
            assertThat(tiles.map { it.metadata!!.productToken })
                .containsExactlyInAnyOrderElementsOf(products.map { it.token.id })
            assertThat(tiles.map { it.brandInfo?.brandToken }).containsOnly(topBrand.token.id)
            assertThat(brandsByToken).containsKey(topBrand.token.id)
        }
        settingAssignmentRecorder.assertAssignments(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `logged-out visitor in control gets only legacy tiles`() {
        settingsMutator.writeSingleValue(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201, false)

        val response = getAnonymousDiscoverPage(includeRenderableProductTiles = true)

        assertThat(response.brandQueryGrid().layoutElementData).hasSize(BRAND_PRODUCT_COUNT)
        assertLegacyTilesOnly(response)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `callers that do not ask for renderable tiles get only legacy tiles and are not assigned`() {
        writeExperimentConfiguration()

        val response = getAnonymousDiscoverPage(includeRenderableProductTiles = null)

        assertThat(response.brandQueryGrid().layoutElementData).hasSize(BRAND_PRODUCT_COUNT)
        assertLegacyTilesOnly(response)
        settingAssignmentRecorder.assertNoAssignments(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `signed-in retailer gets only legacy tiles and is not assigned`() {
        writeExperimentConfiguration()

        val response = retailerUserTesterFactory.create().getDiscoverPage(
            DiscoverPageLayoutRequest(
                query = QUERY,
                featuredProductToken = featuredProduct.token.id,
                includeRenderableProductTiles = true,
            ),
        )

        assertLegacyTilesOnly(response)
        settingAssignmentRecorder.assertNoAssignments(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201)
    }

    private fun getAnonymousDiscoverPage(includeRenderableProductTiles: Boolean?): DiscoverPageLayoutResponse {
        return anonymousUserTesterFactory.create().getDiscoverPage(
            DiscoverPageLayoutRequest(
                query = QUERY,
                featuredProductToken = featuredProduct.token.id,
                includeRenderableProductTiles = includeRenderableProductTiles,
            ),
        )
    }

    private fun writeExperimentConfiguration() {
        settingsMutator.writeConfiguration(RENDERABLE_PRODUCT_TILE_ON_LOGGED_OUT_DISCOVER_XP_261201) {
            experiment {
                traffic = ONE_HUNDRED_PERCENT
                control(name = "control") {
                    value = false
                    ratio = percent(0)
                }
                treatment(name = "treatment") {
                    value = true
                    ratio = percent(100)
                }
            }
        }
    }

    private fun assertLegacyTilesOnly(response: DiscoverPageLayoutResponse) {
        assertThat(response.featuredCarousel().layoutElementData)
            .isNotEmpty()
            .allSatisfy { assertThat(it.leanProductWithBrandTile).isNotNull() }
        assertThat(response.layoutElements.flatMap { it.layoutElementData })
            .allSatisfy { assertThat(it.renderableProductTile).isNull() }
    }

    private fun LayoutElement.renderableItemTiles(): List<RenderableProductTile> {
        assertThat(layoutElementData).isNotEmpty().allSatisfy { assertThat(it.renderableProductTile).isNotNull() }
        return layoutElementData.mapNotNull { it.renderableProductTile }
    }

    private fun DiscoverPageLayoutResponse.brandQueryGrid(): LayoutElement {
        return layoutElements.single { element ->
            element.type == LayoutElement.Type.PRODUCT_TILE_GRID &&
                element.onClickEventName == OnClickEventNames.DISCOVER_PAGE_BRAND_CAROUSEL
        }
    }

    private fun DiscoverPageLayoutResponse.topReviewedBrandGrid(): LayoutElement {
        return layoutElements.single { element ->
            element.type == LayoutElement.Type.PRODUCT_TILE_GRID &&
                element.onClickEventName == OnClickEventNames.DISCOVER_PAGE_TOP_REVIEWED_BRAND_CAROUSEL
        }
    }

    private fun DiscoverPageLayoutResponse.featuredCarousel(): LayoutElement {
        return layoutElements.single { it.type == LayoutElement.Type.PRODUCT_TILE_CAROUSEL }
    }
}
