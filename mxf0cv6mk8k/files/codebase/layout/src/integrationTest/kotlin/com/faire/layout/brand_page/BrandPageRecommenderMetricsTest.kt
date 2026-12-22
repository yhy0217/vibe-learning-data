package com.faire.layout.brand_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.brand_page.metrics.BrandPageElementGenerationDistributionMetric
import com.faire.layout.brand_page.metrics.BrandPageElementGenerationDistributionMetric.Labels.RECOMMENDER_CLASS
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.LayoutElement
import jakarta.inject.Inject
import misk.scope.ActionScoped
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
@MiskTest(startService = true)
internal class BrandPageRecommenderMetricsTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var contextProvider: ActionScoped<LayoutCompilerContext>

    @Test
    fun `generation time metrics are recorded with the expected label`() {
        val recommender = TestBrandPageLayoutElementRecommender()
        val retailerUser = retailerUserTesterFactory.create()

        assertThatMetric(BrandPageElementGenerationDistributionMetric)
            .withAnyLabels()
            .recordedNoMetrics()

        retailerUser.inSession {
            val context = contextProvider.get()
            recommender.getElementSafely(context)
        }

        assertThatMetric(BrandPageElementGenerationDistributionMetric)
            .withLabels(RECOMMENDER_CLASS withValue "TestBrandPageLayoutElementRecommender")
            .recordedAtLeastOneMetric()
    }
}

private class TestBrandPageLayoutElementRecommender : BrandPageLayoutElementRecommender() {
    override fun getUnpopulatedElement(): LayoutElement? = null

    override fun updateOrRemoveElementUnsafe(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? = null
}
