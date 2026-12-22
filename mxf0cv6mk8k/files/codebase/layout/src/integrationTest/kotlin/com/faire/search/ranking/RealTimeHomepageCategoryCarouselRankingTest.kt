package com.faire.search.ranking

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.HomepageCategoryCarouselRankingContext
import com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.RealTimeHomepageCategoryCarouselRanker
import com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.model.CategoryScoreMapModel
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Category
import com.faire.proto.layout.LayoutRetailer
import com.faire.ranking.RankingCategory
import com.faire.ranking.RankingSessionData
import com.faire.ranking.fromCategory
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.FURNITURE_STORE
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class RealTimeHomepageCategoryCarouselRankingTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var rankingContextFactory: HomepageCategoryCarouselRankingContext.Factory

    @Inject
    private lateinit var ranker: RealTimeHomepageCategoryCarouselRanker

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var retailerUser: RetailerUserTester

    private lateinit var retailer: LayoutRetailer

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createStyleQuiz(
            retailerToken = retailerUser.token,
            storeType = FURNITURE_STORE.value,
        )
        retailer = retailerUser.getRetailer()
    }

    @Test
    fun `homepage category ranking test`() {
        val category1 = Category(pathIdentifier = "food_drink")
        val category2 = Category(pathIdentifier = "home_living")
        val category3 = Category(pathIdentifier = "jewelry")
        val categories = listOf(category1, category2, category3)

        val rankingContext = rankingContextFactory.create(
            sourceName = "category_carousel_666",
            retailer = RankingSessionData.RankingSessionDataRetailer.fromRecommenderRetailer(
                RecommenderRetailer.fromLayoutRetailer(retailer),
            ),
            categories = categories.map { RankingCategory.fromCategory(it) },
        )

        val res = retailerUser.inSession {
            ranker.rankResults(rankingContext)
        }

        assertThat(res.rankingModelResponse.candidateScoreMap).hasSize(3)

        // default scoring model is order preserving model
        val category1Response = res.rankingModelResponse.candidateScoreMap.getValue(category1.pathIdentifier!!)
        assertThat(category1Response.candidateScore).isEqualTo(2.0)
        assertThat(category1Response.modelPredictions).isEqualTo(mapOf("orderPreservingModel" to 2.0))

        val category2Response = res.rankingModelResponse.candidateScoreMap.getValue(category2.pathIdentifier!!)
        assertThat(category2Response.candidateScore).isEqualTo(1.0)
        assertThat(category2Response.modelPredictions).isEqualTo(mapOf("orderPreservingModel" to 1.0))

        val category3Response = res.rankingModelResponse.candidateScoreMap.getValue(category3.pathIdentifier!!)
        assertThat(category3Response.candidateScore).isEqualTo(0.0)
        assertThat(category3Response.modelPredictions).isEqualTo(mapOf("orderPreservingModel" to 0.0))

        assertThat(TestWarningAppender.takeLastMessageContaining("Overlapping features")).isNull()
    }

    @Test
    fun `homepage category ranking with custom scoring model`() {
        val category1 = Category(pathIdentifier = "food_drink")
        val category2 = Category(pathIdentifier = "home_living")
        val category3 = Category(pathIdentifier = "jewelry")
        val categories = listOf(category1, category2, category3)

        val customScorer = CategoryScoreMapModel<RankingCategory, String>(
            candidateToToken = { it.pathIdentifier },
            candidateScores = mapOf(
                "food_drink" to 5.0,
                "home_living" to 50.0,
                "jewelry" to 25.0,
            ),
            defaultScore = 0.0,
            modelName = "customTestModel",
        )

        val rankingContext = rankingContextFactory.create(
            sourceName = "category_carousel_666",
            retailer = RankingSessionData.RankingSessionDataRetailer.fromRecommenderRetailer(
                RecommenderRetailer.fromLayoutRetailer(retailer),
            ),
            categories = categories.map { RankingCategory.fromCategory(it) },
            candidateScorer = customScorer,
        )

        val res = retailerUser.inSession {
            ranker.rankResults(rankingContext)
        }

        val scores = res.rankingModelResponse.candidateScoreMap
        assertThat(scores).hasSize(3)

        val category1Response = scores.getValue(category1.pathIdentifier!!)
        assertThat(category1Response.candidateScore).isEqualTo(5.0)
        assertThat(category1Response.modelPredictions).isEqualTo(mapOf("customTestModel" to 5.0))

        val category2Response = scores.getValue(category2.pathIdentifier!!)
        assertThat(category2Response.candidateScore).isEqualTo(50.0)
        assertThat(category2Response.modelPredictions).isEqualTo(mapOf("customTestModel" to 50.0))

        val category3Response = scores.getValue(category3.pathIdentifier!!)
        assertThat(category3Response.candidateScore).isEqualTo(25.0)
        assertThat(category3Response.modelPredictions).isEqualTo(mapOf("customTestModel" to 25.0))

        assertThat(TestWarningAppender.takeLastMessageContaining("Overlapping features")).isNull()
    }
}
