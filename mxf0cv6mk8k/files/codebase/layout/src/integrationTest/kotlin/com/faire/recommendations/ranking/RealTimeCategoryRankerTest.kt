package com.faire.recommendations.ranking

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionTester
import com.faire.inference.pipeline.FakeInferencePipelineServiceClient
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.ranking.RealTimeCategoryRanker
import com.faire.layout.ranking.models.HomepageCategoryScorer
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Category
import com.faire.ranking.RankingCategory
import com.faire.ranking.fromCategory
import com.faire.ranking.models.CategoryRecommendationScorer.RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V1_DOT_PRODUCT
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.FURNITURE_STORE
import com.faire.search.ranking.recording.ImpressionItemFeatures
import com.faire.search.ranking.recording.ImpressionRequestFeatures
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.IMPRESSION_ITEM_FEATURES_V2
import com.faire.vendor.amazon.KinesisFirehoseClient.Companion.IMPRESSION_REQUEST_FEATURES_V2
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DISCOVERY_RECOMMENDATIONS)
@MiskTest(startService = true)
internal class RealTimeCategoryRankerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var realTimeCategoryRanker: RealTimeCategoryRanker

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var homepageCategoryScorerFactory: HomepageCategoryScorer.Factory

    @Inject
    private lateinit var inferencePipelineServiceClient: FakeInferencePipelineServiceClient

    private lateinit var retailerUser: RetailerUserTester

    private lateinit var retailer: RecommenderRetailer

    private lateinit var categories: List<Category>

    private lateinit var category1: Category
    private lateinit var category2: Category
    private lateinit var category3: Category
    private lateinit var category4: Category

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createStyleQuiz(
            retailerToken = retailerUser.token,
            storeType = FURNITURE_STORE.value,
        )
        retailer = RecommenderRetailer.fromLayoutRetailer(retailerUser.getRetailer())

        category1 = Category(pathIdentifier = "food_drink")
        category2 = Category(pathIdentifier = "home_living")
        category3 = Category(pathIdentifier = "jewelry")
        category4 = Category(pathIdentifier = "kids_baby")
        categories = listOf(category1, category2, category3, category4)
    }

    @Test
    fun `end to end test of homepage category ranker with logging`() {
        val loggedImpressionTokens = mutableListOf<String>()

        val requestId = "request_666"
        val sourceName = "category_carousel_666"

        inferencePipelineServiceClient.setMultiTowerEmbeddingV1RetailerCategoryFeatures(
            RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V1_DOT_PRODUCT.finalModelFeatureName,
            listOf(
                category4.pathIdentifier!!,
                category3.pathIdentifier!!,
                category1.pathIdentifier!!,
            ),
        )

        val response = retailerUser.inSession {
            realTimeCategoryRanker.rankResultsAndLogImpressions(
                sourceName,
                retailer,
                categories.mapIndexed { index, category -> RankingCategory.fromCategory(category, index) },
                candidatesToTake = 4,
                shouldLogImpressionFeatures = true,
                requestId = requestId,
                impressionsLogger = { loggedImpressionTokens.addAll(it.map { b -> b.pathIdentifier }) },
                candidateScorer = homepageCategoryScorerFactory.create(
                    requestId = requestId,
                    scorer = RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V1_DOT_PRODUCT,
                    retailer = retailer,
                ),
            )
        }

        val expected = listOf(category4, category3, category1, category2)
        assertThat(response.map { it.pathIdentifier }).containsExactlyElementsOf(expected.map { it.pathIdentifier })
        assertThat(loggedImpressionTokens).containsExactlyElementsOf(expected.map { it.pathIdentifier })

        val impressionFeatures = retailerUser.inSession {
            impressionTester.getImpressions<ImpressionItemFeatures>(IMPRESSION_ITEM_FEATURES_V2)
        }

        assertThat(impressionFeatures.map { it.source }.distinct())
            .containsExactly(sourceName)

        assertThat(impressionFeatures.map { it.requestId }.distinct())
            .containsExactly(requestId)

        assertThat(impressionFeatures.flatMap { feature -> feature.features.map { it.key } }.distinct())
            .containsExactlyInAnyOrder(
                "overall_score",
                "MultiTowerEmbeddingV1RetailerCategoryModel",
            )

        val featureNames = impressionTester.getImpressions<ImpressionRequestFeatures>(IMPRESSION_REQUEST_FEATURES_V2)
            .groupBy { it.requestId }
            .mapValues { (_, results) ->
                results.map { it.features.mapValues { e -> e.value.featureValue as Double? } }
                    .fold(mapOf<String, Double?>()) { acc, map -> acc + map }
            }.getValue(requestId).keys

        assertThat(featureNames).containsExactlyInAnyOrder(
            "request_execution_time",
        )

        assertThat(TestWarningAppender.takeLastMessageContaining("Overlapping features")).isNull()
    }

    @Test
    fun `end to end test of homepage category ranker without logging`() {
        val loggedImpressionTokens = mutableListOf<String>()

        val requestId = "request_666"
        val sourceName = "category_carousel_666"

        inferencePipelineServiceClient.setMultiTowerEmbeddingV1RetailerCategoryFeatures(
            RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V1_DOT_PRODUCT.finalModelFeatureName,
            listOf(
                category4.pathIdentifier!!,
                category3.pathIdentifier!!,
                category1.pathIdentifier!!,
            ),
        )

        val response = retailerUser.inSession {
            realTimeCategoryRanker.rankResultsAndLogImpressions(
                sourceName,
                retailer,
                categories.mapIndexed { index, category -> RankingCategory.fromCategory(category, index) },
                candidatesToTake = 4,
                shouldLogImpressionFeatures = false,
                requestId = requestId,
                impressionsLogger = { loggedImpressionTokens.addAll(it.map { b -> b.pathIdentifier }) },
                candidateScorer = homepageCategoryScorerFactory.create(
                    requestId = requestId,
                    scorer = RETAILER_CATEGORY_MULTI_TOWER_EMBEDDING_V1_DOT_PRODUCT,
                    retailer = retailer,
                ),
            )
        }

        val expected = listOf(category4, category3, category1, category2)
        assertThat(response.map { it.pathIdentifier }).containsExactlyElementsOf(expected.map { it.pathIdentifier })

        val impressionFeatures = retailerUser.inSession {
            impressionTester.getImpressions<ImpressionItemFeatures>(IMPRESSION_ITEM_FEATURES_V2)
        }
        assertThat(impressionFeatures).isEmpty()
    }

    @Test
    fun `end to end test of homepage category ranker via default scorer without logging`() {
        val loggedImpressionTokens = mutableListOf<String>()

        val requestId = "request_666"
        val sourceName = "category_carousel_666"

        val response = retailerUser.inSession {
            realTimeCategoryRanker.rankResultsAndLogImpressions(
                sourceName,
                retailer,
                categories.mapIndexed { index, category -> RankingCategory.fromCategory(category, index) },
                candidatesToTake = 4,
                shouldLogImpressionFeatures = false,
                requestId = requestId,
                impressionsLogger = { loggedImpressionTokens.addAll(it.map { b -> b.pathIdentifier }) },
            )
        }

        assertThat(response.map { it.pathIdentifier }).containsExactlyElementsOf(categories.map { it.pathIdentifier })

        val impressionFeatures = retailerUser.inSession {
            impressionTester.getImpressions<ImpressionItemFeatures>(IMPRESSION_ITEM_FEATURES_V2)
        }
        assertThat(impressionFeatures).isEmpty()
    }

    @Test
    fun `homepage category ranker via default scorer with min score cutoff`() {
        val loggedImpressionTokens = mutableListOf<String>()

        val requestId = "request_666"
        val sourceName = "category_carousel_666"

        val response = retailerUser.inSession {
            realTimeCategoryRanker.rankResultsAndLogImpressions(
                sourceName = sourceName,
                retailer = retailer,
                candidates = categories.mapIndexed { index, category -> RankingCategory.fromCategory(category, index) },
                candidatesToTake = 4,
                shouldLogImpressionFeatures = false,
                requestId = requestId,
                impressionsLogger = { loggedImpressionTokens.addAll(it.map { b -> b.pathIdentifier }) },
                minCutoffScore = 2.0,
            )
        }

        assertThat(response.map { it.pathIdentifier }).containsExactly("food_drink", "home_living")

        val responseWithMinCandidateSize = retailerUser.inSession {
            realTimeCategoryRanker.rankResultsAndLogImpressions(
                sourceName = sourceName,
                retailer = retailer,
                candidates = categories.mapIndexed { index, category -> RankingCategory.fromCategory(category, index) },
                candidatesToTake = 4,
                shouldLogImpressionFeatures = false,
                requestId = requestId,
                impressionsLogger = { loggedImpressionTokens.addAll(it.map { b -> b.pathIdentifier }) },
                minCutoffScore = 2.0,
                minCandidatesToTake = 3,
            )
        }
        assertThat(responseWithMinCandidateSize.map { it.pathIdentifier })
            .containsExactly("food_drink", "home_living", "jewelry")
    }
}
