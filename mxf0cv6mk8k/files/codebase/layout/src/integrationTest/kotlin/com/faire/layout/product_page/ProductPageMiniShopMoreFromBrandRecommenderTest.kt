package com.faire.layout.product_page

import com.faire.brand.createShopPreferences
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.InferenceServiceShadowModelConfig
import com.faire.layout.LayoutServiceSetting.PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED
import com.faire.layout.LayoutSetting.LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS
import com.faire.layout.LayoutSetting.MFB_SEARCH_MIGRATION_260707
import com.faire.layout.OnClickEventNames.PDP_MORE_FROM_MAKER
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.pipeline.TestInferencePipelineJob
import com.faire.layout.ranking.fromLayoutProduct
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.product.ProductPriceProvider
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.GridComponent
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollectionState.PUBLISHED
import com.faire.proto.data.ProductBasedCollectionType.COLLECTION
import com.faire.proto.data.TaxonomyType
import com.faire.proto.data.Tile
import com.faire.ranking.RankingProduct
import com.faire.search.TestSearchServiceClient
import com.faire.search.settings.SearchRecommendationSettings.NUX_FBT_RETRIEVAL_SOURCES_XP_260415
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
internal class ProductPageMiniShopMoreFromBrandRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var productPriceProvider: ProductPriceProvider

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var product: ProductEvent
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        // The collection_carousel shadow-test case below exercises ProductPageMiniShopCollectionCarouselSduiProducerRecommender for
        // this freshly-created (new-to-brand) retailer, who would otherwise cede that slot to the brand bestsellers
        // carousel, suppressing the collection carousel and its shadow job. Turn the bestsellers gate off here.
        settingsMutator.writeSingleValue(PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED, false)
        settingsMutator.writeSingleValue(MFB_SEARCH_MIGRATION_260707, false)

        retailerUser = retailerUserTesterFactory.create()
        // Create taxonomy type first
        testSetupHelper.createTaxonomyType("Coffee Pods")

        // source product
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            taxonomyType = "Coffee Pods",
        )

        val productsUnderSameC3 = List(10) {
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                taxonomyType = "Coffee Pods",
            )
        }
        // add products to search service as recommended products
        searchServiceClient.addRecommendedProducts(productsUnderSameC3.map { it.token })

        // create shop preferences for the brand
        serviceEventFixture.createShopPreferences(brand.token)

        taskRunner.runTask<GlobalLayoutCalculatorTask>()

        settingsMutator.writeSingleValue(NUX_FBT_RETRIEVAL_SOURCES_XP_260415, false)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mini shop more from brand appears in sdui product page response for logged in users`() {
        testSetupHelper.createMoreFromBrandDataForSwingRecommendationsProvider(brand.token, product.token)

        actionScopedRequestInformationProvider.asMobileClient {
            val response = retailerUser.getProductPageSDUIComponents(productToken = product.token)
            val components = response.getComponents()

            val miniShopMoreFromBrandComponent = components.firstOrNull { layoutComponent ->
                layoutComponent.loggingData!!.componentName?.contains("product_page_more_from_maker") == true
            }
            assertThat(miniShopMoreFromBrandComponent).isNotNull()
            assertThat(miniShopMoreFromBrandComponent!!.gridComponent).isNotNull()
        }
    }

    /**
     * The grid keeps its own [ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929] gate, and the two platforms take
     * different branches of [ProductPageMiniShopMoreFromBrandSduiProducerRecommender.convert] (web clips, app does
     * not, and only web gets the PDP-redesign xLarge column bump), so both are fetched per arm.
     */
    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mini shop more from brand swaps to brand-info-free renderable tiles when the evaluate experiment is on`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)
        testSetupHelper.createMoreFromBrandDataForSwingRecommendationsProvider(brand.token, product.token)

        val legacyWebGrid = actionScopedRequestInformationProvider.asWebBrowser { moreFromBrandGrid() }
        val legacyAppGrid = actionScopedRequestInformationProvider.asRetailerMobileApp { moreFromBrandGrid() }
        assertThat(legacyWebGrid.tiles).isNotEmpty()
        assertThat(legacyAppGrid.tiles).isNotEmpty()
        assertThat(legacyWebGrid.tiles + legacyAppGrid.tiles).allSatisfy { tile ->
            assertThat(tile.productTile!!.variant).isEqualTo(Tile.ProductTileVariant.EVALUATE_TILE)
            assertThat(tile.productTile!!.brandInfo).isNull()
            assertThat(tile.renderableProductTile).isNull()
        }

        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)
        val renderableWebGrid = actionScopedRequestInformationProvider.asWebBrowser { moreFromBrandGrid() }
        val renderableAppGrid = actionScopedRequestInformationProvider.asRetailerMobileApp { moreFromBrandGrid() }

        assertThat(renderableWebGrid.tiles + renderableAppGrid.tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo).isNull()
        }
        // Grid fill reads tile counts, not tile contents, so the swap must not resize either grid, and the
        // column layout (which carries the PDP-redesign xLarge bump this recommender applies itself) is
        // component-level and must be untouched by the tile shape.
        assertThat(renderableWebGrid.tiles).hasSameSizeAs(legacyWebGrid.tiles)
        assertThat(renderableAppGrid.tiles).hasSameSizeAs(legacyAppGrid.tiles)
        assertThat(renderableWebGrid.columnLayout).isEqualTo(legacyWebGrid.columnLayout)
        assertThat(renderableAppGrid.columnLayout).isEqualTo(legacyAppGrid.columnLayout)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mini shop more from brand appears as grid in non-sdui product page response for logged in users`() {
        testSetupHelper.createMoreFromBrandDataForSwingRecommendationsProvider(brand.token, product.token)

        val response = retailerUser.getProductPageMoreFromBrand(
            productToken = product.token,
            maxResults = 10,
        )
        assertThat(response.miniBrandShopCarousels).isEmpty()
        assertThat(response.productTiles).hasSize(10)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mini shop more from brand appears as grid when brand has insufficient products for carousel`() {
        // Create brand with limited products (less than threshold for carousel)
        val smallBrand = testSetupHelper.createBrand()
        val smallBrandProduct = testSetupHelper.createProductForBrand(
            brandToken = smallBrand.token,
            taxonomyType = "Coffee Pods",
        )
        testSetupHelper.createMoreFromBrandDataForSwingRecommendationsProvider(smallBrand.token, smallBrandProduct.token, limit = 5)

        serviceEventFixture.createShopPreferences(smallBrand.token)

        val response = retailerUser.getProductPageMoreFromBrand(productToken = smallBrandProduct.token)
        val layoutElements = response.productTiles

        assertThat(layoutElements).isNotNull()
        assertThat(layoutElements).hasSize(5)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `mini shop more from brand does not appear when no products available`() {
        // Create brand with no additional products
        val emptyBrand = testSetupHelper.createBrand()
        val emptyBrandProduct = testSetupHelper.createProductForBrand(
            brandToken = emptyBrand.token,
            taxonomyType = "Coffee Pods",
        )
        serviceEventFixture.createShopPreferences(emptyBrand.token)

        val response = retailerUser.getProductPageMoreFromBrand(productToken = emptyBrandProduct.token)
        val layoutElements = response.miniBrandShopCarousels

        val miniShopMoreFromBrandLayoutElement = layoutElements.firstOrNull { layoutElement ->
            layoutElement.onClickEventName!!.contains("frequently_bought_together") ||
                layoutElement.onClickEventName!!.contains("pdp_more_from_maker")
        }
        assertThat(miniShopMoreFromBrandLayoutElement).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `shadow test job is published for more_from_brand when configured`() {
        // Create at least 10 products to meet batchSizeOfAtLeast requirement
        val candidateProducts = List(15) {
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                taxonomyType = "Coffee Pods",
            )
        }
        testSetupHelper.createMoreFromBrandDataForSwingRecommendationsProvider(brand.token, product.token, limit = candidateProducts.size)

        // Configure shadow test setting for more_from_brand
        settingsMutator.writeSingleValue(
            LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS,
            mapOf(
                "more_from_brand" to listOf(
                    InferenceServiceShadowModelConfig(
                        pipelineName = "ConsolidatedRankerDLV0",
                        samplingProbability = 1.0,
                        batchSizeOfAtLeast = 10,
                    ),
                ),
            ),
        )

        // Clear any existing jobs
        jobPublisher.clearJobs<TestInferencePipelineJob>()

        // Trigger ranking through getProductPageMoreFromBrand which uses BackendRealTimeMiniBrandShopProductRankerApplier
        // Explicitly request at least 15 products to ensure we have enough candidates (>= 10) for shadow test
        retailerUser.getProductPageMoreFromBrand(
            productToken = product.token,
            maxResults = candidateProducts.size,
        )

        // Verify that a shadow test job was published
        assertThat(jobPublisher.publishedJobsCount<TestInferencePipelineJob>()).isEqualTo(1)

        val shadowTestJob = jobPublisher.lastPublishedJob<TestInferencePipelineJob>()
        with(shadowTestJob) {
            assertThat(sourceName).isEqualTo("more_from_brand")
            assertThat(pipelineName).isEqualTo("ConsolidatedRankerDLV0")
            assertThat(sessionLevelData?.retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(sessionLevelData?.currentProduct?.token).isEqualTo(product.token)
            // Verify that we have enough candidates (at least 10) to meet batchSizeOfAtLeast requirement
            assertThat(rankingProductTokenToDetails.size).isGreaterThanOrEqualTo(10)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `shadow test job is published for more_from_brand collection_carousel when configured`() {
        // Create a product-based collection with at least 10 products
        val collectionProducts = List(15) {
            testSetupHelper.createProductForBrand(
                brandToken = brand.token,
                taxonomyType = "Coffee Pods",
            )
        }
        // Create collection items
        val collectionItems = (listOf(product) + collectionProducts).map { productEvent ->
            ProductBasedCollectionEvent.ItemV2(
                token = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id,
                productToken = productEvent.token.id,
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

        // Configure shadow test setting for more_from_brand.collection_carousel
        settingsMutator.writeSingleValue(
            LAYOUT_INFERENCE_SERVICE_SHADOW_MODELS,
            mapOf(
                "more_from_brand.collection_carousel" to listOf(
                    InferenceServiceShadowModelConfig(
                        pipelineName = "ConsolidatedRankerDLV0",
                        samplingProbability = 1.0,
                        batchSizeOfAtLeast = 10,
                    ),
                ),
            ),
        )

        // Clear any existing jobs
        jobPublisher.clearJobs<TestInferencePipelineJob>()

        // Trigger ranking through getProductPageSDUIComponents which uses collection carousel
        actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getProductPageSDUIComponents(
                productToken = product.token,
                referringProductBasedCollectionToken = collection.token,
            )

            // Verify that a shadow test job was published
            assertThat(jobPublisher.publishedJobsCount<TestInferencePipelineJob>()).isEqualTo(1)

            val shadowTestJob = jobPublisher.lastPublishedJob<TestInferencePipelineJob>()
            with(shadowTestJob) {
                assertThat(sourceName).isEqualTo("more_from_brand.collection_carousel")
                assertThat(pipelineName).isEqualTo("ConsolidatedRankerDLV0")
                assertThat(sessionLevelData?.retailerToken).isEqualTo(retailerUser.token.id)
                assertThat(sessionLevelData?.currentProduct?.token).isEqualTo(product.token)
                // Verify that we have enough candidates (at least 10) to meet batchSizeOfAtLeast requirement
                assertThat(rankingProductTokenToDetails.size).isGreaterThanOrEqualTo(10)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `FBT grid contains 10 products`() {
        testSetupHelper.updateBrand(brand.token) { it.copy(activeProductsCount = 20L) }
        testSetupHelper.createMoreFromBrandDataForSwingRecommendationsProvider(brand.token, product.token)

        val response = retailerUser.getProductPageMoreFromBrand(
            productToken = product.token,
            maxResults = 10,
        )

        assertThat(response.productTiles).hasSize(10)
    }

    @Test
    fun `RankingProduct conversion handles taxonomy data from both deprecated and new fields`() {
        // This test validates that the fix in LayoutRankingProductExtensions.kt correctly handles:
        // 1. Production case: deprecated taxonomyType object is populated (via Hibernate lazy loading)
        // 2. Test case: only new taxonomyTypeToken string is populated

        val testTaxonomyToken = "tax_test123"
        val testTaxonomyName = "Test Taxonomy Type"

        // Scenario 1: Only new taxonomyTypeToken field is populated (current test behavior)
        val layoutProductWithOnlyToken = LayoutProduct(
            token = product.token.id,
            brandToken = brand.token.id,
            name = "Test Product",
            state = Product.State.FOR_SALE,
            taxonomyType = null, // Deprecated field is null
            taxonomyTypeToken = testTaxonomyToken, // New field is populated
            createdAt = 1000L,
            options = listOf(),
        )

        val rankingProductFromToken = RankingProduct.fromLayoutProduct(
            layoutProduct = layoutProductWithOnlyToken,
            productPriceProvider = productPriceProvider,
        )

        // Assert: Should successfully get token from new field
        assertThat(rankingProductFromToken.taxonomyTypeToken?.id).isEqualTo(testTaxonomyToken)
        assertThat(rankingProductFromToken.taxonomyTypeName).isNull() // Name is not available

        // Scenario 2: Deprecated taxonomyType object is populated (production with Hibernate)
        val layoutProductWithDeprecatedObject = LayoutProduct(
            token = product.token.id,
            brandToken = brand.token.id,
            name = "Test Product",
            state = Product.State.FOR_SALE,
            taxonomyType = TaxonomyType(
                token = testTaxonomyToken,
                name = testTaxonomyName,
                groupName = "Test Group",
                cleanName = null,
            ), // Deprecated field is populated
            taxonomyTypeToken = null, // New field is null
            createdAt = 1000L,
            options = listOf(),
        )

        val rankingProductFromObject = RankingProduct.fromLayoutProduct(
            layoutProduct = layoutProductWithDeprecatedObject,
            productPriceProvider = productPriceProvider,
        )

        // Assert: Should successfully get both name and token from deprecated object
        assertThat(rankingProductFromObject.taxonomyTypeToken?.id).isEqualTo(testTaxonomyToken)
        assertThat(rankingProductFromObject.taxonomyTypeName).isEqualTo(testTaxonomyName)

        // Scenario 3: Both fields populated (should prefer deprecated object)
        val layoutProductWithBoth = LayoutProduct(
            token = product.token.id,
            brandToken = brand.token.id,
            name = "Test Product",
            state = Product.State.FOR_SALE,
            taxonomyType = TaxonomyType(
                token = testTaxonomyToken,
                name = testTaxonomyName,
                groupName = "Test Group",
                cleanName = null,
            ),
            taxonomyTypeToken = "tax_different456", // Different token in new field
            createdAt = 1000L,
            options = listOf(),
        )

        val rankingProductFromBoth = RankingProduct.fromLayoutProduct(
            layoutProduct = layoutProductWithBoth,
            productPriceProvider = productPriceProvider,
        )

        // Assert: Should prefer deprecated object over new field
        assertThat(rankingProductFromBoth.taxonomyTypeToken?.id).isEqualTo(testTaxonomyToken) // From deprecated
        assertThat(rankingProductFromBoth.taxonomyTypeName).isEqualTo(testTaxonomyName)
    }

    private fun moreFromBrandGrid(): GridComponent {
        val components = retailerUser.getProductPageSDUIComponents(productToken = product.token).getComponents()
        return components.singleOrNull { component ->
            component.loggingData?.componentName?.endsWith(PDP_MORE_FROM_MAKER) == true
        }?.gridComponent
            ?: error("No more-from-brand grid in ${components.map { it.loggingData?.componentName }}")
    }
}
