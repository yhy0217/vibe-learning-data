package com.faire.layout.product_page

import com.faire.brand.createShopPreferences
import com.faire.catalogs.products.ProductEvent
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.events.ImpressionTester
import com.faire.layout.OnClickEventNames.MINI_BRAND_BESTSELLERS_CAROUSEL
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Tile
import com.faire.proto.logging.ProductContainerVariant.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_BESTSELLERS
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
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val BESTSELLERS_CANDIDATE_SET_ID = "bestsellers-candidates"

/**
 * Integration coverage for [ProductPageMiniShopBrandBestsellersSduiProducerRecommender] for a new-to-brand
 * retailer, exercising the full product-page SDUI pipeline (gate + online recommender + carousel builder).
 * Sibling coverage for the collection carousel lives in
 * [ProductPageMiniShopCollectionCarouselSduiProducerRecommenderIntegrationTest], which turns the bestsellers gate off.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageMiniShopBrandBestsellersSduiProducerRecommenderIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var impressionTester: ImpressionTester

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var sourceProduct: ProductEvent

    @BeforeEach
    fun setup() {
        // A freshly-created retailer has no order history with any brand, so it's new-to-brand by construction.
        retailerUser = retailerUserTesterFactory.create()

        val brand = testSetupHelper.createBrand()
        sourceProduct = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            taxonomyType = "Coffee Pods",
        )

        // A full row of 6 tiles clears both the standard and PDP-redesign minimums.
        val bestsellerProducts = List(6) {
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                taxonomyType = "Coffee Pods",
            )
        }
        searchServiceClient.overrideBestSellerProductsByBrand(
            brand = brand.token,
            productTokens = bestsellerProducts.map { it.token },
            retailer = retailerUser.token,
        )

        serviceEventFixture.createShopPreferences(
            brandToken = brand.token,
            hidePreorderableProducts = false,
        )

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @ParameterizedTest(name = "ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929 = {0}")
    @ValueSource(booleans = [false, true])
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `new-to-brand PDP bestsellers keep impression IDs and search attribution with renderable evaluate tiles on or off`(
        renderable: Boolean,
    ) {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, renderable)
        searchServiceClient.overrideBrandProductsPostSlottingCandidateSetId(BESTSELLERS_CANDIDATE_SET_ID)
        impressionTester.clear()

        val carousel = actionScopedRequestInformationProvider.asMobileClient { bestsellersCarousel() }

        assertThat(carousel.tiles).hasSize(6)
        carousel.assertMiniShopImpressions(
            impressionTester = impressionTester,
            expectedVariant = PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_BESTSELLERS,
            expectedCandidateSetId = BESTSELLERS_CANDIDATE_SET_ID,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mini shop brand bestsellers carousel swaps to brand-info-free renderable tiles when the evaluate experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)
        val legacyCarousel = actionScopedRequestInformationProvider.asMobileClient { bestsellersCarousel() }

        assertThat(legacyCarousel.tiles).isNotEmpty()
        assertThat(legacyCarousel.tiles).allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNull()
            with(tile.productTile!!) {
                assertThat(variant).isEqualTo(Tile.ProductTileVariant.EVALUATE_TILE)
                assertThat(brandInfo).isNull()
            }
        }

        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)
        val renderableCarousel = actionScopedRequestInformationProvider.asMobileClient { bestsellersCarousel() }

        assertThat(renderableCarousel.tiles).hasSameSizeAs(legacyCarousel.tiles)
        assertThat(renderableCarousel.tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo).isNull()
        }
        assertThat(renderableCarousel.style).isEqualTo(legacyCarousel.style)
    }

    private fun bestsellersCarousel(): CarouselComponent {
        val components = retailerUser.getProductPageSDUIComponents(productToken = sourceProduct.token).getComponents()
        return components
            .singleOrNull { it.loggingData?.componentName == MINI_BRAND_BESTSELLERS_CAROUSEL }
            ?.carouselComponent
            ?: error("No bestsellers carousel in ${components.map { it.loggingData?.componentName }}")
    }
}
