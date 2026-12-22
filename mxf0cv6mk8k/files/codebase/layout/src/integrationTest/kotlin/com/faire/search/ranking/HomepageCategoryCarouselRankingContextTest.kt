package com.faire.search.ranking

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.ranking.systems.categorybased.homepagecategorycarousel.HomepageCategoryCarouselRankingContext
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.Category
import com.faire.ranking.RankingCategory
import com.faire.ranking.RankingSessionData
import com.faire.ranking.fromCategory
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.scenario.TestScenarioRunner
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
@MiskTest(startService = true)
internal class HomepageCategoryCarouselRankingContextTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var homepageCategoryCarouselRankingContextFactory: HomepageCategoryCarouselRankingContext.Factory

    @BeforeEach
    fun setUpCategories() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
    }

    @Test
    fun `HomepageCategoryCarouselRankingContext construction test`() {
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "women",
            englishDisplayName = "Women",
        )
        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "women|apparel",
            englishDisplayName = "Apparel",
            parentNodePathIdentifier = "women",
        )

        val retailer = retailerUserTesterFactory.create()

        val expectedCategories = listOf(Category(pathIdentifier = "women"), Category(pathIdentifier = "women|apparel"))
            .map { RankingCategory.fromCategory(it) }

        retailer.inSession {
            val oldRankingContext = homepageCategoryCarouselRankingContextFactory.create(
                sourceName = "HomepageCategoryCarouselRankingContext",
                retailer = RankingSessionData.RankingSessionDataRetailer.fromRecommenderRetailer(
                    RecommenderRetailer.fromLayoutRetailer(retailer.getRetailer()),
                ),
                categories = expectedCategories,
            )

            val oldFeaturesContext = oldRankingContext.getFeaturesContext()
            val oldUserInteractionContext = oldRankingContext.getUserInteractionFeaturesContext()

            val rankingContextMetaData = oldRankingContext.toMetaData(oldRankingContext.getCandidates())
            with(rankingContextMetaData) {
                assertThat(sourceName).isEqualTo(oldRankingContext.getSource())
                assertThat(retailerToken).isEqualTo(retailer.token)
                assertThat(categoryPathIdentifiers).isEqualTo(expectedCategories.map { it.pathIdentifier })
                assertThat(userVisitId).isEqualTo(oldUserInteractionContext.userInteractionLog.visitId)
            }

            val newRankingContext = homepageCategoryCarouselRankingContextFactory.createFromMetaData(rankingContextMetaData)

            with(newRankingContext.getFeaturesContext()) {
                assertThat(rankingSessionData).isEqualTo(oldFeaturesContext.rankingSessionData)
                assertThat(categories.map { it.pathIdentifier }).isEqualTo(oldFeaturesContext.categories.map { it.pathIdentifier })
            }
        }
    }
}
