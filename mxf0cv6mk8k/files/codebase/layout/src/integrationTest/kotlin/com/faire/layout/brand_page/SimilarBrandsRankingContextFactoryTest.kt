package com.faire.layout.brand_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.ranking.SimilarBrandsRankingContextFactory
import com.faire.layout.ranking.fromLayoutBrand
import com.faire.layout.users.RetailerUserTester
import com.faire.ranking.RankingBrand
import com.faire.ranking.RankingSessionData
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.search.ranking.systems.RankingSource
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class SimilarBrandsRankingContextFactoryTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var similarBrandsRankingContextFactory: SimilarBrandsRankingContextFactory

    private lateinit var searchBrands: List<RankingBrand>

    private lateinit var currentSearchBrand: RankingBrand

    @BeforeEach
    fun setup() {
        val brand1 = testSetupHelper.createBrand("brand1")
        val brand2 = testSetupHelper.createBrand("brand2")
        searchBrands = listOf(brand1, brand2).map { RankingBrand.fromLayoutBrand(testSetupHelper.getLayoutBrand(it)) }
        currentSearchBrand = searchBrands.first()
    }

    @Test
    fun `brand page brand carousel ranking context construction test`() {
        val retailer = retailerUserTesterFactory.create()
        val rankingRetailer = RankingSessionData.RankingSessionDataRetailer.fromRecommenderRetailer(
            RecommenderRetailer.fromLayoutRetailer(retailer.getRetailer()),
        )

        val oldRankingContext = similarBrandsRankingContextFactory.create(
            sourceName = RankingSource.SIMILAR_BRANDS_CAROUSEL.toString(),
            retailer = rankingRetailer,
            brands = searchBrands,
            currentBrand = currentSearchBrand,
            visitId = "visit_1",
        )
        val oldFeaturesContext = oldRankingContext.getFeaturesContext()
        val oldUserInteractionContext = oldRankingContext.getUserInteractionFeaturesContext()

        val rankingContextMetaData = oldRankingContext.toMetaData(oldRankingContext.getCandidates())
        with(rankingContextMetaData) {
            assertThat(sourceName).isEqualTo(oldRankingContext.getSource())
            assertThat(retailerToken).isEqualTo(rankingRetailer.token)
            assertThat(brandTokens).containsExactlyElementsOf(searchBrands.map { it.token })
            assertThat(currentBrandToken).isEqualTo(oldFeaturesContext.currentBrand.token)
            assertThat(userVisitId).isEqualTo(oldUserInteractionContext.userInteractionLog.visitId)
        }

        val newRankingContext = retailer.inSession {
            similarBrandsRankingContextFactory.createFromMetaData(rankingContextMetaData)
        }

        with(newRankingContext.getFeaturesContext()) {
            assertThat(currentBrand).isEqualTo(oldFeaturesContext.currentBrand)
            assertThat(brands).isEqualTo(oldFeaturesContext.brands)
            assertThat(rankingSessionData).isEqualTo(oldFeaturesContext.rankingSessionData)
        }
    }
}
