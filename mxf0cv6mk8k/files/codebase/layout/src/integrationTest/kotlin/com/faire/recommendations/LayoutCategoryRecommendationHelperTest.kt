package com.faire.recommendations

import com.faire.category.CategoryTreeService
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.DataProviderTester
import com.faire.inference.features.FakeOfflineFeatureStoreServiceClient
import com.faire.inference.pipeline.FakeInferencePipelineServiceClient
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.recommendations.categories.LayoutCategoryRecommendationHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.proto.data.FeatureValueFloatArray
import com.faire.proto.data.OfflineEnumFeaturesData
import com.faire.proto.inference.offline_features.OfflineFloatArrayFeatureName
import com.faire.ranking.models.CategoryRecommendationScorer.RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V1_DOT_PRODUCT
import com.faire.recommendations.data_providers.CategoryGmvByStoreTypeProvider
import com.faire.recommendations.data_providers.RetailerRecommendedCategoriesDataProvider
import com.faire.scenario.TestScenarioRunner
import com.faire.search.ranking.features.FeatureIdentifierUtil
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val C3_TEA = "food_drink|beverages|tea"
private const val C4_GREEN_TEA = "$C3_TEA|green"
private const val C4_BLACK_TEA = "$C3_TEA|black"

private val ALL_C3_CATEGORIES = listOf(
    "apparel|womens_apparel|activewear",
    "apparel|womens_apparel|outerwear",
    "apparel|womens_apparel|jeans",
    "apparel|mens_apparel|activewear",
    "home_living|bedding|pillows",
    "home_living|bath|bath_decor",
    "home_living|bath|bath_accessories",
    "home_living|garden_outdoor|bbq_accessories",
    "food_drink|beverages|coffee",
    "food_drink|beverages|tea",
    "women|apparel|outerwear",
    "women|apparel|jeans",
    "women|apparel|boots",
    "jewelry|bracelets|charm",
)

private val ALL_C2_CATEGORIES = listOf(
    "apparel|womens_apparel",
    "apparel|mens_apparel",
    "home_living|bedding",
    "home_living|bath",
    "home_living|garden_outdoor",
    "food_drink|beverages",
    "women|apparel",
    "jewelry|bracelets",
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.CATEGORY_RESULTS)
internal class LayoutCategoryRecommendationHelperTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var layoutCategoryRecommendationHelper: LayoutCategoryRecommendationHelper

    @Inject
    private lateinit var categoryTreeService: CategoryTreeService

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var offlineFeatureStoreServiceClient: FakeOfflineFeatureStoreServiceClient

    @Inject
    private lateinit var inferencePipelineServiceClient: FakeInferencePipelineServiceClient

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var retailer: RecommenderRetailer

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        val retailerUser = retailerUserTesterFactory.create()
        retailerToken = retailerUser.token
        retailer = RecommenderRetailer.fromLayoutRetailer(retailerUser.getRetailer())
    }

    @Test
    fun `getTopCategoriesForRetailerEmbeddingBased ranks C4 categories`() {
        createC4Category(C4_GREEN_TEA, "Green Tea")
        createC4Category(C4_BLACK_TEA, "Black Tea")
        val retailerIdentifier = FeatureIdentifierUtil.generateRetailerIdentifier(retailerToken)
        offlineFeatureStoreServiceClient.putFeaturesAsEnumsForTest(
            mapOf(
                retailerIdentifier to OfflineEnumFeaturesData(
                    floatArrayFeatures = mapOf(
                        OfflineFloatArrayFeatureName.RETAILER_MULTI_TOWER_EMBEDDING_V1.value to
                            FeatureValueFloatArray(floatArrayOf(1f)),
                    ),
                ),
            ),
        )
        inferencePipelineServiceClient.setMultiTowerEmbeddingV1RetailerCategoryFeatures(
            RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V1_DOT_PRODUCT.finalModelFeatureName,
            listOf(C4_BLACK_TEA, C4_GREEN_TEA),
        )

        val result = layoutCategoryRecommendationHelper.getTopCategoriesForRetailerEmbeddingBased(
            retailer = retailer,
            categoryLevel = 4,
            sourceName = javaClass.simpleName,
            maxCategories = null,
            useV2 = false,
            minCutoffScore = null,
            minCandidatesToTake = null,
        )

        assertThat(result.map { it.pathIdentifier }).containsExactly(C4_BLACK_TEA, C4_GREEN_TEA)
        assertThat(result.map { it.treeLevel }).containsOnly(4)
    }

    @Test
    fun `getTopCategoriesByStoreType returns the GMV map for the given store type`() {
        dataProviderTester.loadFromFileLines<CategoryGmvByStoreTypeProvider>(
            "Home Decor Store,home_living,C1,100000",
            "Home Decor Store,home_living|bedding,C2,60000",
            "Other,home_living,C1,9",
        )

        val result = layoutCategoryRecommendationHelper.getTopCategoriesByStoreType("Home Decor Store")

        assertThat(result).isEqualTo(
            mapOf(
                "home_living" to 100000L,
                "home_living|bedding" to 60000L,
            ),
        )
    }

    @Test
    fun `getTopCategoriesByStoreType returns an empty map when no GMV data is available`() {
        dataProviderTester.loadFromFileLines<CategoryGmvByStoreTypeProvider>("")

        val result = layoutCategoryRecommendationHelper.getTopCategoriesByStoreType("Home Decor Store")

        assertThat(result).isEmpty()
    }

    @Test
    fun `getTopC3AndUnderCategoriesForRetailerWithFallback returns C3 categories when enough are available`() {
        val categoryTree = categoryTreeService.getTree(retailerToken)
        loadC3Recommendations(ALL_C3_CATEGORIES)

        val result = layoutCategoryRecommendationHelper.getTopC3AndUnderCategoriesForRetailerWithFallback(
            retailerToken = retailerToken,
            categoryTree = categoryTree,
            minCategories = 5,
            maxCategories = 10,
            shouldApplyRecommendationRestrictions = true,
        )

        assertThat(result).isNotEmpty()
        assertThat(result.size).isLessThanOrEqualTo(10)
        assertThat(result).allSatisfy { assertThat(it.pathIdentifier).isNotNull() }
    }

    @Test
    fun `getTopC3AndUnderCategoriesForRetailerWithFallback avoids C3 for restricted C1 categories`() {
        val categoryTree = categoryTreeService.getTree(retailerToken)
        // food_drink and jewelry are in BASE_CATEGORIES_TO_AVOID_DEEP_NODES,
        // so their C3s should be collapsed to C2
        loadC3Recommendations(ALL_C3_CATEGORIES)

        val result = layoutCategoryRecommendationHelper.getTopC3AndUnderCategoriesForRetailerWithFallback(
            retailerToken = retailerToken,
            categoryTree = categoryTree,
            minCategories = 5,
            maxCategories = 20,
            shouldApplyRecommendationRestrictions = true,
        )

        val foodDrinkCategories = result.filter { it.pathIdentifier!!.startsWith("food_drink") }
        assertThat(foodDrinkCategories).allSatisfy { category ->
            assertThat(category.treeLevel).isLessThanOrEqualTo(2)
        }

        val jewelryCategories = result.filter { it.pathIdentifier!!.startsWith("jewelry") }
        assertThat(jewelryCategories).allSatisfy { category ->
            assertThat(category.treeLevel).isLessThanOrEqualTo(2)
        }
    }

    @Test
    fun `getTopC3AndUnderCategoriesForRetailerWithFallback allows C3 for restricted categories when shouldApplyRecommendationRestrictions is false`() {
        val categoryTree = categoryTreeService.getTree(retailerToken)
        loadC3Recommendations(ALL_C3_CATEGORIES)

        val result = layoutCategoryRecommendationHelper.getTopC3AndUnderCategoriesForRetailerWithFallback(
            retailerToken = retailerToken,
            categoryTree = categoryTree,
            minCategories = 5,
            maxCategories = 20,
            shouldApplyRecommendationRestrictions = false,
        )

        val foodDrinkC3Categories = result.filter {
            it.pathIdentifier!!.startsWith("food_drink") && it.treeLevel == 3
        }
        assertThat(foodDrinkC3Categories).isNotEmpty()
    }

    @Test
    fun `getTopC3AndUnderCategoriesForRetailerWithFallback falls back to C2 when C3 categories are insufficient`() {
        val categoryTree = categoryTreeService.getTree(retailerToken)
        loadC3Recommendations(
            listOf(
                "apparel|womens_apparel|activewear",
                "home_living|bedding|pillows",
            ),
        )
        loadC2Recommendations(ALL_C2_CATEGORIES)

        val result = layoutCategoryRecommendationHelper.getTopC3AndUnderCategoriesForRetailerWithFallback(
            retailerToken = retailerToken,
            categoryTree = categoryTree,
            minCategories = 5,
            maxCategories = 20,
            shouldApplyRecommendationRestrictions = true,
        )

        assertThat(result).isNotEmpty()
        assertThat(result.size).isGreaterThanOrEqualTo(5)
        val treeLevels = result.map { it.treeLevel }.distinct()
        assertThat(treeLevels).contains(2, 3)
    }

    @Test
    fun `getTopC3AndUnderCategoriesForRetailerWithFallback returns empty when maxCategories is zero`() {
        val categoryTree = categoryTreeService.getTree(retailerToken)

        val result = layoutCategoryRecommendationHelper.getTopC3AndUnderCategoriesForRetailerWithFallback(
            retailerToken = retailerToken,
            categoryTree = categoryTree,
            minCategories = 0,
            maxCategories = 0,
            shouldApplyRecommendationRestrictions = true,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `getTopC3AndUnderCategoriesForRetailerWithFallback respects maxCategories limit`() {
        val categoryTree = categoryTreeService.getTree(retailerToken)
        loadC3Recommendations(ALL_C3_CATEGORIES)

        val maxCategories = 3
        val result = layoutCategoryRecommendationHelper.getTopC3AndUnderCategoriesForRetailerWithFallback(
            retailerToken = retailerToken,
            categoryTree = categoryTree,
            minCategories = 1,
            maxCategories = maxCategories,
            shouldApplyRecommendationRestrictions = false,
        )

        assertThat(result.size).isLessThanOrEqualTo(maxCategories)
    }

    private fun loadC3Recommendations(categories: List<String>) {
        dataProviderTester.loadFromFileLines<RetailerRecommendedCategoriesDataProvider>(
            "$retailerToken,3,${categories.joinToString(" ")}",
        )
    }

    private fun loadC2Recommendations(categories: List<String>) {
        dataProviderTester.loadFromFileLines<RetailerRecommendedCategoriesDataProvider>(
            "$retailerToken,2,${categories.joinToString(" ")}",
        )
    }

    private fun createC4Category(pathIdentifier: String, displayName: String) {
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = pathIdentifier,
            englishDisplayName = displayName,
            parentNodePathIdentifier = C3_TEA,
            treeLevel = 4,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
        )
    }
}
