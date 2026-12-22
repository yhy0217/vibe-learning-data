package com.faire.layout.actions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.events.ImpressionsRecorder
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.layout_template.TestSearchPageTemplate
import com.faire.layout.page_template.PageTemplates
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602
import com.faire.product_tiles.ProductTileSetting.PRODUCT_TILE_LOW_ENGAGED_RETAILERS_260922
import com.faire.product_tiles.ProductTileSetting.PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.ProcessedQueryTexts
import com.faire.proto.data.QueryProductsV2WithLeanTileResponse.OrganicRelevanceClassification
import com.faire.proto.data.RecordMilestoneAction
import com.faire.proto.data.UserMilestone
import com.faire.proto.languages.Language
import com.faire.search.TestSearchServiceClient
import com.faire.search.TestSearchServiceClient.TestQueryProduct
import com.faire.search.settings.SearchProductPageSettings
import com.faire.settings.SettingsMutator
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SEARCH)
internal class GetLayoutV3ActionSearchFindSimilarTest {
    @MiskTestModule
    val module = Modules
        .override(TestLayoutAppModule())
        .with(
            object : KAbstractModule() {
                @Provides
                @Singleton
                @Named("searchPageTemplates")
                fun providesSearchPageTemplates(): PageTemplates<*> = TestSearchPageTemplate()
            },
        )

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionsRecorder: ImpressionsRecorder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun beforeEach() {
        retailerUser = retailerUserTesterFactory.create()
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_SEARCH_260708, false)
        settingsMutator.writeSingleValue(SearchProductPageSettings.ENABLE_IRRELEVANCE_CAROUSEL_RELV2_NEW_UX_260922, false)
        settingsMutator.writeSingleValue(PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915, false)
    }

    @Test
    fun `find similar products metadata is populated for discovery product tiles`() {
        // Setup brands and products
        val brand1 = testSetupHelper.createBrand(initialProductCount = 0)
        val brand2 = testSetupHelper.createBrand(initialProductCount = 0)

        // Main search products (primary results)
        val primaryProducts = List(3) { testSetupHelper.createProductForBrand(brandToken = brand1.token) }

        // Brand search products (suggested brand carousel)
        val brandSearchProducts = List(10) { testSetupHelper.createProductForBrand(brandToken = brand2.token) }

        // Irrelevant products carousel
        val irrelevantProducts = List(2) { testSetupHelper.createProductForBrand(brandToken = brand1.token) }

        val query = "query"
        val translatedQuery = "translated query"

        // Set up the process query text response so englishQuery is populated
        searchServiceClient.setProcessQueryTextResponse(
            ProcessQueryTextResponse(
                rawQueryText = query,
                rawUserQueryText = query,
                rawQueryLanguage = Language.ENG.name,
                queryTransformationResults = listOf(),
                processedQueryTexts = ProcessedQueryTexts(
                    trimSpaceQuery = query,
                    englishQuery = translatedQuery,
                    normalizedQuery = query,
                    normalizedRequestQuery = query,
                    normalizedUnaccentedRequestQuery = query,
                ),
            ),
        )

        searchServiceClient.overrideProductsForQuery(
            query = query,
            filterKeys = listOf(),
            productTokens = primaryProducts.map { it.token },
            productImpressionIds = primaryProducts.map { impressionsRecorder.generateImpressionId() },
            brandSearchProducts = brandSearchProducts.map { product ->
                TestQueryProduct(token = product.token, impressionId = impressionsRecorder.generateImpressionId())
            },
            irrelevantProducts = irrelevantProducts.map { product ->
                TestQueryProduct(token = product.token, impressionId = impressionsRecorder.generateImpressionId())
            },
            suggestedBrandToken = brand2.token,
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = query,
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        // Verify primary results (main grid) have FindSimilarProductsMetadata
        val mainGridTiles = response.mainGridProductComponents()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product }
        assertThat(mainGridTiles).hasSize(3)
        assertThat(mainGridTiles).allSatisfy { tile ->
            assertThat(tile.findSimilarProductsMetadata!!.rootImpressionId).isNull()
            assertThat(tile.findSimilarProductsMetadata!!.recursionCounter).isNull()
            assertThat(tile.findSimilarProductsMetadata).isNotNull()
        }

        // Verify brand search products do NOT have FindSimilarProductsMetadata (they are in EVALUATE scope, not DISCOVER)
        val brandSearchTiles = response.brandProductComponents()
        assertThat(brandSearchTiles).hasSize(10)
        assertThat(brandSearchTiles.mapNotNull { it.tileWrapperComponent?.tile?.productTile?.product })
            .allSatisfy { tile -> assertThat(tile.findSimilarProductsMetadata).isNull() }

        // Verify irrelevant products have FindSimilarProductsMetadata
        val irrelevantTiles = response.irrelevanceProductComponents()
            .mapNotNull { it.productTile?.product }
        assertThat(irrelevantTiles).hasSize(2)
        assertThat(irrelevantTiles).allSatisfy { tile ->
            assertThat(tile.findSimilarProductsMetadata).isNotNull()
        }
    }

    @Test
    fun `find similar education showEducation is set on first tile with milestone on tile onView when milestones are fresh`() {
        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(3) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val query = "find-similar-education-fresh"
        searchServiceClient.overrideProductsForQuery(
            query = query,
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = query,
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val mainGridComponents = response.mainGridProductComponents()
        val tilesWithMetadata = mainGridComponents.mapNotNull {
            it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product
        }
        assertThat(tilesWithMetadata).hasSize(3)
        assertThat(tilesWithMetadata).allSatisfy { tile ->
            assertThat(tile.findSimilarProductsMetadata).isNotNull()
        }
        assertThat(tilesWithMetadata[0].findSimilarProductsMetadata!!.showEducation).isTrue()
        assertThat(tilesWithMetadata[1].findSimilarProductsMetadata!!.showEducation).isNull()
        assertThat(tilesWithMetadata[2].findSimilarProductsMetadata!!.showEducation).isNull()

        val educationTileOnView = mainGridComponents[0].tileWrapperComponent!!.tile!!.onView
        val recordMilestone = educationTileOnView.single { it.recordMilestone != null }.recordMilestone!!
        assertThat(recordMilestone.milestone).isEqualTo(UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_SEEN)
        assertThat(recordMilestone.milestoneName)
            .isEqualTo(UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_SEEN.name)
        assertThat(recordMilestone.frequency).isEqualTo(RecordMilestoneAction.MilestoneFrequency.UNTHROTTLED)
    }

    @Test
    fun `find similar education is suppressed when seen count reaches fatigue threshold`() {
        testSetupHelper.createRetailerMilestone(
            retailerToken = retailerUser.token,
            retailerMilestone = UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_SEEN,
            count = 3L,
        )

        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val query = "find-similar-education-seen"
        searchServiceClient.overrideProductsForQuery(
            query = query,
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = query,
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val tilesWithMetadata = response.mainGridProductComponents().mapNotNull {
            it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product
        }
        assertThat(tilesWithMetadata).allSatisfy { tile ->
            assertThat(tile.findSimilarProductsMetadata).isNotNull()
            assertThat(tile.findSimilarProductsMetadata!!.showEducation).isNull()
        }
        assertThat(response.mainGridProductComponents().mapNotNull { it.tileWrapperComponent?.tile?.onView })
            .allSatisfy { onView -> assertThat(onView.mapNotNull { it.recordMilestone }).isEmpty() }
    }

    @Test
    fun `find similar education is suppressed when dismissed milestone is set`() {
        testSetupHelper.createRetailerMilestone(
            retailerToken = retailerUser.token,
            retailerMilestone = UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_DISMISS,
            count = 1L,
        )

        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val query = "find-similar-education-dismissed"
        searchServiceClient.overrideProductsForQuery(
            query = query,
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = query,
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val tilesWithMetadata = response.mainGridProductComponents().mapNotNull {
            it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product
        }
        assertThat(tilesWithMetadata).allSatisfy { tile ->
            assertThat(tile.findSimilarProductsMetadata).isNotNull()
            assertThat(tile.findSimilarProductsMetadata!!.showEducation).isNull()
        }
    }

    @Test
    fun `find similar education skips tile with carousel hint and shows on next eligible tile in main grid`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602, true)

        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(3) {
            testSetupHelper.createMultiImageCarouselProduct(brandToken = brand.token)
        }
        val query = "find-similar-education-carousel-same-tile"
        searchServiceClient.overrideProductsForQuery(
            query = query,
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = query,
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val tilesWithMetadata = response.mainGridProductComponents().mapNotNull {
            it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product
        }
        assertThat(tilesWithMetadata).hasSize(3)
        assertThat(tilesWithMetadata[0].imageCarousel?.mobileAndAbove?.showHint).isTrue()
        assertThat(tilesWithMetadata[0].findSimilarProductsMetadata!!.showEducation).isNull()
        assertThat(tilesWithMetadata[1].findSimilarProductsMetadata!!.showEducation).isTrue()
        assertThat(tilesWithMetadata[2].findSimilarProductsMetadata!!.showEducation).isNull()

        val educationTileOnView = response.mainGridProductComponents()[1].tileWrapperComponent!!.tile!!.onView
        val recordMilestone = educationTileOnView.single { it.recordMilestone != null }.recordMilestone!!
        assertThat(recordMilestone.milestone).isEqualTo(UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_SEEN)
    }

    @Test
    fun `find similar education can show in irrelevant carousel while main grid shows carousel hint`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_IMAGE_CAROUSEL_260602, true)

        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val primaryProducts = List(2) {
            testSetupHelper.createMultiImageCarouselProduct(brandToken = brand.token)
        }
        val irrelevantProducts = List(2) {
            testSetupHelper.createProductForBrand(brandToken = brand.token)
        }
        val query = "find-similar-education-cross-section"
        searchServiceClient.overrideProductsForQuery(
            query = query,
            filterKeys = listOf(),
            productTokens = primaryProducts.map { it.token },
            productImpressionIds = primaryProducts.map { impressionsRecorder.generateImpressionId() },
            irrelevantProducts = irrelevantProducts.map { product ->
                TestQueryProduct(token = product.token, impressionId = impressionsRecorder.generateImpressionId())
            },
            organicRelevanceClassification = OrganicRelevanceClassification.HIGH,
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = query,
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        val mainGridTiles = response.mainGridProductComponents().mapNotNull {
            it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product
        }
        assertThat(mainGridTiles[0].imageCarousel?.mobileAndAbove?.showHint).isTrue()
        assertThat(mainGridTiles[0].findSimilarProductsMetadata!!.showEducation).isNull()
        assertThat(mainGridTiles[1].findSimilarProductsMetadata!!.showEducation).isTrue()

        val irrelevantTiles = response.irrelevanceProductComponents()
        assertThat(
            irrelevantTiles[0].productWithBrandInfoTile?.product?.findSimilarProductsMetadata?.showEducation
                ?: irrelevantTiles[0].productTile?.product?.findSimilarProductsMetadata?.showEducation,
        ).isTrue()
        assertThat(irrelevantTiles[0].onView.mapNotNull { it.recordMilestone }).hasSize(1)
    }

    @Test
    fun `product token shared between main grid and brand carousel is enriched per-container without duplication`() {
        // This test covers a hypothetical edge case: a product token appearing in both the DISCOVER
        // (main grid) and EVALUATE (brand carousel) scopes with different impression IDs.
        //
        // In production, SearchProductsSduiRpc guarantees mutual exclusivity — the brand carousel
        // products are filtered out of main grid candidates before enrichment. See:
        //   SearchProductsSduiRpcTest `brand carousel products are mutually exclusive with main grid products`
        //
        // The enrichment pipeline correctly handles this case because LeanProductTilesWithBrands.products
        // is a Map<LegacyRenderingConfig, List<LeanProductTile>>: main grid tiles come exclusively from the
        // DISCOVER scope and brand carousel tiles from EVALUATE, so there is no cross-contamination.
        val mainGridBrand = testSetupHelper.createBrand(initialProductCount = 0)
        val brandSearchBrand = testSetupHelper.createBrand(initialProductCount = 0)

        // sharedProduct appears in both the main grid (DISCOVER) and brand carousel (EVALUATE)
        // with different impression IDs for each placement.
        val sharedProduct = testSetupHelper.createProductForBrand(brandToken = brandSearchBrand.token)
        val mainOnlyProduct1 = testSetupHelper.createProductForBrand(brandToken = mainGridBrand.token)
        val mainOnlyProduct2 = testSetupHelper.createProductForBrand(brandToken = mainGridBrand.token)
        val brandOnlyProduct = testSetupHelper.createProductForBrand(brandToken = brandSearchBrand.token)

        val sharedProductMainImpressionId = impressionsRecorder.generateImpressionId()
        val sharedProductBrandImpressionId = impressionsRecorder.generateImpressionId()

        searchServiceClient.overrideProductsForQuery(
            query = "test",
            filterKeys = listOf(),
            productTokens = listOf(sharedProduct.token, mainOnlyProduct1.token, mainOnlyProduct2.token),
            productImpressionIds = listOf(
                sharedProductMainImpressionId,
                impressionsRecorder.generateImpressionId(),
                impressionsRecorder.generateImpressionId(),
            ),
            brandSearchProducts = listOf(
                TestQueryProduct(token = sharedProduct.token, impressionId = sharedProductBrandImpressionId),
                TestQueryProduct(token = brandOnlyProduct.token, impressionId = impressionsRecorder.generateImpressionId()),
            ),
            suggestedBrandToken = brandSearchBrand.token,
        )

        val response = retailerUser.getSearchPageSDUIFilteredComponents(
            query = "test",
            filterKeys = listOf(),
            pageNumber = 1L,
        )

        // Main grid receives exactly 3 tiles: sharedProduct (DISCOVER) + mainOnlyProduct1 + mainOnlyProduct2.
        // The EVALUATE-scoped copy of sharedProduct (brandImprId) is not included here.
        val mainGridTiles = response.mainGridProductComponents()
            .mapNotNull { it.tileWrapperComponent?.tile?.productWithBrandInfoTile?.product }
        assertThat(mainGridTiles).hasSize(3)

        // Brand carousel receives exactly 2 tiles: sharedProduct (EVALUATE) + brandOnlyProduct.
        // The DISCOVER-scoped copy of sharedProduct (mainImprId) is not included here.
        val brandCarouselTiles = response.brandProductComponents()
            .mapNotNull { it.tileWrapperComponent?.tile?.productTile?.product }
        assertThat(brandCarouselTiles).hasSize(2)
    }

    @Test
    fun `find similar is hidden for visual overwhelm treatment when retailer is currently low engaged`() {
        settingsMutator.writeSingleValue(PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915, true)
        settingsMutator.writeSingleValue(PRODUCT_TILE_LOW_ENGAGED_RETAILERS_260922, true)

        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val query = "find-similar-visual-overwhelm-hide"
        searchServiceClient.overrideProductsForQuery(
            query = query,
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val tiles = retailerUser.getSearchPageSDUIFilteredComponents(
            query = query,
            filterKeys = listOf(),
            pageNumber = 1L,
        ).mainGridProductComponents().map { component -> component.tileWrapperComponent!!.tile!! }

        assertThat(tiles.map { it.productWithBrandInfoTile!!.product!!.findSimilarProductsMetadata }).containsOnly(null)
        assertThat(tiles[0].onView.mapNotNull { it.recordMilestone }.single()).isEqualTo(
            RecordMilestoneAction(
                milestone = UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_DECLUTTERED_SEEN,
                milestoneName = UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_DECLUTTERED_SEEN.name,
                frequency = RecordMilestoneAction.MilestoneFrequency.ONCE,
            ),
        )
        assertThat(tiles.drop(1).flatMap { it.onView }.mapNotNull { it.recordMilestone }).isEmpty()
    }

    @Test
    fun `graduated visual overwhelm treatment uses low-engaged education milestones`() {
        settingsMutator.writeSingleValue(PRODUCT_TILE_VISUAL_OVERWHELM_CLEANUP_XP_260915, true)
        settingsMutator.writeSingleValue(PRODUCT_TILE_LOW_ENGAGED_RETAILERS_260922, false)
        testSetupHelper.createRetailerMilestone(
            retailerToken = retailerUser.token,
            retailerMilestone = UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_DECLUTTERED_SEEN,
        )

        val brand = testSetupHelper.createBrand(initialProductCount = 0)
        val products = List(2) { testSetupHelper.createProductForBrand(brandToken = brand.token) }
        val query = "find-similar-visual-overwhelm-graduate"
        searchServiceClient.overrideProductsForQuery(
            query = query,
            filterKeys = listOf(),
            productTokens = products.map { it.token },
            productImpressionIds = products.map { impressionsRecorder.generateImpressionId() },
        )

        val tiles = retailerUser.getSearchPageSDUIFilteredComponents(
            query = query,
            filterKeys = listOf(),
            pageNumber = 1L,
        ).mainGridProductComponents().map { component -> component.tileWrapperComponent!!.tile!! }
        val productsOnTiles = tiles.map { it.productWithBrandInfoTile!!.product!! }

        assertThat(productsOnTiles.map { it.findSimilarProductsMetadata!!.showEducation }).containsExactly(true, null)
        assertThat(tiles.flatMap { it.onView }.mapNotNull { it.recordMilestone }).isEmpty()
    }
}
