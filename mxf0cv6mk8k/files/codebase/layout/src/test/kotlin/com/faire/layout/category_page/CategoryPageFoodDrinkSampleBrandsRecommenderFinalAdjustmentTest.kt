package com.faire.layout.category_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL
import com.faire.layout.category_page.retailer_layout_recommenders.CategoryPageFoodDrinkSampleBrandsRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.toLayoutElementRecommenderData
import com.faire.proto.data.LayoutElement
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SAMPLES_RETAILER)
internal class CategoryPageFoodDrinkSampleBrandsRecommenderFinalAdjustmentTest {
    private val recommender = CategoryPageFoodDrinkSampleBrandsRecommender(
        env = mockk(relaxed = true),
        retailerBrandSampleEligibilityChecker = mockk(relaxed = true),
        settings = mockk(relaxed = true),
        layoutElementTranslator = mockk(relaxed = true),
        urlFactoryBuilderProvider = mockk(relaxed = true),
        layoutEntitiesProvider = mockk(relaxed = true),
        sampleBrandsRecommender = mockk(relaxed = true),
        categoryTreeService = mockk(relaxed = true),
        retailerSampleProgramEnrollmentChecker = mockk(relaxed = true),
        sampleV2LayoutUpdater = mockk(relaxed = true),
    )

    private val context = mockk<LayoutCompilerContext>(relaxed = true)

    private val sampleBrandsData = LayoutElement(type = LayoutElement.Type.SAMPLE_REQUEST_CAROUSEL)
        .toLayoutElementRecommenderData()

    @Test
    fun `keeps sample brands carousel when no buy-from-samples element is present`() {
        val result = recommender.finalAdjustment(context, sampleBrandsData, listOf(sampleBrandsData))

        assertThat(result).isEqualTo(sampleBrandsData)
    }

    @Test
    fun `keeps sample brands carousel when allRecommenderData is empty`() {
        val result = recommender.finalAdjustment(context, sampleBrandsData, listOf())

        assertThat(result).isEqualTo(sampleBrandsData)
    }

    @Test
    fun `keeps sample brands carousel when a sibling has an unrelated onClick event`() {
        val unrelated = LayoutElement(onClickEventName = "some_other_event").toLayoutElementRecommenderData()

        val result = recommender.finalAdjustment(context, sampleBrandsData, listOf(sampleBrandsData, unrelated))

        assertThat(result).isEqualTo(sampleBrandsData)
    }

    @Test
    fun `removes sample brands carousel when a buy-from-samples element is present`() {
        val buyFromSamples = LayoutElement(onClickEventName = CATEGORY_PAGE_BUY_FROM_SAMPLES_CAROUSEL)
            .toLayoutElementRecommenderData()

        val result = recommender.finalAdjustment(context, sampleBrandsData, listOf(sampleBrandsData, buyFromSamples))

        assertThat(result).isNull()
    }
}
