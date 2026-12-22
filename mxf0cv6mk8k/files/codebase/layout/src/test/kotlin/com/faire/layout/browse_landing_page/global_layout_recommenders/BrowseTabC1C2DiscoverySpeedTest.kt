package com.faire.layout.browse_landing_page.global_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.APPAREL_PREORDER
import com.faire.category.CategoryPathIdentifiers.EVERGREEN_GIFT
import com.faire.category.CategoryPathIdentifiers.EVERGREEN_GIFT_UNDER_25
import com.faire.category.CategoryPathIdentifiers.SHOWROOM_MEN
import com.faire.category.CategoryPathIdentifiers.SHOWROOM_WOMEN
import com.faire.category.CategoryTree
import com.faire.category.CategoryUrlIds.C1_GIFTS
import com.faire.category.CategoryUrlIds.C1_HOME_DECOR
import com.faire.category.CategoryUrlIds.C1_MEN
import com.faire.category.CategoryUrlIds.C1_WOMEN
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.browse_landing_page.BrowseTabCategoryBatchRanker
import com.faire.layout.browse_landing_page.BrowseTabRemovalTreatmentResolver
import com.faire.layout.browse_landing_page.BrowseTabTileGridUtilsTestFactory
import com.faire.layout.server_driven_ui_page_composers.BrowseTabComponentOrdererUtil
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.layout_enrichment.CategoryCtaLinkUtil
import com.faire.layout_compiler.layout_enrichment.VisualNavCategoryTileResolver
import com.faire.localization.StringTranslator
import com.faire.navigation.ApparelRetailersOnCoreTreeAssignmentRecorder
import com.faire.navigation.cards.NavigationSurfaceC1s
import com.faire.proto.data.Category
import com.faire.proto.layout.LayoutRetailer
import com.faire.ranking.models.CategoryRecommendationScorer.RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK
import com.faire.recommendations.CategoryRecommendationHelper
import com.faire.recommendations.categories.RetailerCategoryEmbeddingScorer
import com.faire.recommendations.categories.RetailerRecommendedCategoryResolver
import com.faire.retailers.RetailerStoreTypeFetcher
import com.faire.retailers.StyleQuizStoreTypeFetcher
import com.faire.retailers.discovery_speed.DiscoverySpeedBundleH127XpResolver
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val MAX_FETCHED_C2S_PER_C1_EXPECTED = 8
private const val SOURCE_NAME = "BrowseTabC1C2ComponentsProducerRecommender"

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class BrowseTabC1C2DiscoverySpeedTest {
    private val categoryRecommendationHelper = mockk<CategoryRecommendationHelper>()
    private val visualNavCategoryTileResolver = mockk<VisualNavCategoryTileResolver>()
    private val categoryCtaLinkUtil = mockk<CategoryCtaLinkUtil>()
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val browseTabComponentOrdererUtil = mockk<BrowseTabComponentOrdererUtil>()
    private val retailerRecommendedCategoryResolver = mockk<RetailerRecommendedCategoryResolver>()
    private val retailerCategoryEmbeddingScorer = mockk<RetailerCategoryEmbeddingScorer>()
    private val styleQuizStoreTypeFetcher = mockk<StyleQuizStoreTypeFetcher>()
    private val retailerStoreTypeFetcher = mockk<RetailerStoreTypeFetcher>()
    private val settings = mockk<Settings>()
    private val discoverySpeedBundleH127XpResolver = mockk<DiscoverySpeedBundleH127XpResolver>()
    private val apparelRetailersOnCoreTreeAssignmentRecorder =
        mockk<ApparelRetailersOnCoreTreeAssignmentRecorder>(relaxed = true)

    private val navigationTree = mockk<CategoryTree>()
    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = LayoutRetailer(token = retailerToken.id, name = "Test Retailer", countryCode = "USA")

    private lateinit var recommender: BrowseTabC1C2ComponentsProducerRecommender

    @BeforeEach
    fun setUp() {
        for (urlId in NavigationSurfaceC1s.URL_IDS + C1_GIFTS) {
            every { navigationTree.findCategoryByNavigationPath(urlId) } returns null
        }

        every { categoryCtaLinkUtil.getCtaLinkUrl(categories = any(), filterKeys = any()) } returns null
        every { stringTranslator.get(any<String>()) } answers { firstArg<String>() }
        every {
            browseTabComponentOrdererUtil.rankC1Categories(
                candidateCategories = any(),
                recommenderRetailer = any(),
                navigationTree = any(),
                categoryRecommendationHelper = any(),
                sourceName = any(),
            )
        } answers { firstArg() }
        every {
            discoverySpeedBundleH127XpResolver.isWave1Active(
                retailerSessionData = any<RetailerSessionData>(),
                recordAssignment = true,
            )
        } returns false

        recommender = BrowseTabC1C2ComponentsProducerRecommender(
            categoryRecommendationHelper = categoryRecommendationHelper,
            visualNavCategoryTileResolver = visualNavCategoryTileResolver,
            categoryCtaLinkUtil = categoryCtaLinkUtil,
            browseTabTileGridUtils = BrowseTabTileGridUtilsTestFactory.create(
                visualNavCategoryTileResolver = visualNavCategoryTileResolver,
            ),
            stringTranslator = stringTranslator,
            browseTabComponentOrdererUtil = browseTabComponentOrdererUtil,
            browseTabCategoryBatchRanker = BrowseTabCategoryBatchRanker(
                retailerRecommendedCategoryResolver = retailerRecommendedCategoryResolver,
                retailerCategoryEmbeddingScorer = retailerCategoryEmbeddingScorer,
                styleQuizStoreTypeFetcher = styleQuizStoreTypeFetcher,
                retailerStoreTypeFetcher = retailerStoreTypeFetcher,
                categoryRecommendationHelper = categoryRecommendationHelper,
            ),
            browseTabRemovalTreatmentResolver = BrowseTabRemovalTreatmentResolver(settings),
            discoverySpeedBundleH127XpResolver = discoverySpeedBundleH127XpResolver,
            apparelRetailersOnCoreTreeAssignmentRecorder = apparelRetailersOnCoreTreeAssignmentRecorder,
        )
    }

    @Test
    fun `produces in discovery speed treatment batches C1 and C2 scoring into one RPC and matches control ordering`() {
        val womenNav = navNode(path = C1_WOMEN, name = "Women", urlId = C1_WOMEN)
        val menNav = navNode(path = C1_MEN, name = "Men", urlId = C1_MEN)
        val womenDresses = category("women|dresses")
        val womenTops = category("women|tops")
        val womenC1 = category(
            pathIdentifier = C1_WOMEN,
            subCategories = listOf(
                womenDresses,
                womenTops,
                category("women|new_arrivals"),
            ),
        )
        val menShirts = category("men|shirts")
        val menJackets = category("men|jackets")
        val menC1 = category(
            pathIdentifier = C1_MEN,
            subCategories = listOf(
                menShirts,
                menJackets,
            ),
        )
        val showroomWomen = category(SHOWROOM_WOMEN)
        val showroomMen = category(SHOWROOM_MEN)
        val apparelPreorder = category(APPAREL_PREORDER)

        every { navigationTree.findCategoryByNavigationPath(C1_WOMEN) } returns womenNav
        every { navigationTree.findCategoryByNavigationPath(C1_MEN) } returns menNav
        every { navigationTree.findCategoryByPathIdentifier(C1_WOMEN) } returns womenC1
        every { navigationTree.findCategoryByPathIdentifier(C1_MEN) } returns menC1
        every { navigationTree.findCategoryByPathIdentifier(SHOWROOM_WOMEN) } returns showroomWomen
        every { navigationTree.findCategoryByPathIdentifier(SHOWROOM_MEN) } returns showroomMen
        every { navigationTree.findCategoryByPathIdentifier(APPAREL_PREORDER) } returns apparelPreorder

        val scoreMap = mapOf(
            C1_MEN to 0.95,
            C1_WOMEN to 0.40,
            "men|jackets" to 0.90,
            SHOWROOM_MEN to 0.70,
            "men|shirts" to 0.70,
            APPAREL_PREORDER to 0.50,
            "women|tops" to 0.85,
            SHOWROOM_WOMEN to 0.60,
            "women|dresses" to 0.30,
        )

        val expectedRankedC1s = listOf(menNav, womenNav)
        val expectedRankedC2sByMarker = mapOf(
            "men|shirts" to listOf(menJackets, showroomMen, menShirts, apparelPreorder),
            "women|dresses" to listOf(womenTops, showroomWomen, apparelPreorder, womenDresses),
        )

        every {
            browseTabComponentOrdererUtil.rankC1Categories(
                candidateCategories = any(),
                recommenderRetailer = any(),
                navigationTree = navigationTree,
                categoryRecommendationHelper = categoryRecommendationHelper,
                sourceName = SOURCE_NAME,
            )
        } returns expectedRankedC1s

        every {
            categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
                categories = any(),
                retailer = any(),
                sourceName = SOURCE_NAME,
                useV2 = true,
                categoryTree = navigationTree,
                minCutoffScore = any(),
                minCandidatesToTake = any(),
                maxCategories = MAX_FETCHED_C2S_PER_C1_EXPECTED,
                fallback = any(),
            )
        } answers {
            val candidates = firstArg<List<Category>>()
            expectedRankedC2sByMarker.entries.first { (marker, _) ->
                candidates.any { it.pathIdentifier == marker }
            }.value
        }

        every {
            retailerRecommendedCategoryResolver.isRetailerV2EmbeddingAvailable(
                retailerToken = retailerToken,
                retailerCountry = any(),
            )
        } returns true
        every { styleQuizStoreTypeFetcher.getStyleQuizStoreType(retailerToken) } returns "BOUTIQUE"
        var scoredPaths = listOf<String>()
        every {
            retailerCategoryEmbeddingScorer.score(
                scorer = RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK,
                retailerToken = retailerToken,
                country = any(),
                storeType = "BOUTIQUE",
                requestId = any(),
                pathIdentifiers = any(),
            )
        } answers {
            scoredPaths = arg(5)
            scoredPaths.map { scoreMap.getValue(it) }
        }

        val context = compilerContext()
        every {
            discoverySpeedBundleH127XpResolver.isWave1Active(
                retailerSessionData = any<RetailerSessionData>(),
                recordAssignment = true,
            )
        } returns false
        val controlResult = recommender.produces(context) as BrowseTabC1C2ComponentUpdatedData

        every {
            discoverySpeedBundleH127XpResolver.isWave1Active(
                retailerSessionData = any<RetailerSessionData>(),
                recordAssignment = true,
            )
        } returns true
        val treatmentResult = recommender.produces(context) as BrowseTabC1C2ComponentUpdatedData

        assertThat(treatmentResult).isEqualTo(controlResult)
        assertThat(treatmentResult.categoryGroups.map { it.c1PathIdentifier }).containsExactly(C1_MEN, C1_WOMEN)
        assertThat(treatmentResult.categoryGroups[0].tiles.map { it.pathIdentifier }).containsExactly(
            "men|jackets",
            SHOWROOM_MEN,
            "men|shirts",
            APPAREL_PREORDER,
        )
        assertThat(treatmentResult.categoryGroups[1].tiles.map { it.pathIdentifier }).containsExactly(
            "women|tops",
            SHOWROOM_WOMEN,
            APPAREL_PREORDER,
            "women|dresses",
        )
        assertThat(scoredPaths).containsExactlyInAnyOrder(
            C1_WOMEN,
            C1_MEN,
            "women|dresses",
            "women|tops",
            SHOWROOM_WOMEN,
            APPAREL_PREORDER,
            "men|shirts",
            "men|jackets",
            SHOWROOM_MEN,
        )
        assertThat(scoredPaths).doesNotContain("women|new_arrivals")
        verify(exactly = 1) {
            retailerRecommendedCategoryResolver.isRetailerV2EmbeddingAvailable(
                retailerToken = retailerToken,
                retailerCountry = any(),
            )
        }
        verify(exactly = 1) { styleQuizStoreTypeFetcher.getStyleQuizStoreType(retailerToken) }
        verify(exactly = 1) {
            retailerCategoryEmbeddingScorer.score(
                scorer = RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V2_DOT_PRODUCT_WITH_MAYBE_FALLBACK,
                retailerToken = retailerToken,
                country = any(),
                storeType = "BOUTIQUE",
                requestId = any(),
                pathIdentifiers = any(),
            )
        }
        verify(exactly = 1) {
            browseTabComponentOrdererUtil.rankC1Categories(
                candidateCategories = any(),
                recommenderRetailer = any(),
                navigationTree = navigationTree,
                categoryRecommendationHelper = categoryRecommendationHelper,
                sourceName = SOURCE_NAME,
            )
        }
        verify(exactly = 2) {
            categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
                categories = any(),
                retailer = any(),
                sourceName = SOURCE_NAME,
                useV2 = true,
                categoryTree = navigationTree,
                minCutoffScore = any(),
                minCandidatesToTake = any(),
                maxCategories = MAX_FETCHED_C2S_PER_C1_EXPECTED,
                fallback = any(),
            )
        }
    }

    @Test
    fun `produces in discovery speed treatment falls back to GMV and tree order with one availability check when embedding is unavailable`() {
        val homeDecorNav = navNode(path = C1_HOME_DECOR, name = "Home Decor")
        val giftsNav = navNode(path = EVERGREEN_GIFT, name = "Gifts", urlId = C1_GIFTS)
        val homeDecorC1 = category(
            pathIdentifier = C1_HOME_DECOR,
            subCategories = (1..10).map { category("home_decor|c2_$it") },
        )
        val giftsC1 = category(
            pathIdentifier = EVERGREEN_GIFT,
            subCategories = listOf(category(EVERGREEN_GIFT_UNDER_25)),
        )
        every { navigationTree.findCategoryByNavigationPath(C1_HOME_DECOR) } returns homeDecorNav
        every { navigationTree.findCategoryByNavigationPath(C1_GIFTS) } returns giftsNav
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns homeDecorC1
        every { navigationTree.findCategoryByPathIdentifier(EVERGREEN_GIFT) } returns giftsC1
        every {
            discoverySpeedBundleH127XpResolver.isWave1Active(
                retailerSessionData = any<RetailerSessionData>(),
                recordAssignment = true,
            )
        } returns true
        every {
            retailerRecommendedCategoryResolver.isRetailerV2EmbeddingAvailable(
                retailerToken = retailerToken,
                retailerCountry = any(),
            )
        } returns false
        every { retailerStoreTypeFetcher.getStoreType(retailerToken) } returns "GIFT_SHOP"
        every { categoryRecommendationHelper.getTopCategoriesByStoreType("GIFT_SHOP") } returns mapOf(
            EVERGREEN_GIFT to 10_000L,
            C1_HOME_DECOR to 5_000L,
        )

        val result = recommender.produces(compilerContext()) as BrowseTabC1C2ComponentUpdatedData

        with(result) {
            assertThat(categoryGroups.map { it.c1PathIdentifier }).containsExactly(EVERGREEN_GIFT, C1_HOME_DECOR)
            assertThat(categoryGroups.last().tiles.map { it.pathIdentifier })
                .containsExactlyElementsOf((1..MAX_FETCHED_C2S_PER_C1_EXPECTED).map { "home_decor|c2_$it" })
        }
        verify(exactly = 1) {
            retailerRecommendedCategoryResolver.isRetailerV2EmbeddingAvailable(
                retailerToken = retailerToken,
                retailerCountry = any(),
            )
        }
        verify(exactly = 0) {
            retailerCategoryEmbeddingScorer.score(
                scorer = any(),
                retailerToken = any(),
                country = any(),
                storeType = any(),
                requestId = any(),
                pathIdentifiers = any(),
            )
        }
    }

    @Test
    fun `produces treats anonymous session as control without recording discovery speed assignment`() {
        val homeDecorNav = navNode(path = C1_HOME_DECOR, name = "Home Decor")
        val homeDecorC1 = category(
            pathIdentifier = C1_HOME_DECOR,
            subCategories = listOf(category("home_decor|rugs")),
        )
        every { navigationTree.findCategoryByNavigationPath(C1_HOME_DECOR) } returns homeDecorNav
        every { navigationTree.findCategoryByPathIdentifier(C1_HOME_DECOR) } returns homeDecorC1
        every {
            categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
                categories = homeDecorC1.subCategories,
                retailer = any(),
                sourceName = SOURCE_NAME,
                useV2 = true,
                categoryTree = navigationTree,
                minCutoffScore = any(),
                minCandidatesToTake = any(),
                maxCategories = MAX_FETCHED_C2S_PER_C1_EXPECTED,
                fallback = any(),
            )
        } returns homeDecorC1.subCategories

        val anonymousSession = mockk<SessionData>(relaxed = true)
        every { anonymousSession.retailerToken } returns null
        val context = compilerContext(sessionDataOverride = anonymousSession)

        val result = recommender.produces(context) as BrowseTabC1C2ComponentUpdatedData

        assertThat(result.categoryGroups.single().tiles.map { it.pathIdentifier }).containsExactly("home_decor|rugs")
        verify(exactly = 0) {
            discoverySpeedBundleH127XpResolver.isWave1Active(
                retailerSessionData = any<RetailerSessionData>(),
                recordAssignment = true,
            )
        }
        verify(exactly = 0) {
            retailerRecommendedCategoryResolver.isRetailerV2EmbeddingAvailable(any(), any())
        }
    }

    private fun compilerContext(
        retailerOverride: LayoutRetailer? = retailer,
        sessionDataOverride: SessionData? = null,
    ): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>(relaxed = true)
        every { context.navigationTree } returns navigationTree
        every { context.retailer } returns retailerOverride
        every { context.requestId } returns "req_test"
        every { context.layoutCompiler } returns null
        if (sessionDataOverride != null) {
            every { context.sessionData } returns sessionDataOverride
        }
        return context
    }

    private fun category(pathIdentifier: String, subCategories: List<Category> = listOf()): Category = Category(
        pathIdentifier = pathIdentifier,
        name = pathIdentifier.substringAfterLast("|").replace("_", " ").replaceFirstChar { it.titlecase() },
        subCategories = subCategories,
    )

    private fun navNode(path: String, name: String, urlId: String = path): Category = Category(
        pathIdentifier = path,
        name = name,
        urlId = urlId,
    )
}
