package com.faire.layout.product_page

import com.faire.brand.createShopPreferences
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.data.provider.DataProviderTester
import com.faire.layout.LayoutServiceSetting.PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED
import com.faire.layout.LayoutServiceSetting.PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629
import com.faire.layout.LayoutSetting.MFB_SEARCH_MIGRATION_260707
import com.faire.layout.OnClickEventNames.MINI_BRAND_COLLECTION
import com.faire.layout.OnClickEventNames.PDP_MORE_FROM_MAKER
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.ProductBasedCollectionState.PUBLISHED
import com.faire.proto.data.ProductBasedCollectionType.COLLECTION
import com.faire.proto.data.Tile
import com.faire.recommendations.data_providers.SwingSameBrandRecommendationsProvider
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductPageMiniShopCollectionCarouselSduiProducerRecommenderIntegrationTest {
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
    private lateinit var dataProviderTester: DataProviderTester

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var sourceProduct: ProductEvent
    private lateinit var collectionProducts: List<ProductEvent>

    @BeforeEach
    fun setup() {
        // These cases assert the collection carousel renders for a freshly-created (new-to-brand) retailer, who would
        // otherwise cede this slot to the brand bestsellers carousel, so turn the bestsellers gate off here.
        settingsMutator.writeSingleValue(PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED, false)

        retailerUser = retailerUserTesterFactory.create()
        // Create brand and source product
        val brand = testSetupHelper.createBrand()
        sourceProduct = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            taxonomyType = "Coffee Pods",
        )

        // Create collection products - need at least 5 for the carousel to show
        collectionProducts = List(6) {
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                taxonomyType = "Coffee Pods",
            )
        }

        // Create a product-based collection with the products
        val collectionItems = (collectionProducts + sourceProduct).map { product ->
            ProductBasedCollectionEvent.ItemV2(
                token = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id,
                productToken = product.token.id,
                ordering = null,
            )
        }

        val collection = testSetupHelper.createProductBasedCollection(
            brandToken = brand.token,
            type = COLLECTION,
            state = PUBLISHED,
            items = collectionItems,
        )

        // Create localized data for the collection
        testSetupHelper.createProductBasedCollectionLocalizedData(
            parentToken = collection.token,
            brandToken = brand.token,
            localeKey = LocaleKey.ENGLISH,
            name = "Test Collection",
            description = "A test collection for integration testing",
        )

        serviceEventFixture.createShopPreferences(
            brandToken = brand.token,
            hidePreorderableProducts = false,
        )

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mini shop collection carousel appears in sdui product page response`() {
        actionScopedRequestInformationProvider.asMobileClient {
            val response = retailerUser.getProductPageSDUIComponents(productToken = sourceProduct.token)
            val components = response.getComponents()

            // Verify that the mini shop collection carousel component is present
            val collectionCarouselComponent = components.firstOrNull { layoutComponent ->
                layoutComponent.loggingData?.componentName == "mini_brand_shop_contextual_collection"
            }
            assertThat(collectionCarouselComponent).isNotNull()
            assertThat(collectionCarouselComponent!!.carouselComponent!!.titleText()).contains("Test Collection")
        }
    }

    /**
     * This is a single-brand mini shop, so the carousel passes `includeBrandInfo = false`: the renderable swap must
     * keep suppressing the per-tile brand section, and must leave the carousel chrome (which carries the
     * PDP-redesign tiles-per-slide bump this recommender applies itself) untouched.
     */
    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mini shop collection carousel swaps to brand-info-free renderable tiles when the evaluate experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)
        val legacyCarousel = actionScopedRequestInformationProvider.asMobileClient { collectionCarousel() }
        val legacyProductTiles = legacyCarousel.tiles.mapNotNull { it.productTile }

        assertThat(legacyProductTiles).isNotEmpty()
        assertThat(legacyProductTiles).allSatisfy { productTile ->
            assertThat(productTile.variant).isEqualTo(Tile.ProductTileVariant.EVALUATE_TILE)
            assertThat(productTile.brandInfo).isNull()
        }
        assertThat(legacyCarousel.tiles).allSatisfy { assertThat(it.renderableProductTile).isNull() }

        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)
        val renderableCarousel = actionScopedRequestInformationProvider.asMobileClient { collectionCarousel() }
        val renderableProductTiles = renderableCarousel.tiles.mapNotNull { it.renderableProductTile }

        assertThat(renderableProductTiles).hasSameSizeAs(legacyProductTiles)
        assertThat(renderableProductTiles).allSatisfy { assertThat(it.brandInfo).isNull() }
        assertThat(renderableCarousel.tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
        }
        assertThat(renderableCarousel.tiles).hasSameSizeAs(legacyCarousel.tiles)
        assertThat(renderableCarousel.style).isEqualTo(legacyCarousel.style)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `more from brand grid leaves out products already shown in the collection carousel`() {
        settingsMutator.writeSingleValue(MFB_SEARCH_MIGRATION_260707, false)
        settingsMutator.writeSingleValue(PDP_MINI_SHOP_PRIORITIZE_MORE_FROM_BRAND_GRID_260629, false)
        val otherRecommendations = List(3) {
            testSetupHelper.createProductForBrand(brandToken = sourceProduct.brandToken, taxonomyType = "Coffee Pods")
        }
        dataProviderTester.loadFromFileLines<SwingSameBrandRecommendationsProvider>(
            fileLines = (collectionProducts + otherRecommendations).mapIndexed { index, product ->
                "${sourceProduct.token}\t${product.token}\t${1.0 - index * 0.01}"
            },
        )

        actionScopedRequestInformationProvider.asMobileClient {
            val components = retailerUser.getProductPageSDUIComponents(productToken = sourceProduct.token).getComponents()
            val collectionTokens = components.single { it.loggingData?.componentName == MINI_BRAND_COLLECTION }.productTokens()
            val gridTokens = components.single { it.loggingData?.componentName?.endsWith(PDP_MORE_FROM_MAKER) == true }
                .productTokens()

            assertThat(collectionTokens).containsExactlyInAnyOrderElementsOf(collectionProducts.map { it.token.id })
            assertThat(gridTokens).containsExactlyInAnyOrderElementsOf(otherRecommendations.map { it.token.id })
        }
    }

    private fun collectionCarousel(): CarouselComponent {
        val components = retailerUser.getProductPageSDUIComponents(productToken = sourceProduct.token).getComponents()
        return components.singleOrNull { it.loggingData?.componentName == MINI_BRAND_COLLECTION }?.carouselComponent
            ?: error("No collection carousel in ${components.map { it.loggingData?.componentName }}")
    }
}
